package com.physiosaathi.ui.session

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.provider.Settings
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.DemoPoses
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.ui.theme.LocalAnimationsOn
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A person performing the exercise, on a loop, and where the phone goes.
 *
 * The pictures are made from [DemoPoses], which builds the movement out of the exercise's own
 * rest and target angles, so the person never shows something the engine would not count.
 */
@Composable
fun DemoAnimation(exercise: ExerciseDefinition, modifier: Modifier = Modifier) {
    val phoneColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Figure(exercise, large = true, Modifier.fillMaxWidth().height(220.dp).padding(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.size(width = 12.dp, height = 20.dp)) {
                drawRoundRect(phoneColor, cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                drawCircle(phoneColor, radius = 1.dp.toPx(), center = Offset(size.width / 2f, 4.dp.toPx()))
            }
            Text(
                stringResource(
                    if (exercise.cameraView == CameraView.FRONT) R.string.demo_phone_front else R.string.demo_phone_side,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The same moving person, small enough to sit on a plan card.
 *
 * A name alone does not tell a patient which exercise a card is -- "heel slide" and
 * "seated knee extension" are both knee exercises with similar names, and the figure
 * separates them at a glance, before anything is tapped. No caption here: on a card it would
 * be noise repeated down the list, and [DemoAnimation] on the instructions page carries it.
 */
@Composable
fun DemoThumbnail(exercise: ExerciseDefinition, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Figure(exercise, large = false, Modifier.size(76.dp).padding(4.dp))
    }
}

@Composable
private fun Figure(exercise: ExerciseDefinition, large: Boolean, modifier: Modifier) {
    val label = stringResource(R.string.cd_demo)
    val elapsed = demoElapsed()
    val sheets = SHEETS[exercise.id] ?: return
    val left = rememberSheet(sheets.left, large)
    val right = sheets.right?.let { rememberSheet(it, large) }

    Canvas(modifier.semantics { contentDescription = label }) {
        val now = elapsed()
        val sheet = if (right != null && DemoPoses.rightLegAt(exercise, now)) right else left
        if (sheet != null) drawPicture(sheet, DemoPoses.pictureAt(exercise, now))
    }
}

/** Draws one picture out of [sheet], as large as fits, in the middle. */
private fun DrawScope.drawPicture(sheet: ImageBitmap, index: Int) {
    val width = sheet.width / GRID
    val height = sheet.height / GRID
    val scale = min(size.width / width, size.height / height)
    val shown = Size(width * scale, height * scale)
    drawImage(
        image = sheet,
        srcOffset = IntOffset(index % GRID * width, index / GRID * height),
        srcSize = IntSize(width, height),
        dstOffset = IntOffset(((size.width - shown.width) / 2f).roundToInt(), ((size.height - shown.height) / 2f).roundToInt()),
        dstSize = IntSize(shown.width.roundToInt(), shown.height.roundToInt()),
        filterQuality = FilterQuality.Medium,
    )
}

/** The pictures of [id], or null for the moment it takes to read them. */
@Composable
private fun rememberSheet(@DrawableRes id: Int, large: Boolean): ImageBitmap? {
    val resources = LocalResources.current
    // The small one, if a card has just shown it, stands in until the large one is ready.
    val sheet by produceState(smallSheets[id], id, large) {
        if (large || value == null) {
            value = withContext(Dispatchers.IO) { readSheet(resources, id, large) }
        }
    }
    return sheet
}

private fun readSheet(resources: Resources, @DrawableRes id: Int, large: Boolean): ImageBitmap? {
    if (!large) smallSheets[id]?.let { return it }
    // Half the size each way for a card: a quarter of the memory, and still sharper than its 76dp.
    val options = BitmapFactory.Options().apply { inSampleSize = if (large) 1 else 2 }
    val sheet = BitmapFactory.decodeResource(resources, id, options)?.asImageBitmap() ?: return null
    if (!large) smallSheets.put(id, sheet)
    return sheet
}

/** The cards' pictures, kept so that a list does not read them again as it scrolls. */
private val smallSheets = object : LruCache<Int, ImageBitmap>(32 * 1024) {
    override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height / 256 // 4 bytes a pixel, in KB
}

/** Each file holds [DemoPoses.PICTURES] pictures, this many across and down. */
private const val GRID = 5

/** An exercise's pictures. [right] is for one done with each leg in turn. */
private class Sheets(@param:DrawableRes val left: Int, @param:DrawableRes val right: Int? = null)

private val SHEETS = mapOf(
    "ankle_pump" to Sheets(R.drawable.figure_ankle_pump),
    "calf_raise" to Sheets(R.drawable.figure_calf_raise),
    "chair_dips" to Sheets(R.drawable.figure_chair_dips),
    "glute_bridge" to Sheets(R.drawable.figure_glute_bridge),
    "heel_slide" to Sheets(R.drawable.figure_heel_slide),
    "hip_abduction" to Sheets(R.drawable.figure_hip_abduction),
    "hip_hinge" to Sheets(R.drawable.figure_hip_hinge),
    "jumping_jack" to Sheets(R.drawable.figure_jumping_jack),
    "marching_high_knees" to Sheets(R.drawable.figure_marching_high_knees),
    "mini_lunge" to Sheets(R.drawable.figure_mini_lunge),
    "mini_squat" to Sheets(R.drawable.figure_mini_squat),
    "neck_side_bend" to Sheets(R.drawable.figure_neck_side_bend),
    "plank_hold" to Sheets(R.drawable.figure_plank_hold),
    "prone_knee_bend" to Sheets(R.drawable.figure_prone_knee_bend),
    "resistance_band_row" to Sheets(R.drawable.figure_resistance_band_row),
    "seated_knee_extension" to Sheets(R.drawable.figure_seated_knee_extension),
    "shoulder_abduction" to Sheets(R.drawable.figure_shoulder_abduction),
    "shoulder_flexion" to Sheets(R.drawable.figure_shoulder_flexion),
    "side_lying_leg_raise" to Sheets(R.drawable.figure_side_lying_leg_raise),
    "single_leg_balance" to Sheets(R.drawable.figure_single_leg_balance),
    "sit_to_stand" to Sheets(R.drawable.figure_sit_to_stand),
    "standing_knee_lifts" to Sheets(R.drawable.figure_standing_knee_lifts),
    "step_jack" to Sheets(R.drawable.figure_step_jack, R.drawable.figure_step_jack_right),
    "step_up" to Sheets(R.drawable.figure_step_up),
    "straight_leg_raise" to Sheets(R.drawable.figure_straight_leg_raise),
    "tandem_balance" to Sheets(R.drawable.figure_tandem_balance),
    "wall_arm_slides" to Sheets(R.drawable.figure_wall_arm_slides),
    "wall_push_up" to Sheets(R.drawable.figure_wall_push_up),
)

/**
 * How far into its loop the figure is, in milliseconds. A still frame under the layout inspector.
 *
 * A function to call while drawing, not a number: a number would rebuild the whole card around
 * the figure on every frame, for every figure in a list.
 */
@Composable
private fun demoElapsed(): () -> Long {
    // A still frame under the layout inspector and in screenshots; an endless loop is
    // meaningless there and animations are not allowed to run. The same still frame is
    // used when the patient has turned animations off in the phone's settings: a screen
    // full of moving figures is exactly what that setting asks not to be shown.
    val context = LocalContext.current
    val animationsOff = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    // Settings can turn the movement off too, and either "off" means a still frame.
    val animationsOn = LocalAnimationsOn.current
    return if (LocalInspectionMode.current || animationsOff || !animationsOn) {
        { STILL_MS }
    } else {
        // Every figure on the screen starts from the same point in the cycle, taken
        // from the clock rather than from when its card happened to be composed, so a
        // list of thumbnails moves together instead of each at its own phase.
        val offset = remember {
            (SystemClock.uptimeMillis() % DemoPoses.LOOP_MS).toFloat()
        }
        val transition = rememberInfiniteTransition(label = "demo")
        val millis = transition.animateFloat(
            initialValue = offset,
            targetValue = offset + DemoPoses.LOOP_MS.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(DemoPoses.LOOP_MS.toInt(), easing = LinearEasing),
            ),
            label = "cycle",
        )
        remember(millis) { { millis.value.toLong() } }
    }
}

/** More than halfway to the target: the moment that shows the most of the movement in a still. */
private const val STILL_MS = 670L
