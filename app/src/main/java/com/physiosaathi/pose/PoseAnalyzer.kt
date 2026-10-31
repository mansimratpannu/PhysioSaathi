package com.physiosaathi.pose

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/**
 * Receives camera frames from CameraX and passes some of them to the [PoseDetector].
 *
 * To stay smooth on budget phones we:
 *  - get small frames (about 640x480) from CameraX,
 *  - let CameraX drop old frames (STRATEGY_KEEP_ONLY_LATEST, set up in PoseCamera),
 *  - and send at most [maxFps] frames per second to the model.
 */
class PoseAnalyzer(
    private val detector: PoseDetector,
    maxFps: Int = 15,
) : ImageAnalysis.Analyzer {

    private val minIntervalMs = 1000L / maxFps
    private var lastSentMs = 0L

    override fun analyze(image: ImageProxy) {
        image.use { frame ->
            val now = SystemClock.uptimeMillis()
            if (now - lastSentMs < minIntervalMs) return   // too soon: skip this frame
            lastSentMs = now

            val upright = frame.toBitmap().rotate(frame.imageInfo.rotationDegrees)
            detector.detect(upright, now)
        }
        // The frame is closed here (by "use"), which tells CameraX we are ready for the next one.
    }

    private fun Bitmap.rotate(degrees: Int): Bitmap {
        if (degrees == 0) return this
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }
}
