package com.physiosaathi.ui.session

import androidx.compose.ui.unit.Dp
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.DemoPoses
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.PoseIndex
import com.physiosaathi.ui.theme.LocalAnimationsOn
import kotlin.math.min

/**
 * A stick figure performing the exercise, on a loop, with a sketch of where the phone goes.
 *
 * The movement itself comes from [DemoPoses], which builds it out of the exercise's own rest
 * and target angles, so the figure can never show something the engine would not count.
 */
@Composable
fun DemoAnimation(exercise: ExerciseDefinition, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.cd_demo)
    val elapsed = demoElapsed()
    val front = exercise.cameraView == CameraView.FRONT
    val bodyColor = MaterialTheme.colorScheme.primary
    val floorColor = MaterialTheme.colorScheme.outlineVariant
    val phoneColor = MaterialTheme.colorScheme.tertiary

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .semantics { contentDescription = label },
            ) {
                drawDemoFigure(exercise, elapsed(), bodyColor, floorColor, phoneColor, showPhone = true)
            }
        }
        Text(
            stringResource(if (front) R.string.demo_phone_front else R.string.demo_phone_side),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The same moving stick figure, small enough to sit on a plan card.
 *
 * A name alone does not tell a patient which exercise a card is -- "heel slide" and
 * "seated knee extension" are both knee exercises with similar names, and the figure
 * separates them at a glance, before anything is tapped. No title, phone sketch or
 * caption here: on a card those would be noise repeated down the list, and the full
 * [DemoAnimation] on the instructions page still carries them.
 */
@Composable
fun DemoThumbnail(exercise: ExerciseDefinition, modifier: Modifier = Modifier, size: Dp = 76.dp) {
    val label = stringResource(R.string.cd_demo)
    val elapsed = demoElapsed()
    val bodyColor = MaterialTheme.colorScheme.primary
    val floorColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Canvas(
            Modifier
                .size(size)
                .semantics { contentDescription = label },
        ) {
            drawDemoFigure(exercise, elapsed(), bodyColor, floorColor, bodyColor, showPhone = false)
        }
    }
}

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

/** Draws the figure for [exercise] at [elapsedMs] into its loop, centred and square. */
private fun DrawScope.drawDemoFigure(
    exercise: ExerciseDefinition,
    elapsedMs: Long,
    bodyColor: Color,
    floorColor: Color,
    phoneColor: Color,
    showPhone: Boolean,
) {
    val pose = DemoPoses.poseAtTime(exercise, elapsedMs)
    val front = DemoPoses.drawnFromFront(exercise)
    val landmarks = DemoPoses.landmarks(pose, front)

    // The figure is built in a square 0..1 box; keep it square whatever the screen does.
    val box = min(size.width, size.height)
    val left = (size.width - box) / 2f
    val top = (size.height - box) / 2f
    fun at(nx: Float, ny: Float) = Offset(left + nx * box, top + ny * box)
    fun point(i: Int) = at(landmarks[i].x, landmarks[i].y)
    fun visible(i: Int) = landmarks.getOrNull(i)?.let { it.visibility > 0f } == true

    val floorY = top + DemoPoses.FLOOR * box
    drawLine(floorColor, Offset(left, floorY), Offset(left + box, floorY), strokeWidth = 2.dp.toPx())

    if (pose.chair) drawChair(::at, floorColor, box)

    val limb = (box * 0.04f).coerceAtLeast(4f)
    val arms = setOf(PoseIndex.LEFT_ELBOW, PoseIndex.RIGHT_ELBOW)
    fun limbs(wanted: Boolean, color: Color) {
        for ((a, b) in PoseIndex.SKELETON) {
            if ((a in arms || b in arms) == wanted && visible(a) && visible(b)) {
                drawLine(color, point(a), point(b), strokeWidth = limb, cap = StrokeCap.Round)
            }
        }
    }
    limbs(wanted = false, bodyColor)
    // The trunk, neck and head, which the camera skeleton draws as an outline or not at all.
    val trunk = listOf(PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, PoseIndex.RIGHT_HIP, PoseIndex.LEFT_HIP)
    if (trunk.all(::visible)) {
        val shape = Path().apply {
            trunk.forEachIndexed { n, i -> point(i).let { if (n == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
            close()
        }
        drawPath(shape, bodyColor)
        drawPath(shape, bodyColor, style = Stroke(limb * 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (visible(PoseIndex.NOSE)) {
            val head = point(PoseIndex.NOSE)
            drawLine(bodyColor, (point(trunk[0]) + point(trunk[1])) / 2f, head, strokeWidth = limb, cap = StrokeCap.Round)
            drawCircle(bodyColor, radius = box * 0.064f, center = head)
        }
    }
    // Last and lighter: an arm hanging in front of the trunk would otherwise vanish into it.
    limbs(wanted = true, lerp(bodyColor, floorColor, 0.45f))

    if (showPhone) drawPhone(::at, phoneColor, box, front)
}

/**
 * The chair a seated exercise is done on. Drawn behind the figure, which faces +x, so the
 * patient can see it is a firm chair and not a stool - every seated exercise's steps say so.
 */
private fun DrawScope.drawChair(at: (Float, Float) -> Offset, color: Color, box: Float) {
    val width = 2.5f.dp.toPx()
    val seatY = DemoPoses.SEAT_HEIGHT + 0.045f
    val backX = 0.26f
    val frontX = 0.54f
    drawLine(color, at(backX, seatY), at(frontX, seatY), strokeWidth = width)           // the seat
    drawLine(color, at(backX, seatY), at(backX, seatY - 0.26f), strokeWidth = width)    // the back
    drawLine(color, at(backX, seatY), at(backX, DemoPoses.FLOOR), strokeWidth = width)  // back leg
    drawLine(color, at(frontX, seatY), at(frontX, DemoPoses.FLOOR), strokeWidth = width) // front leg
}

/**
 * Where to stand the phone: beside the figure for a side view, in front of it for a front
 * view. "Two to three metres away, at hip height" is hard to picture; a drawing is not.
 */
private fun DrawScope.drawPhone(at: (Float, Float) -> Offset, color: Color, box: Float, front: Boolean) {
    val w = box * 0.055f
    val h = box * 0.1f
    // Side view: off to the right at hip height. Front view: low and centred, facing the figure.
    val centre = if (front) at(0.5f, 0.98f) else at(0.93f, 0.52f)
    val topLeft = Offset(centre.x - w / 2f, centre.y - h / 2f)
    drawRoundRect(
        color = color,
        topLeft = topLeft,
        size = Size(w, h),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.25f),
        style = Stroke(width = 2.dp.toPx()),
    )
    drawCircle(color, radius = w * 0.12f, center = Offset(centre.x, topLeft.y + h * 0.18f))
}
