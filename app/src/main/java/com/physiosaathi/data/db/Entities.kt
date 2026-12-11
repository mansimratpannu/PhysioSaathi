package com.physiosaathi.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.physiosaathi.domain.Gait
import com.physiosaathi.domain.WalkStats
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.engine.Side

/*
 * Database tables. Days are stored as "epoch days" (number of days since 1 Jan 1970,
 * see LocalDate.toEpochDay()) and times of day as minutes after midnight (e.g. 8:30 = 510).
 *
 * PLAN HISTORY: plan rows have a startDay and an optional endDay. When the patient edits
 * or removes an item, the old row is ended and (for an edit) a new row starts today.
 * That way old days keep the plan they really had, and reports stay correct.
 */

/** One prescribed exercise. */
@Entity(tableName = "plan_exercises")
data class PlanExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: String,      // matches ExerciseDefinition.id
    val side: Side,
    val sets: Int,
    val repsPerSet: Int,
    val timesPerDay: Int,
    val startDay: Long,
    val endDay: Long? = null,
) {
    fun activeOn(day: Long) = startDay <= day && (endDay == null || endDay >= day)
    val totalReps get() = sets * repsPerSet
}

/** One prescribed medicine. [timesOfDay] = minutes after midnight, e.g. [480, 1200] = 8:00 and 20:00. */
@Entity(tableName = "medicines")
data class MedicineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val dose: String,
    val timesOfDay: List<Int>,
    val startDay: Long,
    val endDay: Long? = null,
) {
    fun activeOn(day: Long) = startDay <= day && (endDay == null || endDay >= day)
}

/** One exercise session (finished, stopped, or stopped for pain). Only numbers, never images. */
@Entity(tableName = "sessions", indices = [Index("day")])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val planExerciseId: Long?,   // null = practice session, not from the plan
    val exerciseId: String,
    val side: Side,
    val day: Long,
    val startedAtMillis: Long,
    val durationMs: Long,
    val targetReps: Int,
    val reps: Int,
    val repsWithWarning: Int,
    /** warning id → number of reps with that warning, e.g. {"lean_forward": 2}. */
    val warningCounts: Map<String, Int>,
    val stoppedForPain: Boolean,
    /**
     * How far the main joint moved at its best this session, in degrees: the range of motion.
     * Null for sessions recorded before the app started measuring it.
     */
    val bestAngle: Float? = null,
    /** Pain reported afterwards: 0 none, 1 some, 2 bad. Null if the patient did not answer. */
    val painLevel: Int? = null,
) {
    /** A session counts as "done" when all reps were completed without a pain stop. */
    val completed get() = !stoppedForPain && reps >= targetReps
}

/**
 * One walk or run the patient tracked, with the figures AS THEY WERE WORKED OUT AT THE TIME.
 *
 * The distance and the calories are stored, not recomputed on reading, on purpose: a patient
 * who corrects their weight in Settings next month must not have last month's walks quietly
 * rewritten underneath them. [strideCm] is kept for the same reason — it says how the distance
 * was arrived at.
 */
@Entity(tableName = "walks", indices = [Index("day")])
data class WalkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    override val day: Long,
    val startedAtMillis: Long,
    override val durationMs: Long,
    override val steps: Int,
    override val metres: Int,
    /** Null when we did not know the patient's weight, so no estimate was possible. */
    override val kilocalories: Int?,
    val gait: Gait,
    val strideCm: Float,
    val strideSource: StrideSource,
) : WalkStats

/** One medicine dose marked as taken. (No row = not taken.) */
@Entity(
    tableName = "dose_logs",
    indices = [Index(value = ["medicineId", "day", "timeOfDay"], unique = true), Index("day")],
)
data class DoseLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val day: Long,
    val timeOfDay: Int,
    val takenAtMillis: Long,
)
