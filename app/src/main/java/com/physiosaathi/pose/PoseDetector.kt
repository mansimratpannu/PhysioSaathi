package com.physiosaathi.pose

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import com.physiosaathi.engine.PoseFrame
import java.io.Closeable

/**
 * Wraps MediaPipe's Pose Landmarker in "live stream" mode.
 *
 * You give it camera pictures with [detect]; a little later it calls [onResult] (on a
 * MediaPipe background thread) with the body points it found, or with null if no person
 * is in view. Pictures are only kept in memory: nothing is saved.
 */
class PoseDetector(
    context: Context,
    private val onResult: (PoseFrame?) -> Unit,
    private val onError: (Throwable) -> Unit,
) : Closeable {

    private val landmarker: PoseLandmarker

    init {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(MODEL_FILE)
            // CPU works on every phone and on the emulator. (GPU is faster but fails on some budget phones.)
            .setDelegate(Delegate.CPU)
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)                       // only track the patient
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { result: PoseLandmarkerResult, image -> onResult(toPoseFrame(result, image.width, image.height)) }
            .setErrorListener { e -> onError(e) }
            .build()
        landmarker = PoseLandmarker.createFromOptions(context, options)
    }

    /** Sends one upright camera picture to the model. [timestampMs] must always increase. */
    fun detect(bitmap: Bitmap, timestampMs: Long) {
        landmarker.detectAsync(BitmapImageBuilder(bitmap).build(), timestampMs)
    }

    override fun close() = landmarker.close()

    private fun toPoseFrame(result: PoseLandmarkerResult, width: Int, height: Int): PoseFrame? =
        poseFrameFrom(
            people = result.landmarks().map { person ->
                person.map { lm -> RawLandmark(lm.x(), lm.y(), lm.visibility().orElse(null)) }
            },
            imageWidth = width,
            imageHeight = height,
            timestampMs = result.timestampMs(),
        )

    companion object {
        /** The "lite" model is the smallest and fastest: best for budget phones. Stored in app/src/main/assets. */
        const val MODEL_FILE = "pose_landmarker_lite.task"
    }
}
