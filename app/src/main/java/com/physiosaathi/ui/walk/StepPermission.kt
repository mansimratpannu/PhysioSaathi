package com.physiosaathi.ui.walk

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.physiosaathi.PhysioApp
import com.physiosaathi.steps.StepSensor
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.util.startActivitySafely

/**
 * Permission to read the phone's step counter ("physical activity", Android 10+).
 *
 * Same shape as the notification permission: ask once with the system dialog, and after a
 * refusal send the patient to the app's settings page, because Android will not show the
 * dialog a second time. Re-checked whenever the screen comes back, so allowing it in
 * Settings and walking back into the app just works.
 */
@Composable
fun rememberStepPermission(onChanged: () -> Unit = {}): PermissionState {
    val context = LocalContext.current
    val sensor = (context.applicationContext as PhysioApp).container.stepSensor
    var granted by remember { mutableStateOf(sensor.hasPermission()) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askedOnce = true
        granted = sensor.hasPermission()
        onChanged()
    }
    LifecycleResumeEffect(Unit) {
        granted = sensor.hasPermission()
        onChanged()
        onPauseOrDispose { }
    }
    return PermissionState(granted) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !askedOnce) {
            launcher.launch(StepSensor.PERMISSION)
        } else {
            context.startActivitySafely(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/**
 * Permission to measure where the patient went, while they are recording.
 *
 * Built the same way as the step one, and asked for at the same moment: when somebody is
 * about to start an activity that covers ground. It is never asked for at launch -- a
 * rehabilitation app that wants your location before showing you anything has not earned it.
 */
@Composable
fun rememberLocationPermission(onChanged: () -> Unit = {}): PermissionState {
    val context = LocalContext.current
    val tracker = (context.applicationContext as PhysioApp).container.rideTracker
    var granted by remember { mutableStateOf(tracker.hasPermission()) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askedOnce = true
        granted = tracker.hasPermission()
        onChanged()
    }
    LifecycleResumeEffect(Unit) {
        granted = tracker.hasPermission()
        onChanged()
        onPauseOrDispose { }
    }
    return PermissionState(granted) {
        // Android stops showing the dialog after a refusal, and a button that then appears to
        // do nothing is worse than one that takes them where the switch actually is.
        if (!askedOnce) {
            launcher.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            context.startActivitySafely(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
