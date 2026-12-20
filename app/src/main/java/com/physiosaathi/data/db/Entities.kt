package com.physiosaathi.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.physiosaathi.domain.ActivityType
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
    /**
     * Tablets left in the strip/bottle, counted down as doses are marked taken.
     * Null = not counting (the default): nobody should have to count tablets to
     * use the app, but running out of a daily medicine is worth warning about.
     */
    val tabletsLeft: Int? = null,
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
    /** Pain after the session on the usual 0-10 scale. Null = not answered / older sessions. */
    val painScore: Int? = null,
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
    /**
     * What the person said they were doing. [gait] is still what the cadence suggested, which
     * is a different question: somebody can label a brisk walk a hike, and the stride we use
     * should follow their legs rather than their label.
     */
    // The default is declared here as well as in MIGRATION_3_4, so the column Room expects and
    // the column the migration creates are identical. Without it Room's own schema check fails
    // on an upgraded database while a fresh install works, which is the worst way to find out.
    @ColumnInfo(defaultValue = "WALK")
    val activity: ActivityType = ActivityType.WALK,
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

/**
 * One day's step total, kept by reading the phone's own counter now and then.
 *
 * Separate from `walks` on purpose: a walk is something a person chose to record, and this is
 * everything else -- the shop, the stairs, the walk to the bus. Mixing them would double-count
 * a recorded walk, which the phone's counter also saw.
 */
@Entity(tableName = "day_steps")
data class DayStepsEntity(
    @PrimaryKey val day: Long,
    val steps: Int,
)

/**
 * The account, of which there is exactly one.
 *
 * The password is not here. What is here is a PBKDF2 hash of it and the salt that made it
 * (see account/Passwords.kt), which is not enough to sign in with.
 *
 * Recovery is a security question rather than an email, and its answer is hashed the same way
 * as the password. It was chosen when the app had no internet permission at all; it stays the
 * choice now that it has one, because the server sends no mail and the patient who needs this
 * most is the one locked out on a bus with no signal. A reset link that needs a connection is
 * no use at the moment somebody is standing in front of a screen they cannot get past.
 */
@Entity(tableName = "account")
data class AccountEntity(
    // Always 1. One row, one account: a second would need every table below to say whose row
    // it is, which is a much larger change than a login.
    @PrimaryKey val id: Int = 1,
    val email: String,
    val displayName: String,
    val passwordHash: String,
    val passwordSalt: String,
    val passwordIterations: Int,
    val securityQuestion: String,
    val securityAnswerHash: String,
    val securityAnswerSalt: String,
    val createdAtMillis: Long,
    /**
     * Google's own id for this person ("sub" in the id token), or null for an account made
     * with an email and a password here.
     *
     * The subject rather than the email, because Google's subject never changes and an email
     * address can. Somebody who changes their Gmail address should still find their own plan
     * on this phone.
     *
     * When this is set, the password columns hold a value nobody can produce on purpose, and
     * the password and security-question screens are hidden: there is no password to change
     * and no question to answer, because Google is doing the asking.
     */
    val googleSubject: String? = null,
    /**
     * Unused. Always null.
     *
     * Added in M13 against a server that did not exist yet, so the column would already be
     * there when it did. The server arrived in M14 and did not use it: the real last-synced
     * time is a DataStore key (`SettingsRepository.lastSyncedAt`), because sign-out and
     * "delete my backup" both have to clear it, and clearing a preference is a line where
     * clearing a column inside the database somebody is signed out of is not.
     *
     * Left in place rather than dropped. Removing a column means another migration on every
     * patient's phone to delete a field that has never held anything, which is more risk than
     * an unused column costs.
     */
    val lastSyncedAtMillis: Long? = null,
)

/**
 * One weighing, on one day.
 *
 * The profile already holds a current weight, which is what the exercise rules need. This is the
 * trail behind it, which is a different question: "are you getting lighter?" cannot be answered
 * by a single number, however current it is.
 *
 * One row per day, keyed on the day, so somebody who steps on the scales three times before
 * breakfast does not create a downward trend out of nothing.
 */
@Entity(tableName = "weights")
data class WeightEntity(
    @PrimaryKey val day: Long,
    val kilograms: Float,
    val recordedAtMillis: Long,
)
