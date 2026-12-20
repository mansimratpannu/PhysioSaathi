package com.physiosaathi.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DemoMedicines
import com.physiosaathi.domain.ReminderPlanner
import com.physiosaathi.domain.ReminderSlot
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Keeps the next few reminders (exercise or medicine) set as alarms.
 * When one goes off, [AlarmReceiver] shows the notification(s) and calls [reschedule],
 * which sets the following ones again.
 *
 * Why more than one: Android forgets the alarms of an app that is force-stopped, and some phone
 * makers let a battery saver drop them as well. With only the next alarm set, a single lost alarm
 * would stop reminders for good until the app was opened again. The spares keep the chain going.
 * A reminder arriving twice does no harm: [AlarmReceiver] looks up what is still to do, so an
 * exercise already finished or a dose already taken shows no notification.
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

    /** Works out the next reminder times and sets (or cancels) the alarms. */
    suspend fun reschedule() {
        val s = settings.settings.first()
        val today = todayEpochDay()
        val dao = database.planDao()
        val times = ReminderPlanner.reminderTimes(
            s.exerciseRemindersOn, s.exerciseReminderTimes, s.medicineRemindersOn,
            // Sample medicines loaded for a demo ring no reminders.
            dao.getExercises(), DemoMedicines.withoutDemo(dao.getMedicines(), s.demoMedicineIds), today,
        )
        val slots = ReminderPlanner.nextSlots(LocalDateTime.now(), times, count = SLOTS_AHEAD)
        // Every place is written every time: a place we no longer need must be cancelled,
        // or an alarm set earlier would still go off.
        for (index in 0 until SLOTS_AHEAD) {
            val slot = slots.getOrNull(index)
            if (slot == null) cancel(index) else set(index, slot)
        }
        Log.d(TAG, if (slots.isEmpty()) "No reminders to schedule" else "Next reminders: $slots")
    }

    /** Sets the alarm in place [index] to [slot], replacing whatever was there before. */
    private fun set(index: Int, slot: ReminderSlot) {
        val triggerAt = LocalDate.ofEpochDay(slot.day).atStartOfDay(ZoneId.systemDefault())
            .plusMinutes(slot.minuteOfDay.toLong()).toInstant().toEpochMilli()
        val pending = alarmIntent(index, slot)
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
    }

    /**
     * One alarm [delayMs] from now, for a snoozed reminder or the test reminder.
     * Exact when allowed, inexact otherwise, like the daily reminders.
     */
    fun scheduleOneOff(delayMs: Long, pending: PendingIntent) {
        val triggerAt = System.currentTimeMillis() + delayMs
        try {
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    /** Removes the alarm in place [index], if there is one. */
    private fun cancel(index: Int) {
        // FLAG_NO_CREATE only looks for an alarm that already exists (extras are ignored when
        // matching), so we do not build a PendingIntent just to throw it away again.
        val pending = PendingIntent.getBroadcast(
            context,
            index,
            Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pending)
        pending.cancel()
    }

    /** One PendingIntent per place [index], so setting it again replaces that alarm only. */
    private fun alarmIntent(index: Int, slot: ReminderSlot): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .putExtra(AlarmReceiver.EXTRA_DAY, slot.day)
            .putExtra(AlarmReceiver.EXTRA_MINUTE, slot.minuteOfDay)
        return PendingIntent.getBroadcast(context, index, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private companion object {
        const val TAG = "ReminderScheduler"

        /**
         * How many reminders ahead we keep set. One would be enough while everything works;
         * the spares are what stop a single dropped alarm from ending the chain.
         */
        const val SLOTS_AHEAD = 3
    }
}
