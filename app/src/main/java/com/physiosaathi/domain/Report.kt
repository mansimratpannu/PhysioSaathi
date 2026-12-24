package com.physiosaathi.domain

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.RepDirection
import com.physiosaathi.engine.Side

/** One exercise line in the report. */
data class ExerciseReportRow(
    val exerciseId: String,
    val side: Side,
    val sessionsDone: Int,
    val sessionsPlanned: Int,
    val totalReps: Int,
    val repsWithWarning: Int,
    /** Warning id (e.g. "lean_forward") that happened in the most reps, or null. */
    val mostCommonWarning: String?,
    /**
     * The best range of motion reached in the period, in degrees: the smallest angle for a
     * bending exercise, the largest for a raising one. Null if no session recorded one.
     */
    val bestAngle: Float?,
)

/** One medicine line in the report. */
data class MedicineReportRow(val name: String, val dose: String, val taken: Int, val scheduled: Int)

/** One "Stop – Pain" press. */
data class PainStop(val startedAtMillis: Long, val exerciseId: String, val side: Side)

/**
 * Every step the phone counted over the period, whether or not a walk was being recorded.
 * Only a count: there is no target it is compared with.
 */
data class StepReport(
    val total: Int,
    /** Days with any steps. A day the phone lay on the table says nothing about the patient. */
    val daysCounted: Int,
    val mostInADay: Int,
    val mostOnDay: Long,
) {
    val perDay: Int get() = total / daysCounted

    companion object {
        /** [stepsByDay] summed up, or null when nothing was counted. */
        fun of(stepsByDay: Map<Long, Int>): StepReport? {
            val counted = stepsByDay.filterValues { it > 0 }
            val most = counted.entries.sortedBy { it.key }.maxByOrNull { it.value } ?: return null
            return StepReport(counted.values.sum(), counted.size, most.value, most.key)
        }
    }
}

/** Everything printed on the one-page report. */
data class ReportData(
    val patientName: String,
    val doctorName: String,
    val fromDay: Long,
    val toDay: Long,
    val exercises: List<ExerciseReportRow>,
    val medicines: List<MedicineReportRow>,
    val currentStreak: Int,
    val daysMissed: Int,
    val painStops: List<PainStop>,
    /** How many sessions ended with each reported pain level: 0 none, 1 some, 2 bad. */
    val painCounts: Map<Int, Int>,
    /** Average 0-10 pain score after sessions in the period, or null if none recorded. */
    val painScoreAverage: Float? = null,
    /** Highest 0-10 pain score in the period, or null if none recorded. */
    val painScoreHighest: Int? = null,
    /**
     * How far each joint moved over the period, day by day: the lines drawn at the foot of the
     * report. A doctor reading "best angle 128 degrees" cannot tell whether that is progress
     * or a decline; the line can.
     */
    val romTrends: List<RomTrend> = emptyList(),
    /**
     * Walking and running over the same period. Worth a doctor's eye next to the exercises: a
     * patient doing their knee exercises but never leaving the chair is a different case from
     * one walking two kilometres a day.
     */
    val walking: WalkTotals = WalkTotals.NONE,
    /** Null when the phone counted no steps at all in the period. */
    val steps: StepReport? = null,
)

/**
 * Works out the report numbers (pure Kotlin, unit-tested).
 * Days after [today] are ignored: nothing can be planned or done in the future.
 */
object ReportBuilder {

