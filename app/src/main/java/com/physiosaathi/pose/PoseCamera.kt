package com.physiosaathi.pose

import android.content.Context
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executor
import kotlin.coroutines.cancellation.CancellationException

/** What happened when we tried to start the camera. */
sealed interface CameraStartResult {
    /** Camera running. [isFront] tells which camera we really got (we fall back if one is missing). */
    data class Started(val isFront: Boolean, val analysis: ImageAnalysis) : CameraStartResult
    data object NoCamera : CameraStartResult
    data class Failed(val error: Throwable) : CameraStartResult
}

/**
 * Starts the camera with two "use cases":
 *  1. Preview: shows the picture on screen (inside [previewView]).
 *  2. ImageAnalysis: hands small frames to [analyzer] on [executor].
 * Both use a 4:3 picture so the skeleton drawing lines up with the preview.
 */
suspend fun startPoseCamera(
    context: Context,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    preferFront: Boolean,
    analyzer: ImageAnalysis.Analyzer,
    executor: Executor,
): CameraStartResult = try {
    val provider = ProcessCameraProvider.awaitInstance(context)

    // Use the preferred camera; if the phone does not have it, use the other one.
    val front = CameraSelector.DEFAULT_FRONT_CAMERA
    val back = CameraSelector.DEFAULT_BACK_CAMERA
    val (selector, isFront) = when {
        preferFront && provider.hasCamera(front) -> front to true
        !preferFront && provider.hasCamera(back) -> back to false
        provider.hasCamera(front) -> front to true
        provider.hasCamera(back) -> back to false
        else -> null to false
    }

    if (selector == null) {
        CameraStartResult.NoCamera
    } else {
        val fourByThree = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val preview = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(fourByThree).build())
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(fourByThree)
                    // Small frames are enough for pose detection and much faster to process.
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build(),
            )
            // If the model is still busy, throw away old frames and keep only the newest one.
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(executor, analyzer) }

        provider.unbindAll()
        provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
        CameraStartResult.Started(isFront, analysis)
    }
} catch (e: CancellationException) {
    throw e   // the screen was closed while starting: not an error
} catch (e: Exception) {
    CameraStartResult.Failed(e)
}
