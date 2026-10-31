package com.physiosaathi.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.ReminderPlanner
import com.physiosaathi.domain.ReminderSlot
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Keeps exactly ONE alarm set: the next reminder (exercise or medicine).
 * When it goes off, [AlarmReceiver] shows the notification(s) and calls [reschedule]
 * to set the following one.
 *
 * Exact alarms: on Android 12+ the user may have to allow "Alarms & reminders".
 * If not allowed we fall back to an inexact alarm (may be a few minutes late).
 */
class ReminderScheduler(
    private val context: Context,
    private val settings: SettingsRepository,
    private val database: PhysioDatabase,
) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    /** True if Android allows exact alarms for this app. */
    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    /** Works out the next reminder time and sets (or cancels) the alarm. */
    suspend fun reschedule() {
        val s = settings.settings.first()
        val today = todayEpochDay()
        val dao = database.planDao()
        val times = ReminderPlanner.reminderTimes(
            s.exerciseRemindersOn, s.exerciseReminderTimes, s.medicineRemindersOn,
            dao.getExercises(), dao.getMedicines(), today,
        )
        val slot = ReminderPlanner.next(LocalDateTime.now(), times)
        if (slot == null) {
            alarmManager.cancel(alarmIntent(null))
            Log.d(TAG, "No reminders to schedule")
            return
        }
        val triggerAt = LocalDate.ofEpochDay(slot.day).atStartOfDay(ZoneId.systemDefault())
            .plusMinutes(slot.minuteOfDay.toLong()).toInstant().toEpochMilli()
        val pending = alarmIntent(slot)
        try {
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        } catch (e: SecurityException) {
            // Exact-alarm permission was removed a moment ago: use the inexact fallback.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
        Log.d(TAG, "Next reminder: day ${slot.day}, minute ${slot.minuteOfDay}")
    }

    /** The same PendingIntent every time (so a new alarm replaces the old one). */
    private fun alarmIntent(slot: ReminderSlot?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            if (slot != null) {
                putExtra(AlarmReceiver.EXTRA_DAY, slot.day)
                putExtra(AlarmReceiver.EXTRA_MINUTE, slot.minuteOfDay)
            }
        }
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private companion object {
        const val TAG = "ReminderScheduler"
    }
}
