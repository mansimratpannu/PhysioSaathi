package com.physiosaathi.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.PoseIndex
import kotlin.math.max

/**
 * What the live gauge should show. Worked out by the session screen from the engine's angle.
 *
 * @param anchor the landmark(s) the ring is centred on; two means "use the midpoint".
 * @param progress how far the joint has travelled from the resting angle to the target, 0 to 1.
 * @param atTarget true once the target angle is reached, so this repetition will count.
 */
data class PoseGauge(
    val anchor: List<Int>,
    val progress: Float,
    val atTarget: Boolean,
) {
    /** How much of the ring is bright, in degrees. Progress outside 0..1 is clamped. */
    val sweepDegrees: Float get() = 360f * progress.coerceIn(0f, 1f)
}

/**
 * Where camera points land on the screen.
 *
 * The preview fills the screen and crops the picture ("FILL_CENTER"), so points are
 * scaled by whichever dimension needs the larger scale and shifted by half the crop;
 * the front camera preview is mirrored, so the drawing is too. Plain numbers, apart
 * from the Canvas, so the mapping can be unit-tested: a skeleton drawn in the wrong
 * place is worse than none, because the patient lines themselves up against it.
 */
class OverlayMapping(
    private val frame: PoseFrame,
    private val screenWidth: Float,
    private val screenHeight: Float,
    private val mirror: Boolean,
) {
    private val scale = max(screenWidth / frame.imageWidth, screenHeight / frame.imageHeight)
    private val dx = (screenWidth - frame.imageWidth * scale) / 2f
    private val dy = (screenHeight - frame.imageHeight * scale) / 2f

    /** Landmark [index] in screen pixels. */
    fun screenPoint(index: Int): Offset {
        val lm = frame.landmarks[index]
        val x = lm.x * frame.imageWidth * scale + dx
        val y = lm.y * frame.imageHeight * scale + dy
        return Offset(if (mirror) screenWidth - x else x, y)
    }

    /** True when landmark [index] is seen well enough to draw. Missing points are not drawn. */
    fun visible(index: Int): Boolean =
        frame.landmarks.getOrNull(index)?.let { it.visibility >= PoseFrame.MIN_VISIBILITY } ?: false

    /**
     * The centre of the gauge ring for [gauge], or null when it must not be drawn:
     * no anchor, or an anchor joint that cannot be seen. A ring floating over the
     * room is worse than no ring.
     */
    fun gaugeCentre(gauge: PoseGauge): Offset? {
        if (gauge.anchor.isEmpty() || !gauge.anchor.all { visible(it) }) return null
        val points = gauge.anchor.map { screenPoint(it) }
        return Offset(
            points.sumOf { it.x.toDouble() }.toFloat() / points.size,
            points.sumOf { it.y.toDouble() }.toFloat() / points.size,
        )
    }
}

/** Amber while the patient is still moving towards the target angle. */
private val GaugeMoving = Color(0xFFFFB300)

/** Green the moment the target angle is reached. */
private val GaugeReached = Color(0xFF66BB6A)

/**
 * Draws the skeleton (white lines + coloured dots) on top of the camera preview, and — when
 * [gauge] is given — a ring around the joint being measured.
 *
 * The ring is the patient's only way of knowing how far through a repetition they are. The
 * engine already measures the angle on every frame against two thresholds, but without the
 * ring that measurement is invisible until the count jumps: someone who is not bending far
 * enough gets no feedback at all, they just see a number that refuses to move.
 *
 * The preview fills the screen and crops the picture ("FILL_CENTER"), so we scale and
 * shift the points the same way. The front camera preview is shown mirrored (like a
 * mirror), so for the front camera we mirror the drawing too.
 */
@Composable
fun PoseOverlay(
    frame: PoseFrame?,
    mirror: Boolean,
    modifier: Modifier = Modifier,
    jointColor: Color = Color(0xFF4DD0E1),
    gauge: PoseGauge? = null,
) {
    Canvas(modifier) {
        if (frame == null) return@Canvas
        val mapping = OverlayMapping(frame, size.width, size.height, mirror)
        fun screenPoint(i: Int): Offset = mapping.screenPoint(i)
        fun visible(i: Int) = mapping.visible(i)

        val lineWidth = 5.dp.toPx()
        for ((a, b) in PoseIndex.SKELETON) {
            if (visible(a) && visible(b)) {
                drawLine(Color.White, screenPoint(a), screenPoint(b), strokeWidth = lineWidth, cap = StrokeCap.Round)
            }
        }
        for (i in PoseIndex.LEFT_SHOULDER until PoseIndex.COUNT) {
            if (visible(i)) drawCircle(jointColor, radius = 6.dp.toPx(), center = screenPoint(i))
        }

        // The gauge. Skipped when the joint itself cannot be seen, rather than drawn in the
        // wrong place: a ring floating over the room is worse than no ring.
        if (gauge == null) return@Canvas
        val centre = mapping.gaugeCentre(gauge) ?: return@Canvas
        val radius = 40.dp.toPx()
        val topLeft = Offset(centre.x - radius, centre.y - radius)
        val arcSize = Size(radius * 2, radius * 2)
        val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)

        // The faint full circle is the whole movement the doctor asked for; the bright arc is
        // how much of it the patient has done. Starting at the top (-90°) and going clockwise
        // reads the same way as a clock face.
        drawArc(Color.White.copy(alpha = 0.3f), 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(
            color = if (gauge.atTarget) GaugeReached else GaugeMoving,
            startAngle = -90f,
            sweepAngle = gauge.sweepDegrees,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke,
        )
    }
}
