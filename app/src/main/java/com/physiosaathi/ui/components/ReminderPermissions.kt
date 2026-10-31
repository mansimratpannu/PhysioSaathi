package com.physiosaathi.ui.components

import android.Manifest
import android.content.Intent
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
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.physiosaathi.PhysioApp
import com.physiosaathi.reminders.Notifications
import com.physiosaathi.util.startActivitySafely

/** Whether notifications are allowed, and a function that asks for them. */
class PermissionState(val granted: Boolean, val request: () -> Unit)

/**
 * Notification permission (Android 13+ asks the user; older phones may have turned them off).
 * The first time we show the system dialog; if the user said no before, we open the app's
 * notification settings instead. Re-checked whenever the screen comes back.
 */
@Composable
fun rememberNotificationPermission(): PermissionState {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Notifications.canNotify(context)) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askedOnce = true
        granted = Notifications.canNotify(context)
    }
    LifecycleResumeEffect(Unit) {
        granted = Notifications.canNotify(context)
        onPauseOrDispose { }
    }
    return PermissionState(granted) {
        if (Build.VERSION.SDK_INT >= 33 && !askedOnce) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.startActivitySafely(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/**
 * Exact alarm permission ("Alarms & reminders", Android 12+). Without it reminders still work,
 * but may arrive a few minutes late.
 */
@Composable
fun rememberExactAlarmPermission(): PermissionState {
    val context = LocalContext.current
    val scheduler = (context.applicationContext as PhysioApp).container.reminderScheduler
    var granted by remember { mutableStateOf(scheduler.canScheduleExact()) }
    LifecycleResumeEffect(Unit) {
        granted = scheduler.canScheduleExact()
        onPauseOrDispose { }
    }
    return PermissionState(granted) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.startActivitySafely(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
