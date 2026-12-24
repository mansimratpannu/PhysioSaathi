package com.physiosaathi.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.physiosaathi.MainActivity
import com.physiosaathi.R
import com.physiosaathi.data.db.MedicineEntity

/**
 * Creates the notification channels and shows reminder notifications.
 * Notification texts use the app's current language.
 */
object Notifications {
    private const val CHANNEL_EXERCISE = "exercise_reminders"
    private const val CHANNEL_MEDICINE = "medicine_reminders"
    private const val CHANNEL_PLAN = "doctor_plan"
    private const val ID_PLAN = ReminderDecisions.ID_PLAN
    private const val ID_EXERCISE = ReminderDecisions.ID_EXERCISE
    private const val ID_TEST = ReminderDecisions.ID_TEST

    /** Safe to call many times (Android updates the names if the language changed). */
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_EXERCISE, context.getString(R.string.channel_exercise), NotificationManager.IMPORTANCE_HIGH),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_MEDICINE, context.getString(R.string.channel_medicine), NotificationManager.IMPORTANCE_HIGH),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PLAN, context.getString(R.string.channel_plan), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    /**
     * The doctor has given them a plan, or changed it. It says no more than that: what somebody
     * takes and does is not for the lock screen, and the app says exactly what changed.
     */
    fun showPlanUpdated(context: Context, doctorName: String) {
        if (!canNotify(context)) return
        val title = if (doctorName.isBlank()) {
            context.getString(R.string.plan_news_title)
        } else {
            context.getString(R.string.plan_news_title_named, doctorName)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PLAN)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notif_plan_text))
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .build()
        notify(context, ID_PLAN, notification)
    }

    /** True if we are allowed to show notifications (Android 13+ asks the user). */
    fun canNotify(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun showExerciseReminder(context: Context, sessionsLeft: Int, day: Long = -1, minuteOfDay: Int = -1) {
        if (!canNotify(context)) return
        val text = context.resources.getQuantityString(R.plurals.notif_exercise_text, sessionsLeft, sessionsLeft)
        val notification = NotificationCompat.Builder(context, CHANNEL_EXERCISE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_exercise_title))
            .setContentText(text)
            .setContentIntent(openAppIntent(context))
            .apply {
                if (day >= 0 && minuteOfDay >= 0) {
                    addAction(
                        0,
                        context.getString(R.string.notif_snooze),
                        SnoozeReceiver.pendingIntent(context, ID_EXERCISE, SnoozeReceiver.KIND_EXERCISE, day, minuteOfDay, emptyList()),
                    )
                }
            }
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        notify(context, ID_EXERCISE, notification)
    }

    fun showMedicineReminder(context: Context, day: Long, minuteOfDay: Int, medicines: List<MedicineEntity>, timeText: String) {
        if (!canNotify(context) || medicines.isEmpty()) return
        val text = medicines.joinToString(", ") { "${it.name} (${it.dose})" }
        val notificationId = ReminderDecisions.medicineNotificationId(minuteOfDay)
        val markTaken = DoseTakenReceiver.pendingIntent(context, notificationId, medicines.map { it.id }, day, minuteOfDay)
        val notification = NotificationCompat.Builder(context, CHANNEL_MEDICINE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_medicine_title, timeText))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(context))
            .addAction(0, context.getString(R.string.notif_mark_taken), markTaken)
            .addAction(
                0,
                context.getString(R.string.notif_snooze),
                SnoozeReceiver.pendingIntent(context, notificationId, SnoozeReceiver.KIND_MEDICINE, day, minuteOfDay, medicines.map { it.id }),
            )
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        notify(context, notificationId, notification)
    }

    /** The Settings test reminder: proves alarms and notifications work on this phone. */
    fun showTestReminder(context: Context) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_EXERCISE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_test_title))
            .setContentText(context.getString(R.string.notif_test_text))
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        notify(context, ID_TEST, notification)
    }

    fun cancel(context: Context, notificationId: Int) = NotificationManagerCompat.from(context).cancel(notificationId)

    @Suppress("MissingPermission") // checked in canNotify()
    private fun notify(context: Context, id: Int, notification: android.app.Notification) {
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
