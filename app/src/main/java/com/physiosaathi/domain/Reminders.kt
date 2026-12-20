package com.physiosaathi.domain

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import java.time.LocalDateTime

/** A reminder moment: a day (epoch day) and a time (minutes after midnight). */
data class ReminderSlot(val day: Long, val minuteOfDay: Int)

/** What to tell the patient when a reminder goes off. Null parts = nothing to say. */
data class ReminderContent(
    /** Exercise sessions still to do today, or null if none are left (no exercise notification). */
    val exerciseSessionsLeft: Int?,
    /** Medicines due at this time that are not marked as taken yet. */
    val medicinesDue: List<MedicineEntity>,
)

/** Pure reminder rules (unit-tested). */
object ReminderPlanner {

    /**
     * The next reminder strictly after [now], given the reminder [times] (minutes after midnight)
     * that repeat every day. Null if there are no times.
     */
    fun next(now: LocalDateTime, times: Collection<Int>): ReminderSlot? = nextSlots(now, times, count = 1).firstOrNull()

    /**
     * The next [count] reminders strictly after [now], earliest first, given the reminder [times]
     * (minutes after midnight) that repeat every day. Empty if there are no times.
     *
     * Several at once, not just the next one: if Android drops an alarm, the one after it still
     * arrives and sets the following ones again (see ReminderScheduler).
     */
    fun nextSlots(now: LocalDateTime, times: Collection<Int>, count: Int): List<ReminderSlot> {
        if (times.isEmpty() || count < 1) return emptyList()
        val sorted = times.distinct().sorted()
        val nowMinute = now.hour * 60 + now.minute
        val today = now.toLocalDate().toEpochDay()
        return generateSequence(today) { it + 1 }
            .flatMap { day -> sorted.asSequence().map { minute -> ReminderSlot(day, minute) } }
            .filter { it.day > today || it.minuteOfDay > nowMinute }
            .take(count)
            .toList()
    }

    /** All reminder times that should be scheduled for the current plan and settings. */
    fun reminderTimes(
        exerciseRemindersOn: Boolean,
        exerciseTimes: List<Int>,
        medicineRemindersOn: Boolean,
        exercises: List<PlanExerciseEntity>,
        medicines: List<MedicineEntity>,
        today: Long,
    ): Set<Int> = buildSet {
        val hasExercises = exercises.any { it.endDay == null || it.endDay >= today }
        if (exerciseRemindersOn && hasExercises) addAll(exerciseTimes)
        if (medicineRemindersOn) medicines.filter { it.endDay == null || it.endDay >= today }.forEach { addAll(it.timesOfDay) }
    }

    /** Decides what a reminder at [slot] should say, based on what is already done. */
    fun content(
        slot: ReminderSlot,
        exerciseRemindersOn: Boolean,
        exerciseTimes: List<Int>,
        medicineRemindersOn: Boolean,
        exercises: List<PlanExerciseEntity>,
        sessions: List<SessionEntity>,
        medicines: List<MedicineEntity>,
        doses: List<DoseLogEntity>,
    ): ReminderContent {
        val left = if (exerciseRemindersOn && slot.minuteOfDay in exerciseTimes) {
            Progress.exerciseProgress(slot.day, exercises, sessions)
                .sumOf { (it.item.timesPerDay - it.done).coerceAtLeast(0) }
                .takeIf { it > 0 }
        } else null
        val due = if (medicineRemindersOn) {
            Progress.doseSlots(slot.day, medicines, doses)
                .filter { it.timeOfDay == slot.minuteOfDay && !it.taken }
                .map { it.medicine }
        } else emptyList()
        return ReminderContent(left, due)
    }
}

/**
 * Doses whose time passed a while ago and are still not marked taken.
 *
 * A grace hour first: a dose due at 8 is not "missed" at 8:05, and calling it missed
 * that quickly trains people to ignore the prompt. This only ever asks whether the
 * dose was taken -- it never says to take it late, because that depends on the
 * medicine and only the prescription or a pharmacist can say.
 */
object MissedDoses {
    const val GRACE_MINUTES = 60

    fun missed(slots: List<DoseSlot>, nowMinuteOfDay: Int): List<DoseSlot> =
        slots.filter { !it.taken && it.timeOfDay + GRACE_MINUTES <= nowMinuteOfDay }
            .sortedBy { it.timeOfDay }
}

/** How long a counted strip of tablets lasts, and when to warn about refilling. */
object MedicineStock {
    /** Warn when about a week is left: enough time to get more, not so early it is ignored. */
    const val LOW_DAYS = 7

    fun daysLeft(tabletsLeft: Int, dosesPerDay: Int): Int =
        if (dosesPerDay <= 0) Int.MAX_VALUE else tabletsLeft / dosesPerDay

    fun isLow(tabletsLeft: Int?, dosesPerDay: Int): Boolean =
        tabletsLeft != null && daysLeft(tabletsLeft, dosesPerDay) <= LOW_DAYS
}
