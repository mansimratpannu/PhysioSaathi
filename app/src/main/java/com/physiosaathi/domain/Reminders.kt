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
    fun next(now: LocalDateTime, times: Collection<Int>): ReminderSlot? {
        if (times.isEmpty()) return null
        val nowMinute = now.hour * 60 + now.minute
        val today = now.toLocalDate().toEpochDay()
        val laterToday = times.filter { it > nowMinute }.minOrNull()
        return if (laterToday != null) ReminderSlot(today, laterToday) else ReminderSlot(today + 1, times.min())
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
