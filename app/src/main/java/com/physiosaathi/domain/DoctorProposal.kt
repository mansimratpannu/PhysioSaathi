package com.physiosaathi.domain

import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side

/**
 * A doctor's proposed change to a patient's exercise plan.
 *
 * The doctor never edits the plan directly. They send a proposal; the patient reads it
 * in plain language and accepts or declines; only accepting changes anything, and the
 * change is made by the patient's own phone through the same plan code the patient
 * uses themselves. Medicine changes are deliberately note-only: a medicine is not
 * something an app should start, stop or re-dose because a message arrived, however
 * trustworthy the sender. The note can say "stop the evening tablet", and the patient
 * (or their doctor, in person) acts on it.
 *
 * Wire format (the `proposal` object in the server API):
 * ```
 * {"note":"text","exercises":[{"exerciseId":"mini_squat","action":"add|remove|change",
 *   "sets":3,"reps":10,"timesPerDay":2,"side":"EITHER|LEFT|RIGHT"}]}
 * ```
 * Conversion to and from JSON lives in sync/ProposalJson.kt; this file is the rules.
 */
data class DoctorProposal(
    val note: String = "",
    val exercises: List<ProposalExercise> = emptyList(),
) {
    /** A proposal must say something: a note, an exercise change, or both. */
    val isEmpty: Boolean get() = note.isBlank() && exercises.isEmpty()

    /**
     * Why this proposal cannot be sent, or null if it can.
     * Checked on the doctor's phone before sending, and again on the patient's phone
     * before applying -- a proposal is data from a server, not instructions to trust.
     */
    fun problem(knownExerciseIds: Set<String>): ProposalProblem? {
        if (isEmpty) return ProposalProblem.EMPTY
        if (note.length > MAX_NOTE_LENGTH) return ProposalProblem.NOTE_TOO_LONG
        if (exercises.size > MAX_EXERCISES) return ProposalProblem.TOO_MANY_EXERCISES
        val seen = mutableSetOf<Pair<String, Side>>()
        for (item in exercises) {
            if (!seen.add(item.exerciseId to item.side)) return ProposalProblem.DUPLICATE_EXERCISE
            // Adding needs an exercise this app knows; removing or changing may name a
            // custom exercise already in the patient's plan, which the catalog lacks.
            if (item.action == ProposalAction.ADD && item.exerciseId !in knownExerciseIds) {
                return ProposalProblem.UNKNOWN_EXERCISE
            }
            if (item.action != ProposalAction.REMOVE) {
                if (item.sets !in SETS_RANGE || item.reps !in REPS_RANGE ||
                    item.timesPerDay !in TIMES_RANGE
                ) {
                    return ProposalProblem.NUMBERS_OUT_OF_RANGE
                }
            }
        }
        return null
    }

    companion object {
        const val MAX_NOTE_LENGTH = 1000
        const val MAX_EXERCISES = 12
        val SETS_RANGE = 1..10
        val REPS_RANGE = 1..100
        val TIMES_RANGE = 1..6
    }
}

enum class ProposalAction { ADD, REMOVE, CHANGE }

enum class ProposalProblem {
    EMPTY,
    NOTE_TOO_LONG,
    TOO_MANY_EXERCISES,
    DUPLICATE_EXERCISE,
    UNKNOWN_EXERCISE,
    NUMBERS_OUT_OF_RANGE,
}

/** One exercise change inside a proposal. Numbers are ignored for [ProposalAction.REMOVE]. */
data class ProposalExercise(
    val exerciseId: String,
    val action: ProposalAction,
    val sets: Int = 1,
    val reps: Int = 10,
    val timesPerDay: Int = 1,
    val side: Side = Side.EITHER,
)

