package com.physiosaathi.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.physiosaathi.PhysioApp
import com.physiosaathi.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sets the daily automatic-backup alarm, in the same style as the reminders: an
 * inexact alarm (the exact minute does not matter), re-set after every run and after
 * every reboot. No WorkManager: one alarm is all this needs, and the reminder chain
 * already proves the pattern on the phones this app runs on.
 */
object AutoBackupScheduler {

    private const val TAG = "AutoBackup"
    private const val REQUEST_CODE = 7101

    /**
     * Sets the next run about a day after the last attempt, or cancels if it is off.
     *
     * The settings are passed in rather than fetched from the application object. Reaching for
     * [PhysioApp.container] here made this unusable anywhere the application is not the real
     * one -- a unit test, most of all -- and a view model calling it would hang instead of
     * fail, which is the worst way for a dependency to announce itself. Every caller already
     * holds the repository.
     */
    suspend fun reschedule(context: Context, settings: SettingsRepository) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val pending = pendingIntent(context)
        val shouldRun = AutoBackup.shouldRun(
            enabled = settings.autoBackupOn(),
            backupAllowed = settings.backupAllowed(),
            serverAddress = settings.serverAddress(),
            hasStoredToken = settings.storedBackupToken() != null,
        )
        if (!shouldRun) {
            alarmManager.cancel(pending)
            return
        }
        val delay = AutoBackup.delayMillis(System.currentTimeMillis(), settings.lastAutoBackupAt())
        // A window, not an exact time: Android may batch it with other work and save
        // battery. setWindow needs no exact-alarm permission.
        alarmManager.setWindow(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + delay,
            60L * 60 * 1000,
            pending,
        )
        Log.d(TAG, "Next automatic backup in about ${delay / 60000} minutes")
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        alarmManager.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, AutoBackupReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/** Fires about once a day: backs up quietly, then sets the next alarm. No notification. */
class AutoBackupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as PhysioApp).container
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val outcome = container.syncRepository.autoBackup()
                Log.d("AutoBackup", "Automatic backup: $outcome")
            } catch (e: Exception) {
                Log.e("AutoBackup", "Automatic backup failed", e)
            } finally {
                try {
                    AutoBackupScheduler.reschedule(context, container.settingsRepository)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
