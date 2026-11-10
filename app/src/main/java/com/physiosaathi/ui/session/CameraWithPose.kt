package com.physiosaathi.ui.session

import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.physiosaathi.R
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.pose.CameraStartResult
import com.physiosaathi.pose.PoseAnalyzer
import com.physiosaathi.pose.PoseDetector
import com.physiosaathi.pose.startPoseCamera
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

private const val TAG = "CameraWithPose"

/** The camera state shown to the user. */
private sealed interface CameraUi {
    data object Starting : CameraUi
    data object Running : CameraUi
    data class Error(val messageRes: Int) : CameraUi
}

/**
 * Camera preview with the live skeleton drawn on top.
 *
 * This composable owns the camera and the pose model: they start when it appears
 * on screen and are closed when it disappears. Each result is passed to [onPose]
 * (null = no person found). Camera pictures are never stored.
 *
 * @param preferFront use the front (selfie) camera if the phone has one.
 * @param pose the latest result, used to draw the skeleton.
 * @param gauge the live angle ring to draw on the measured joint, or null for none.
 */
@Composable
fun CameraWithPose(
    preferFront: Boolean,
    pose: PoseFrame?,
    onPose: (PoseFrame?) -> Unit,
    modifier: Modifier = Modifier,
    gauge: PoseGauge? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnPose by rememberUpdatedState(onPose)

    var cameraUi by remember { mutableStateOf<CameraUi>(CameraUi.Starting) }
    var showingFront by remember { mutableStateOf(preferFront) }
    var retryKey by remember { mutableIntStateOf(0) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView mode: plays nicely with Compose drawing on top, also on the emulator.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    // One background thread for analysing frames, and the pose model. Both live as long as this screen.
    val executor = remember { Executors.newSingleThreadExecutor() }
    // Declared FIRST so that it is cleaned up LAST (Compose disposes effects in reverse order):
    // the model below must be closed on this thread before the thread is shut down.
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    val detector: PoseDetector? = remember(retryKey) {
        try {
            PoseDetector(
                context.applicationContext,
                onResult = { frame -> currentOnPose(frame) },
                onError = { e -> Log.w(TAG, "Pose model error", e) },
            )
        } catch (e: Exception) {
            Log.e(TAG, "Could not load the pose model", e)
            null
        }
    }
    var analysis by remember { mutableStateOf<ImageAnalysis?>(null) }

    // Start (or restart) the camera when the preferred camera changes or the user taps "Try again".
    LaunchedEffect(preferFront, detector) {
        if (detector == null) {
            cameraUi = CameraUi.Error(R.string.session_model_error)
            return@LaunchedEffect
        }
        cameraUi = CameraUi.Starting
        val result = startPoseCamera(context, lifecycleOwner, previewView, preferFront, PoseAnalyzer(detector), executor)
        cameraUi = when (result) {
            is CameraStartResult.Started -> {
                showingFront = result.isFront
                analysis = result.analysis
                CameraUi.Running
            }
            CameraStartResult.NoCamera -> CameraUi.Error(R.string.session_no_camera)
            is CameraStartResult.Failed -> {
                Log.e(TAG, "Camera failed", result.error)
                CameraUi.Error(R.string.session_camera_error)
            }
        }
    }

    // Clean up when leaving the screen: stop analysing, then close the model on the same thread
    // (so it is never closed while a frame is still being processed).
    DisposableEffect(detector) {
        onDispose {
            analysis?.clearAnalyzer()
            detector?.let { d ->
                try {
                    executor.execute { d.close() }
                } catch (e: RejectedExecutionException) {
                    d.close()   // thread already stopped: close here instead
                }
            }
        }
    }

    // Keep the screen awake during the exercise.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Box(modifier.background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        PoseOverlay(frame = pose, mirror = showingFront, modifier = Modifier.fillMaxSize(), gauge = gauge)

        when (val ui = cameraUi) {
            CameraUi.Starting -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            CameraUi.Running -> Unit
            is CameraUi.Error -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(ui.messageRes), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                Button(onClick = { retryKey++ }) { Text(stringResource(R.string.action_try_again)) }
            }
        }
    }
}
