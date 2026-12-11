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
