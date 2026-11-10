package com.physiosaathi.domain

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity

/*
 * Progress rules (pure Kotlin, unit-tested):
 *  - A day is COMPLETE when every planned exercise session AND every medicine dose
 *    scheduled for that day is done.
 *  - An exercise session is "done" when all its reps were completed without a pain stop.
 *  - The streak counts complete days in a row, ending today (or yesterday, if today is
 *    not finished yet, so the streak does not "break" in the morning).
 */

enum class DayKind { COMPLETE, PARTIAL, MISSED, NOTHING_PLANNED }

/** How much of the plan was done on one day. */
data class DayStatus(val day: Long, val planned: Int, val done: Int) {
    val kind: DayKind
        get() = when {
            planned == 0 -> DayKind.NOTHING_PLANNED
            done >= planned -> DayKind.COMPLETE
            done > 0 -> DayKind.PARTIAL
            else -> DayKind.MISSED
        }
}

/** A planned exercise and how many of its sessions were completed on a day. */
data class ExerciseProgress(val item: PlanExerciseEntity, val done: Int) {
    val finished get() = done >= item.timesPerDay
}

/** One scheduled medicine dose and whether it was taken. */
data class DoseSlot(val medicine: MedicineEntity, val timeOfDay: Int, val taken: Boolean)

object Progress {

    /**
     * Planned exercises for [day] with the number of completed sessions (by exercise + side).
     *
     * A session only records the exercise and the side, so it cannot say which plan row it
     * belongs to. If the plan holds two rows for the same exercise and side, the completed
     * sessions are SHARED OUT instead of counted once per row: each row takes up to its own
     * timesPerDay and the last row of that kind keeps whatever is left over. Without this,
     * one finished session would mark every matching row as done.
     */
    fun exerciseProgress(day: Long, exercises: List<PlanExerciseEntity>, sessions: List<SessionEntity>): List<ExerciseProgress> {
        val active = exercises.filter { it.activeOn(day) }
        val left = sessions
            .filter { it.day == day && it.completed }
            .groupingBy { it.exerciseId to it.side }
            .eachCount()
            .toMutableMap()
        val rowsLeft = active.groupingBy { it.exerciseId to it.side }.eachCount().toMutableMap()
        return active.map { item ->
            val key = item.exerciseId to item.side
            val available = left[key] ?: 0
            rowsLeft[key] = rowsLeft.getValue(key) - 1
            val isLastRowOfItsKind = rowsLeft.getValue(key) == 0
            val done = if (isLastRowOfItsKind) available else minOf(available, item.timesPerDay)
            left[key] = available - done
            ExerciseProgress(item, done)
        }
    }

    /** All medicine doses scheduled for [day], sorted by time, with taken / not taken. */
    fun doseSlots(day: Long, medicines: List<MedicineEntity>, doses: List<DoseLogEntity>): List<DoseSlot> {
        val taken = doses.filter { it.day == day }.map { it.medicineId to it.timeOfDay }.toSet()
        return medicines.filter { it.activeOn(day) }
            .flatMap { med -> med.timesOfDay.map { t -> DoseSlot(med, t, (med.id to t) in taken) } }
            .sortedBy { it.timeOfDay }
    }

    fun dayStatus(
        day: Long,
        exercises: List<PlanExerciseEntity>,
        sessions: List<SessionEntity>,
        medicines: List<MedicineEntity>,
        doses: List<DoseLogEntity>,
    ): DayStatus {
        val ex = exerciseProgress(day, exercises, sessions)
        val slots = doseSlots(day, medicines, doses)
        val planned = ex.sumOf { it.item.timesPerDay } + slots.size
        // Extra sessions beyond the plan do not make up for a missed medicine: cap each item.
        val done = ex.sumOf { minOf(it.done, it.item.timesPerDay) } + slots.count { it.taken }
        return DayStatus(day, planned, done)
    }

    /** Status for every day from [fromDay] to [toDay] (inclusive). */
    fun dayStatuses(
        fromDay: Long,
        toDay: Long,
        exercises: List<PlanExerciseEntity>,
        sessions: List<SessionEntity>,
        medicines: List<MedicineEntity>,
        doses: List<DoseLogEntity>,
    ): Map<Long, DayStatus> {
        val sessionsByDay = sessions.groupBy { it.day }
        val dosesByDay = doses.groupBy { it.day }
        return (fromDay..toDay).associateWith { day ->
            dayStatus(day, exercises, sessionsByDay[day].orEmpty(), medicines, dosesByDay[day].orEmpty())
        }
    }

    /** Number of COMPLETE days in a row ending today (or yesterday if today is not complete yet). */
    fun streak(today: Long, statusOf: (Long) -> DayStatus?): Int {
        var day = if (statusOf(today)?.kind == DayKind.COMPLETE) today else today - 1
        var count = 0
        while (statusOf(day)?.kind == DayKind.COMPLETE) {
            count++
            day--
        }
        return count
    }

    /** Days in the range that had a plan but were not completed. Today is only counted once it is over. */
    fun missedDays(statuses: Collection<DayStatus>, today: Long): Int =
        statuses.count { s -> s.day < today && s.planned > 0 && s.kind != DayKind.COMPLETE }
}
