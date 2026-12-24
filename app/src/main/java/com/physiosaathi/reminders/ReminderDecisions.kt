package com.physiosaathi.reminders

import com.physiosaathi.domain.ReminderSlot
import java.time.LocalDate
import java.time.ZoneId

/*
 * The reminder decisions that do not need Android: which system events mean "set the
 * alarms again", what a snooze intent is asking for, and the numbers (notification
 * ids, request codes, trigger times) that keep one reminder from replacing another.
 * The receivers and scheduler carry these out; keeping the decisions here is what
 * lets them be unit-tested without a phone. The action strings are written out
 * rather than taken from Intent constants so this file stays plain Kotlin -- the
 * values are Android's and never change.
 */
object ReminderDecisions {

    /** System events after which alarms may be gone or wrong, so they are set again. */
    val RESCHEDULE_ACTIONS = setOf(
        "android.intent.action.BOOT_COMPLETED",
        "android.intent.action.MY_PACKAGE_REPLACED",
        "android.intent.action.TIME_SET",
        "android.intent.action.TIMEZONE_CHANGED",
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    )

    fun shouldReschedule(action: String?): Boolean = action in RESCHEDULE_ACTIONS

    const val ACTION_SNOOZE = "com.physiosaathi.SNOOZE"
    const val ACTION_FIRE = "com.physiosaathi.SNOOZE_FIRE"

    const val KIND_EXERCISE = "exercise"
    const val KIND_MEDICINE = "medicine"
    const val KIND_TEST = "test"

    /** "Remind me in 15 minutes." */
    const val SNOOZE_MS = 15 * 60 * 1000L

    /** The Settings test reminder, one minute from now. */
    const val TEST_DELAY_MS = 60 * 1000L

    const val ID_EXERCISE = 1000
    const val ID_TEST = 1001
    const val ID_PLAN = 1002

    /** Medicine notifications are this plus the minute of day, one per time slot. */
    const val ID_MEDICINE_BASE = 2000

    fun medicineNotificationId(minuteOfDay: Int): Int = ID_MEDICINE_BASE + minuteOfDay

    /**
     * Distinct PendingIntent request codes for the snooze tap and the snooze alarm,
     * per notification, so one reminder's snooze never replaces another's.
     */
    fun snoozeRequestCode(notificationId: Int, action: String): Int =
        notificationId * 2 + if (action == ACTION_FIRE) 1 else 0

    /** What a snooze intent is asking for. */
    sealed interface SnoozeDecision {
        /** The tap: cancel the notification and set one alarm for later. */
        data object ScheduleSnooze : SnoozeDecision

        /** The test alarm: show the test reminder. Its slot is meaningless. */
        data object ShowTest : SnoozeDecision

        /** The alarm for a real reminder: look up what is still to do for its slot. */
        data class ShowReminder(val kind: String, val day: Long, val minuteOfDay: Int) : SnoozeDecision

        /** Nothing to do: unknown action, or a real reminder with no slot. */
        data object Ignore : SnoozeDecision
    }

    fun snoozeDecision(action: String?, kind: String, day: Long, minuteOfDay: Int): SnoozeDecision =
        when (action) {
            ACTION_SNOOZE -> SnoozeDecision.ScheduleSnooze
            ACTION_FIRE -> when {
                kind == KIND_TEST -> SnoozeDecision.ShowTest
                day < 0 || minuteOfDay < 0 -> SnoozeDecision.Ignore
                kind == KIND_EXERCISE || kind == KIND_MEDICINE ->
                    SnoozeDecision.ShowReminder(kind, day, minuteOfDay)
                else -> SnoozeDecision.Ignore
            }
            else -> SnoozeDecision.Ignore
        }

    /** A reminder alarm only means something with a real day and minute. */
    fun isValidSlot(day: Long, minuteOfDay: Int): Boolean = day >= 0 && minuteOfDay >= 0

    /** When [slot] fires, in epoch milliseconds in [zone]. */
    fun triggerAtMillis(slot: ReminderSlot, zone: ZoneId): Long =
        LocalDate.ofEpochDay(slot.day).atStartOfDay(zone)
            .plusMinutes(slot.minuteOfDay.toLong()).toInstant().toEpochMilli()

    /** How many reminders ahead are kept set, so one dropped alarm cannot end the chain. */
    const val SLOTS_AHEAD = 3

    /**
     * Which alarm places to write on a reschedule: every place, every time. A place
     * with no slot is cancelled, or an alarm set earlier would still go off.
     */
    fun alarmPlaces(slots: List<ReminderSlot>): List<ReminderSlot?> =
        List(SLOTS_AHEAD) { slots.getOrNull(it) }
}
