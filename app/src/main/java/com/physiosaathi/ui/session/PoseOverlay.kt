package com.physiosaathi.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.PoseIndex
import kotlin.math.max

/**
 * Draws the skeleton (white lines + coloured dots) on top of the camera preview.
 *
 * The preview fills the screen and crops the picture ("FILL_CENTER"), so we scale and
 * shift the points the same way. The front camera preview is shown mirrored (like a
 * mirror), so for the front camera we mirror the drawing too.
 */
@Composable
fun PoseOverlay(frame: PoseFrame?, mirror: Boolean, modifier: Modifier = Modifier, jointColor: Color = Color(0xFF4DD0E1)) {
    Canvas(modifier) {
        if (frame == null) return@Canvas
        val scale = max(size.width / frame.imageWidth, size.height / frame.imageHeight)
        val dx = (size.width - frame.imageWidth * scale) / 2f
        val dy = (size.height - frame.imageHeight * scale) / 2f

        fun screenPoint(i: Int): Offset {
            val lm = frame.landmarks[i]
            val x = lm.x * frame.imageWidth * scale + dx
            val y = lm.y * frame.imageHeight * scale + dy
            return Offset(if (mirror) size.width - x else x, y)
        }
        fun visible(i: Int) = frame.landmarks.getOrNull(i)?.let { it.visibility >= PoseFrame.MIN_VISIBILITY } ?: false

        val lineWidth = 5.dp.toPx()
        for ((a, b) in PoseIndex.SKELETON) {
            if (visible(a) && visible(b)) {
                drawLine(Color.White, screenPoint(a), screenPoint(b), strokeWidth = lineWidth, cap = StrokeCap.Round)
            }
        }
        for (i in PoseIndex.LEFT_SHOULDER until PoseIndex.COUNT) {
            if (visible(i)) drawCircle(jointColor, radius = 6.dp.toPx(), center = screenPoint(i))
        }
    }
}