/** A proposal as the server holds it, waiting for (or past) the patient's decision. */
data class StoredProposal(
    val id: String,
    /** Who sent it, when the server says. Null on the doctor's own list of what they sent. */
    val doctorEmail: String? = null,
    val createdAtMillis: Long = 0,
    val proposal: DoctorProposal,
    /** PENDING, ACCEPTED or DECLINED, as the server spells it; shown as-is if unknown. */
    val status: String = STATUS_PENDING,
) {
    val isPending: Boolean get() = status.equals(STATUS_PENDING, ignoreCase = true)

    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_ACCEPTED = "ACCEPTED"
        const val STATUS_DECLINED = "DECLINED"
    }
}

/** What applying a proposal would do, worked out before anything is written. */
data class ProposalApplyResult(
    /** Plan rows to add (id 0, starting today), through PlanRepository.addExercise. */
    val additions: List<PlanExerciseEntity>,
    /** Existing rows to change to these values, through PlanRepository.editExercise. */
    val changes: List<Pair<PlanExerciseEntity, ProposalExercise>>,
    /** Existing rows to end, through PlanRepository.removeExercise. */
    val removals: List<PlanExerciseEntity>,
    /** Items that could not be applied (unknown exercise, nothing to change/remove, bad numbers). */
    val skipped: List<ProposalExercise>,
) {
    val appliedCount: Int get() = additions.size + changes.size + removals.size
}

/**
 * Works out how a proposal meets the plan as it stands today. Pure, so it is tested
 * without a database; the caller then makes the changes through PlanRepository, which
 * keeps plan history the same way a patient's own edit does.
 *
 * The meeting rules, chosen so a stale proposal cannot do something surprising:
 *  - ADD of an exercise already in the plan (same exercise and side) becomes a change
 *    of its numbers, rather than a second identical row.
 *  - CHANGE or REMOVE of something no longer in the plan is skipped, not resurrected:
 *    the patient may have removed it since the doctor looked.
 *  - ADD of an exercise this build does not know is skipped (a newer doctor's app may
 *    know exercises this one does not), and the rest still applies.
 *  - Numbers outside the safe ranges are skipped, never clamped into something the
 *    doctor did not ask for.
 */
object ProposalApply {

    fun plan(
        currentPlan: List<PlanExerciseEntity>,
        proposal: DoctorProposal,
        todayEpochDay: Long,
        knownExerciseIds: Set<String>,
    ): ProposalApplyResult {
        // Only rows in force today can be changed or removed; ended rows are history.
        val active = currentPlan.filter { it.activeOn(todayEpochDay) }.toMutableList()
        val additions = mutableListOf<PlanExerciseEntity>()
        val changes = mutableListOf<Pair<PlanExerciseEntity, ProposalExercise>>()
        val removals = mutableListOf<PlanExerciseEntity>()
        val skipped = mutableListOf<ProposalExercise>()

        for (item in proposal.exercises) {
            val numbersOk = item.sets in DoctorProposal.SETS_RANGE &&
                item.reps in DoctorProposal.REPS_RANGE &&
                item.timesPerDay in DoctorProposal.TIMES_RANGE
            val existing = active.firstOrNull {
                it.exerciseId == item.exerciseId && it.side == item.side
            } ?: active.singleOrNull { it.exerciseId == item.exerciseId }
                ?.takeIf { item.action != ProposalAction.ADD }

            when (item.action) {
                ProposalAction.ADD -> when {
                    item.exerciseId !in knownExerciseIds || !numbersOk -> skipped += item
                    existing != null -> {
                        changes += existing to item
                        active.remove(existing)
                    }
                    else -> additions += PlanExerciseEntity(
                        exerciseId = item.exerciseId,
                        side = item.side,
                        sets = item.sets,
                        repsPerSet = item.reps,
                        timesPerDay = item.timesPerDay,
                        startDay = todayEpochDay,
                    )
                }
                ProposalAction.CHANGE -> when {
                    existing == null || !numbersOk -> skipped += item
                    else -> {
                        changes += existing to item
                        active.remove(existing)
                    }
                }
                ProposalAction.REMOVE -> when {
                    existing == null -> skipped += item
                    else -> {
                        removals += existing
                        active.remove(existing)
                    }
                }
            }
        }
        return ProposalApplyResult(additions, changes, removals, skipped)
    }
}
