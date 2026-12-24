@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowNotificationManager

/**
 * The scheduler and notifications against Android's shadows: alarms really set and
 * cancelled, notifications really posted with their buttons. The decisions behind
 * them are in ReminderDecisionsTest; what a reminder says is in RemindersTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ReminderSchedulerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val scheduler = ReminderScheduler(context, settings, database)
    private val today = todayEpochDay()

    private val alarmShadow: ShadowAlarmManager
        get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val notificationShadow: ShadowNotificationManager
        get() = shadowOf(context.getSystemService(NotificationManager::class.java))

    @Before
    fun setUp() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(context)
    }

    @After
    fun tearDown() = database.close()

    private suspend fun seedPlanAndMedicine() {
        database.planDao().insertExercise(
            PlanExerciseEntity(exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 2, startDay = today - 5),
        )
        database.planDao().insertMedicine(
            MedicineEntity(name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480, 1_260), startDay = today - 5),
        )
    }

    @Test
    fun `reschedule sets the next three reminders ahead, earliest first`() = runTest {
        seedPlanAndMedicine()
        scheduler.reschedule()

        val alarms = alarmShadow.scheduledAlarms
        assertEquals(ReminderDecisions.SLOTS_AHEAD, alarms.size)
        val triggers = alarms.map { it.triggerAtMs }
        assertEquals(triggers.sorted(), triggers)
        assertTrue("all in the future", triggers.all { it > System.currentTimeMillis() - 60_000 })
    }

    @Test
    fun `turning reminders off cancels the alarms that were set`() = runTest {
        seedPlanAndMedicine()
        scheduler.reschedule()
        assertEquals(3, alarmShadow.scheduledAlarms.size)

        settings.setExerciseRemindersOn(false)
        settings.setMedicineRemindersOn(false)
        scheduler.reschedule()
        assertTrue(alarmShadow.scheduledAlarms.isEmpty())
    }

    @Test
    fun `no plan and no medicines means no alarms, not a crash`() = runTest {
        scheduler.reschedule()
        assertTrue(alarmShadow.scheduledAlarms.isEmpty())
    }

    @Test
    fun `a snooze or test one-off is set for the delay asked for`() {
        val pending = PendingIntent.getBroadcast(
            context, 42, Intent(context, SnoozeReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val before = System.currentTimeMillis()
        scheduler.scheduleOneOff(ReminderDecisions.SNOOZE_MS, pending)
        val alarm = alarmShadow.scheduledAlarms.single()
        assertTrue(alarm.triggerAtMs in (before + ReminderDecisions.SNOOZE_MS)..(before + ReminderDecisions.SNOOZE_MS + 5_000))
    }

    @Test
    fun `channels are created once and can be created again`() {
        Notifications.createChannels(context)
        Notifications.createChannels(context)
        val channels = context.getSystemService(NotificationManager::class.java).notificationChannels
        assertEquals("exercises, medicines and the doctor's plan", 3, channels.map { it.id }.toSet().size)
        assertEquals(3, channels.size)
    }

    @Test
    fun `a new plan is announced with the doctor's name and nothing from the plan`() {
        Notifications.showPlanUpdated(context, "Dr Rao")
        Notifications.showPlanUpdated(context, "Dr Rao")

        assertEquals("a second change replaces the first", 1, notificationShadow.allNotifications.size)
        val posted = notificationShadow.getNotification(ReminderDecisions.ID_PLAN)
        assertTrue(posted.extras.getCharSequence("android.title").toString().contains("Dr Rao"))
        assertEquals(context.getString(R.string.notif_plan_text), posted.extras.getCharSequence("android.text").toString())
    }

    @Test
    fun `a medicine reminder names the medicines and offers taken and snooze`() {
        val calcium = MedicineEntity(id = 3, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today)
        Notifications.showMedicineReminder(context, today, 480, listOf(calcium), "8:00 AM")

        assertEquals(1, notificationShadow.allNotifications.size)
        val posted = notificationShadow.getNotification(ReminderDecisions.medicineNotificationId(480))
        assertEquals(2, posted.actions.size)
        val text = posted.extras.getCharSequence("android.text").toString()
        assertTrue(text.contains("Calcium"))
    }

    @Test
    fun `no medicines due means no medicine notification`() {
        Notifications.showMedicineReminder(context, today, 480, emptyList(), "8:00 AM")
        assertTrue(notificationShadow.allNotifications.isEmpty())
    }

    @Test
    fun `an exercise reminder offers snooze only when it knows its slot`() {
        Notifications.showExerciseReminder(context, sessionsLeft = 2, day = today, minuteOfDay = 540)
        var posted = notificationShadow.getNotification(ReminderDecisions.ID_EXERCISE)
        assertEquals(1, posted.actions.size)

        Notifications.cancel(context, ReminderDecisions.ID_EXERCISE)
        Notifications.showExerciseReminder(context, sessionsLeft = 1)
        posted = notificationShadow.getNotification(ReminderDecisions.ID_EXERCISE)
        assertTrue(posted.actions.isNullOrEmpty())
    }

    @Test
    fun `the test reminder posts under its own id`() {
        Notifications.showTestReminder(context)
        assertEquals(1, notificationShadow.allNotifications.size)
        assertTrue(notificationShadow.getNotification(ReminderDecisions.ID_TEST) != null)
    }

    @Test
    fun `an unknown broadcast does not touch the app`() {
        // Returns before reaching for the app container: a stray broadcast must
        // never crash or reschedule anything.
        RescheduleReceiver().onReceive(context, Intent("com.example.WHATEVER"))
        assertTrue(alarmShadow.scheduledAlarms.isEmpty())
    }
}