    fun build(
        patientName: String,
        doctorName: String,
        fromDay: Long,
        toDay: Long,
        today: Long,
        exercises: List<PlanExerciseEntity>,
        sessions: List<SessionEntity>,
        medicines: List<MedicineEntity>,
        doses: List<DoseLogEntity>,
        currentStreak: Int,
        walks: List<WalkStats> = emptyList(),
        stepsByDay: Map<Long, Int> = emptyMap(),
    ): ReportData {
        val lastDay = minOf(toDay, today)
        val days = if (lastDay >= fromDay) fromDay..lastDay else LongRange.EMPTY
        val inRange = sessions.filter { it.day in days }

        // ----- Exercises, grouped by exercise + side -----
        val plannedByKey = mutableMapOf<Pair<String, Side>, Int>()
        val order = mutableListOf<Pair<String, Side>>()
        for (plan in exercises.sortedBy { it.id }) {
            val key = plan.exerciseId to plan.side
            val planned = days.count { plan.activeOn(it) } * plan.timesPerDay
            if (planned > 0 || inRange.any { it.exerciseId == plan.exerciseId && it.side == plan.side }) {
                plannedByKey[key] = (plannedByKey[key] ?: 0) + planned
                if (key !in order) order += key
            }
        }
        // Practice sessions for exercises not in the plan are shown too (with 0 planned).
        inRange.map { it.exerciseId to it.side }.distinct().forEach { if (it !in order) order += it }

        val exerciseRows = order.map { key ->
            val s = inRange.filter { (it.exerciseId to it.side) == key }
            val warnings = mutableMapOf<String, Int>()
            s.forEach { session -> session.warningCounts.forEach { (id, n) -> warnings[id] = (warnings[id] ?: 0) + n } }
            ExerciseReportRow(
                exerciseId = key.first,
                side = key.second,
                sessionsDone = s.count { it.completed },
                sessionsPlanned = plannedByKey[key] ?: 0,
                totalReps = s.sumOf { it.reps },
                repsWithWarning = s.sumOf { it.repsWithWarning },
                mostCommonWarning = warnings.maxByOrNull { it.value }?.key,
                bestAngle = bestAngleOf(key.first, s),
            )
        }

        // ----- Medicines, grouped by name (an edited medicine keeps its name) -----
        val medicineRows = linkedMapOf<String, MedicineReportRow>()
        for (day in days) {
            for (slot in Progress.doseSlots(day, medicines, doses)) {
                val key = slot.medicine.name.trim().lowercase()
                val old = medicineRows[key] ?: MedicineReportRow(slot.medicine.name, slot.medicine.dose, 0, 0)
                medicineRows[key] = old.copy(
                    dose = slot.medicine.dose,   // show the latest dose
                    taken = old.taken + if (slot.taken) 1 else 0,
                    scheduled = old.scheduled + 1,
                )
            }
        }

        // ----- Missed days and pain stops -----
        val statuses = days.map { day -> Progress.dayStatus(day, exercises, inRange.filter { it.day == day }, medicines, doses.filter { it.day == day }) }
        val painStops = inRange.filter { it.stoppedForPain }
            .sortedBy { it.startedAtMillis }
            .map { PainStop(it.startedAtMillis, it.exerciseId, it.side) }

        return ReportData(
            patientName = patientName,
            doctorName = doctorName,
            fromDay = fromDay,
            toDay = toDay,
            exercises = exerciseRows,
            medicines = medicineRows.values.toList(),
            currentStreak = currentStreak,
            daysMissed = Progress.missedDays(statuses, today),
            painStops = painStops,
            painCounts = inRange.mapNotNull { it.painLevel }.groupingBy { it }.eachCount(),
            painScoreAverage = inRange.mapNotNull { it.painScore }
                .takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            painScoreHighest = inRange.mapNotNull { it.painScore }.maxOrNull(),
            // Only the sessions inside the report's own period, so the lines match the numbers
            // above them.
            romTrends = Trends.rom(inRange),
            // Same window as everything else above, so the figures agree with each other.
            walking = Walks.total(walks.filter { it.day in days }),
            steps = StepReport.of(stepsByDay.filterKeys { it in days }),
        )
    }

    /**
     * The best range of motion across [sessions]: the SMALLEST angle for a bending exercise,
     * the LARGEST for a raising one. Null when no session recorded an angle, which is the case
     * for anything done before the app started measuring it.
     */
    private fun bestAngleOf(exerciseId: String, sessions: List<SessionEntity>): Float? {
        val angles = sessions.mapNotNull { it.bestAngle }
        if (angles.isEmpty()) return null
        return if (Exercises.byId(exerciseId)?.direction == RepDirection.INCREASE) angles.max() else angles.min()
    }

    /**
     * Default report start: the last doctor visit if we know it, otherwise the day the
     * plan started (at most 90 days back), otherwise the last 7 days.
     */
    fun defaultFromDay(today: Long, lastVisit: Long?, planStartDays: List<Long>): Long = when {
        lastVisit != null && lastVisit <= today -> lastVisit
        planStartDays.isNotEmpty() -> maxOf(planStartDays.min(), today - 89)
        else -> today - 6
    }
}
