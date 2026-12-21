package com.physiosaathi.reminders

import com.physiosaathi.domain.ReminderSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The reminder decisions behind the receivers and scheduler: boot/clock reschedule,
 * snooze/test handling, and the ids and trigger times that keep reminders apart.
 * (What a reminder says is ReminderPlanner's, tested in RemindersTest.)
 */
class ReminderDecisionsTest {

    @Test
    fun `boot, update, clock, timezone and exact-alarm changes all reschedule`() {
        for (action in listOf(
            "android.intent.action.BOOT_COMPLETED",
            "android.intent.action.MY_PACKAGE_REPLACED",
            "android.intent.action.TIME_SET",
            "android.intent.action.TIMEZONE_CHANGED",
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )) {
            assertTrue(action, ReminderDecisions.shouldReschedule(action))
        }
    }

    @Test
    fun `anything else does not reschedule`() {
        assertFalse(ReminderDecisions.shouldReschedule(null))
        assertFalse(ReminderDecisions.shouldReschedule(""))
        assertFalse(ReminderDecisions.shouldReschedule("android.intent.action.BOOT_COMPLETED.extra"))
        assertFalse(ReminderDecisions.shouldReschedule(ReminderDecisions.ACTION_SNOOZE))
    }

    @Test
    fun `the snooze tap schedules, the snooze alarm shows the original slot`() {
        assertEquals(
            ReminderDecisions.SnoozeDecision.ScheduleSnooze,
            ReminderDecisions.snoozeDecision(
                ReminderDecisions.ACTION_SNOOZE, ReminderDecisions.KIND_MEDICINE, day = 20_000, minuteOfDay = 480,
            ),
        )
        assertEquals(
            ReminderDecisions.SnoozeDecision.ShowReminder(ReminderDecisions.KIND_MEDICINE, 20_000, 480),
            ReminderDecisions.snoozeDecision(
                ReminderDecisions.ACTION_FIRE, ReminderDecisions.KIND_MEDICINE, day = 20_000, minuteOfDay = 480,
            ),
        )
        assertEquals(
            ReminderDecisions.SnoozeDecision.ShowReminder(ReminderDecisions.KIND_EXERCISE, 20_000, 540),
            ReminderDecisions.snoozeDecision(
                ReminderDecisions.ACTION_FIRE, ReminderDecisions.KIND_EXERCISE, day = 20_000, minuteOfDay = 540,
            ),
        )
        assertEquals(15 * 60 * 1000L, ReminderDecisions.SNOOZE_MS)
    }

    @Test
    fun `the test reminder fires without a slot, a real one without a slot is ignored`() {
        assertEquals(
            ReminderDecisions.SnoozeDecision.ShowTest,
            ReminderDecisions.snoozeDecision(
                ReminderDecisions.ACTION_FIRE, ReminderDecisions.KIND_TEST, day = -1, minuteOfDay = -1,
            ),
        )
        assertEquals(60 * 1000L, ReminderDecisions.TEST_DELAY_MS)
        for (kind in listOf(ReminderDecisions.KIND_EXERCISE, ReminderDecisions.KIND_MEDICINE)) {
            assertEquals(
                ReminderDecisions.SnoozeDecision.Ignore,
                ReminderDecisions.snoozeDecision(ReminderDecisions.ACTION_FIRE, kind, day = -1, minuteOfDay = 480),
            )
            assertEquals(
                ReminderDecisions.SnoozeDecision.Ignore,
                ReminderDecisions.snoozeDecision(ReminderDecisions.ACTION_FIRE, kind, day = 20_000, minuteOfDay = -1),
            )
        }
    }

    @Test
    fun `unknown actions and kinds are ignored rather than guessed at`() {
        assertEquals(
            ReminderDecisions.SnoozeDecision.Ignore,
            ReminderDecisions.snoozeDecision("com.example.WHATEVER", ReminderDecisions.KIND_MEDICINE, 20_000, 480),
        )
        assertEquals(
            ReminderDecisions.SnoozeDecision.Ignore,
            ReminderDecisions.snoozeDecision(null, ReminderDecisions.KIND_MEDICINE, 20_000, 480),
        )
        assertEquals(
            ReminderDecisions.SnoozeDecision.Ignore,
            ReminderDecisions.snoozeDecision(ReminderDecisions.ACTION_FIRE, "something-else", 20_000, 480),
        )
    }

    @Test
    fun `each medicine time slot has its own notification, apart from exercise and test`() {
        assertEquals(2_480, ReminderDecisions.medicineNotificationId(480))
        assertEquals(3_260, ReminderDecisions.medicineNotificationId(1_260))
        val ids = setOf(
            ReminderDecisions.ID_EXERCISE,
            ReminderDecisions.ID_TEST,
            ReminderDecisions.medicineNotificationId(0),
            ReminderDecisions.medicineNotificationId(480),
            ReminderDecisions.medicineNotificationId(1_439),
        )
        assertEquals(5, ids.size)
    }

    @Test
    fun `snooze tap and snooze alarm never share a request code, nor do two notifications`() {
        val codes = listOf(1_000, 2_480, 3_260).flatMap { id ->
            listOf(
                ReminderDecisions.snoozeRequestCode(id, ReminderDecisions.ACTION_SNOOZE),
                ReminderDecisions.snoozeRequestCode(id, ReminderDecisions.ACTION_FIRE),
            )
        }
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun `a slot fires at its minute in the patient's timezone`() {
        val day = LocalDate.of(2026, 11, 2).toEpochDay()
        val slot = ReminderSlot(day, 9 * 60 + 30)
        val kolkata = ZoneId.of("Asia/Kolkata")
        // 09:30 in Kolkata is 04:00 UTC.
        assertEquals(
            LocalDate.of(2026, 11, 2).atTime(4, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            ReminderDecisions.triggerAtMillis(slot, kolkata),
        )
        assertEquals(
            LocalDate.of(2026, 11, 2).atTime(9, 30).toInstant(ZoneOffset.UTC).toEpochMilli(),
            ReminderDecisions.triggerAtMillis(slot, ZoneOffset.UTC),
        )
        // Midnight at the end of the day belongs to the next day, not this one.
        assertEquals(
            ReminderDecisions.triggerAtMillis(ReminderSlot(day + 1, 0), ZoneOffset.UTC),
            ReminderDecisions.triggerAtMillis(ReminderSlot(day, 1_440), ZoneOffset.UTC),
        )
    }

    @Test
    fun `every alarm place is written, empty places are cancelled`() {
        val a = ReminderSlot(20_000, 540)
        val b = ReminderSlot(20_000, 1_080)
        val c = ReminderSlot(20_001, 540)
        assertEquals(listOf(a, b, c), ReminderDecisions.alarmPlaces(listOf(a, b, c)))
        assertEquals(listOf(a, null, null), ReminderDecisions.alarmPlaces(listOf(a)))
        assertEquals(listOf(null, null, null), ReminderDecisions.alarmPlaces(emptyList()))
        assertEquals(3, ReminderDecisions.SLOTS_AHEAD)
    }

    @Test
    fun `only a real day and minute make a slot`() {
        assertTrue(ReminderDecisions.isValidSlot(0, 0))
        assertTrue(ReminderDecisions.isValidSlot(20_000, 1_439))
        assertFalse(ReminderDecisions.isValidSlot(-1, 480))
        assertFalse(ReminderDecisions.isValidSlot(20_000, -1))
    }

    @Test
    fun `the receiver constants still say what the decisions say`() {
        // PendingIntents already set on patients' phones carry these strings; they
        // must not drift when the decision code moves.
        assertEquals("exercise", SnoozeReceiver.KIND_EXERCISE)
        assertEquals("medicine", SnoozeReceiver.KIND_MEDICINE)
        assertEquals("test", SnoozeReceiver.KIND_TEST)
        assertEquals(15 * 60 * 1000L, SnoozeReceiver.SNOOZE_MS)
        assertEquals(60 * 1000L, SnoozeReceiver.TEST_DELAY_MS)
    }
}
