package com.physiosaathi.reminders

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.physiosaathi.PhysioApp
import com.physiosaathi.domain.ReminderPlanner
import com.physiosaathi.steps.StepSampling
import com.physiosaathi.domain.ReminderSlot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Runs [block] in the background from a BroadcastReceiver.
 * goAsync() tells Android "I'm not finished yet" so the work is not killed.
 */
private fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            block()
        } catch (e: Exception) {
            Log.e("PhysioReceivers", "Reminder work failed", e)
        } finally {
            pending.finish()
        }
    }
}

/** Fires at a reminder time: shows what is still to do, then sets the next alarm. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as PhysioApp).container
        val day = intent.getLongExtra(EXTRA_DAY, -1)
        val minute = intent.getIntExtra(EXTRA_MINUTE, -1)
        runAsync {
            if (ReminderDecisions.isValidSlot(day, minute)) {
                val s = container.settingsRepository.settings.first()
                val db = container.database
                val content = ReminderPlanner.content(
                    ReminderSlot(day, minute),
                    s.exerciseRemindersOn, s.exerciseReminderTimes, s.medicineRemindersOn,
                    db.planDao().getExercises(), db.sessionDao().getBetween(day, day),
                    db.planDao().getMedicines(), db.doseDao().getBetween(day, day),
                )
                content.exerciseSessionsLeft?.let { Notifications.showExerciseReminder(context, it, day, minute) }
                val timeText = LocalTime.of(minute / 60, minute % 60)
                    .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(context.resources.configuration.locales[0]))
                Notifications.showMedicineReminder(context, day, minute, content.medicinesDue, timeText)
            }
            container.reminderScheduler.reschedule()
        }
    }

    companion object {
        const val EXTRA_DAY = "day"
        const val EXTRA_MINUTE = "minute"
    }
}

/** "Mark as taken" button on a medicine notification. */
class DoseTakenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as PhysioApp).container
        val ids = intent.getLongArrayExtra(EXTRA_MEDICINE_IDS) ?: return
        val day = intent.getLongExtra(EXTRA_DAY, -1)
        val minute = intent.getIntExtra(EXTRA_MINUTE, -1)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        runAsync {
            val now = System.currentTimeMillis()
            ids.forEach { id -> container.historyRepository.setDoseTaken(id, day, minute, taken = true, nowMillis = now) }
            Notifications.cancel(context, notificationId)
        }
    }

    companion object {
        private const val EXTRA_MEDICINE_IDS = "medicine_ids"
        private const val EXTRA_DAY = "day"
        private const val EXTRA_MINUTE = "minute"
        private const val EXTRA_NOTIFICATION_ID = "notification_id"

        fun pendingIntent(context: Context, notificationId: Int, medicineIds: List<Long>, day: Long, minute: Int): PendingIntent {
            val intent = Intent(context, DoseTakenReceiver::class.java)
                .putExtra(EXTRA_MEDICINE_IDS, medicineIds.toLongArray())
                .putExtra(EXTRA_DAY, day)
                .putExtra(EXTRA_MINUTE, minute)
                .putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            // requestCode = notificationId so each time slot gets its own button.
            return PendingIntent.getBroadcast(context, notificationId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}

/**
 * Alarms are forgotten when the phone restarts, and can be wrong after the clock or
 * time zone changes. This receiver sets the next reminder again in those cases.
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only react to the system events we listen for (ignore anything else).
        if (!ReminderDecisions.shouldReschedule(intent.action)) return
        val container = (context.applicationContext as PhysioApp).container
        // The step alarm is forgotten on a restart too, and a step total that quietly stopped
        // growing after a reboot would be worse than one that was never offered.
        StepSampling.schedule(context)
        runAsync {
            container.reminderScheduler.reschedule()
            // The automatic-backup alarm is forgotten on a restart too.
            com.physiosaathi.sync.AutoBackupScheduler.reschedule(context)
            // The counter restarted with the phone, so take a reading now to set the baseline.
            container.dailySteps.sample()
        }
    }
}

/**
 * "Remind me in 15 minutes" on a reminder, and the Settings test reminder.
 *
 * Two visits: the tap (ACTION_SNOOZE) cancels the notification and sets one alarm;
 * the alarm (ACTION_FIRE) looks up what is still to do for the ORIGINAL slot, so a
 * dose taken or a session finished in the meantime is not reminded about again.
 */
class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as PhysioApp).container
        val kind = intent.getStringExtra(EXTRA_KIND) ?: return
        val day = intent.getLongExtra(EXTRA_DAY, -1)
        val minute = intent.getIntExtra(EXTRA_MINUTE, -1)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        when (val decision = ReminderDecisions.snoozeDecision(intent.action, kind, day, minute)) {
            ReminderDecisions.SnoozeDecision.ScheduleSnooze -> {
                Notifications.cancel(context, notificationId)
                val fire = pendingIntent(context, notificationId, kind, day, minute, emptyList(), ACTION_FIRE)
                container.reminderScheduler.scheduleOneOff(SNOOZE_MS, fire)
            }
            ReminderDecisions.SnoozeDecision.ShowTest -> runAsync {
                Notifications.showTestReminder(context)
            }
            is ReminderDecisions.SnoozeDecision.ShowReminder -> runAsync {
                val s = container.settingsRepository.settings.first()
                val db = container.database
                val content = ReminderPlanner.content(
                    ReminderSlot(decision.day, decision.minuteOfDay),
                    s.exerciseRemindersOn, s.exerciseReminderTimes, s.medicineRemindersOn,
                    db.planDao().getExercises(), db.sessionDao().getBetween(decision.day, decision.day),
                    db.planDao().getMedicines(), db.doseDao().getBetween(decision.day, decision.day),
                )
                if (decision.kind == KIND_EXERCISE) {
                    content.exerciseSessionsLeft?.let {
                        Notifications.showExerciseReminder(context, it, decision.day, decision.minuteOfDay)
                    }
                } else if (decision.kind == KIND_MEDICINE) {
                    val timeText = LocalTime.of(decision.minuteOfDay / 60, decision.minuteOfDay % 60)
                        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(context.resources.configuration.locales[0]))
                    Notifications.showMedicineReminder(
                        context, decision.day, decision.minuteOfDay, content.medicinesDue, timeText,
                    )
                }
            }
            ReminderDecisions.SnoozeDecision.Ignore -> Unit
        }
    }

    companion object {
        const val KIND_EXERCISE = ReminderDecisions.KIND_EXERCISE
        const val KIND_MEDICINE = ReminderDecisions.KIND_MEDICINE
        const val KIND_TEST = ReminderDecisions.KIND_TEST
        const val SNOOZE_MS = ReminderDecisions.SNOOZE_MS
        const val TEST_DELAY_MS = ReminderDecisions.TEST_DELAY_MS

        private const val ACTION_SNOOZE = ReminderDecisions.ACTION_SNOOZE
        private const val ACTION_FIRE = ReminderDecisions.ACTION_FIRE
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_DAY = "day"
        private const val EXTRA_MINUTE = "minute"
        private const val EXTRA_NOTIFICATION_ID = "notification_id"

        fun pendingIntent(
            context: Context,
            notificationId: Int,
            kind: String,
            day: Long,
            minute: Int,
            medicineIds: List<Long>,
            action: String = ACTION_SNOOZE,
        ): PendingIntent {
            val intent = Intent(context, SnoozeReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_KIND, kind)
                .putExtra(EXTRA_DAY, day)
                .putExtra(EXTRA_MINUTE, minute)
                .putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            // Distinct request codes for snooze vs fire, per notification.
            val requestCode = ReminderDecisions.snoozeRequestCode(notificationId, action)
            return PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** The Settings test reminder, one minute from now. */
        fun scheduleTest(context: Context) {
            val container = (context.applicationContext as PhysioApp).container
            Notifications.createChannels(context)
            val fire = pendingIntent(context, 1001, KIND_TEST, -1, -1, emptyList(), ACTION_FIRE)
            container.reminderScheduler.scheduleOneOff(TEST_DELAY_MS, fire)
        }
    }
}
