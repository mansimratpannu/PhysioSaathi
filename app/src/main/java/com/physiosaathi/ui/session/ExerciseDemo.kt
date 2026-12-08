package com.physiosaathi.ui.session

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
    // A still frame under the layout inspector and in screenshots; an endless loop is
    // meaningless there and animations are not allowed to run.
    val progress = if (LocalInspectionMode.current) {
        0.6f
    } else {
        val transition = rememberInfiniteTransition(label = "demo")
        val millis by transition.animateFloat(
            initialValue = 0f,
            targetValue = DemoPoses.CYCLE_MS.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(DemoPoses.CYCLE_MS.toInt(), easing = LinearEasing),
            ),
            label = "cycle",
        )
        DemoPoses.progressAt(millis.toLong())
    }

    val pose = DemoPoses.poseAt(exercise, progress)
    val front = exercise.cameraView == CameraView.FRONT
    val landmarks = DemoPoses.landmarks(pose, front)

    val bodyColor = MaterialTheme.colorScheme.primary
    val floorColor = MaterialTheme.colorScheme.outlineVariant
    val phoneColor = MaterialTheme.colorScheme.tertiary

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.demo_title), style = MaterialTheme.typography.titleMedium)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .semantics { contentDescription = label },
            ) {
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

                val limb = (box * 0.022f).coerceAtLeast(3f)
                for ((a, b) in PoseIndex.SKELETON) {
                    if (visible(a) && visible(b)) {
                        drawLine(bodyColor, point(a), point(b), strokeWidth = limb, cap = StrokeCap.Round)
                    }
                }
                // The neck and the head, which the camera skeleton does not draw.
                if (visible(PoseIndex.NOSE) && visible(PoseIndex.LEFT_SHOULDER) && visible(PoseIndex.RIGHT_SHOULDER)) {
                    val neck = Offset(
                        (point(PoseIndex.LEFT_SHOULDER).x + point(PoseIndex.RIGHT_SHOULDER).x) / 2f,
                        (point(PoseIndex.LEFT_SHOULDER).y + point(PoseIndex.RIGHT_SHOULDER).y) / 2f,
                    )
                    val head = point(PoseIndex.NOSE)
                    drawLine(bodyColor, neck, head, strokeWidth = limb, cap = StrokeCap.Round)
                    drawCircle(bodyColor, radius = box * 0.055f, center = head, style = Stroke(width = limb))
                }

                drawPhone(::at, phoneColor, box, front)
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
