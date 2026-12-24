package com.physiosaathi.ui.session

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.physiosaathi.R
import com.physiosaathi.util.startActivitySafely

/**
 * Shows [content] only when camera permission is granted.
 * Otherwise explains why we need the camera and asks for it. If the user has
 * blocked the permission, offers a button to the phone's app settings instead.
 */
@Composable
fun CameraPermissionGate(
    onUseTapCounting: (() -> Unit)? = null,
    /** The exercise is a hold: without the camera it is timed, not tapped. */
    timed: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun isGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(isGranted()) }
    var askedBefore by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        askedBefore = true
    }

    // Check again when coming back from the phone's settings.
    LifecycleResumeEffect(Unit) {
        granted = isGranted()
        onPauseOrDispose { }
    }

    if (granted) {
        content()
        return
    }

    // After a refusal, Android stops showing the dialog if the user chose "Don't allow" twice.
    val blocked = askedBefore && activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.session_camera_permission_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(if (blocked) R.string.session_permission_denied else R.string.session_camera_permission_text),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (blocked) {
            Button(
                onClick = {
                    context.startActivitySafely(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.action_open_app_settings)) }
        } else {
            Button(
                onClick = { launcher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.action_allow_camera)) }
        }
        // Refusing the camera must not end the session: the patient can still do the
        // exercise and count by tapping, without form checking.
        if (onUseTapCounting != null) {
            OutlinedButton(
                onClick = onUseTapCounting,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(if (timed) R.string.action_start_timer else R.string.action_start_tapping)) }
            Text(
                stringResource(if (timed) R.string.session_timer_note else R.string.session_tap_note),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
