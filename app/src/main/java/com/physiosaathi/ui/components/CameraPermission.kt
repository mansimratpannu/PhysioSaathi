package com.physiosaathi.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Camera permission, for asking during onboarding.
 *
 * The exercise session has always asked for this itself, at the moment the camera is needed.
 * That still happens and is still the fallback: this is only so somebody whose goal needs the
 * camera can be asked once, up front, with an explanation beside the question rather than a
 * bare system dialog over a screen they have not seen yet.
 */
@Composable
fun rememberCameraPermission(): PermissionState {
    val context = LocalContext.current
    fun check() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(check()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = check()
    }
    // Re-checked on resume, so granting it in Settings is noticed when the user comes back.
    LifecycleResumeEffect(Unit) {
        granted = check()
        onPauseOrDispose { }
    }
    return PermissionState(granted) { launcher.launch(Manifest.permission.CAMERA) }
}
