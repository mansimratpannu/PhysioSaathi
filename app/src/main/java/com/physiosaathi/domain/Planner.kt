package com.physiosaathi.domain

import com.physiosaathi.R
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Side

// ┌──────────────────────────────────────────────────────────────────────────────┐
// │  A STARTING POINT, NOT A PRESCRIPTION.                                       │
// │  Everything here is built from Recommender.kt, which must itself be reviewed │
// │  by a physiotherapist. The plan a doctor writes always wins, and the person  │
// │  can change every number or throw the whole plan away.                       │
// └──────────────────────────────────────────────────────────────────────────────┘

/** One exercise in a suggested starting plan, with the reasons it was chosen. */
data class PlannedExercise(
    val exercise: ExerciseDefinition,
    val side: Side,
    val dose: Dose,
    val reasons: List<Reason>,
    val cautions: List<Reason>,
) {
    /** Repetitions in a whole day, which is the figure that decides if a plan is too much. */
    val repsPerDay: Int get() = dose.sets * dose.repsPerSet * dose.timesPerDay
}

/** A whole suggested plan: what to do, how much, and what to know about it. */
data class StarterPlan(
    val items: List<PlannedExercise>,
    val notes: List<Reason>,
) {
    val isEmpty: Boolean get() = items.isEmpty()
    val repsPerDay: Int get() = items.sumOf { it.repsPerDay }
}

/**
 * Turns the advisor's opinion into a plan somebody can actually start on tomorrow morning.
 *
 * The advisor sorts every exercise and explains itself; that is a list to read, not a plan to
 * follow. This picks a handful from the top of it and says how much of each — the two
 * questions a person actually has on their first day.
 *
 * Two rules shape it:
 *
 *  - **Never more than the person can handle.** The count comes down for pain, for a fresh
 *    injury, for age, and for anyone who cannot stand. A plan of eight exercises is a plan
 *    nobody does twice.
 *  - **Never anything the advisor said to wait on.** NOT_NOW exercises are not candidates at
 *    any size, so no amount of enthusiasm in the goal can put one in a plan.
 */
object Planner {

    /** The most exercises a starting plan may hold, however keen the person is. */
    const val MAX_ITEMS = 5

    /** The fewest, as long as that many are safe for them at all. */
    const val MIN_ITEMS = 2

    /** Beyond this many repetitions a day a first plan is being optimistic. */
    const val BUSY_PLAN_REPS = 240

    fun build(profile: PatientProfile, advice: Advice = Recommender.advise(profile)): StarterPlan {
        val wanted = size(profile)
        val candidates = advice.suggestions.filter { it.verdict != Verdict.NOT_NOW }

        val chosen = mutableListOf<Suggestion>()
        val perPart = mutableMapOf<BodyPart, Int>()
        for (suggestion in candidates) {
            if (chosen.size >= wanted) break
            val part = suggestion.exercise.bodyPart
            val used = perPart[part] ?: 0
            if (used >= roomFor(part, profile)) continue
            chosen += suggestion
            perPart[part] = used + 1
        }

        // Spreading across body parts can leave the plan short while safe exercises remain;
        // fill it back up rather than hand somebody a plan of one.
        if (chosen.size < minOf(wanted, candidates.size)) {
            for (suggestion in candidates) {
                if (chosen.size >= wanted) break
                if (suggestion !in chosen) chosen += suggestion
            }
        }

        val items = chosen.map {
            PlannedExercise(
                exercise = it.exercise,
                side = it.side,
                dose = it.dose,
                reasons = it.reasons,
                cautions = it.cautions,
            )
        }
        return StarterPlan(items, notes(profile, items, advice))
    }

    /**
     * How many exercises to put in front of this person.
     *
     * These numbers are a judgement about what somebody will keep doing, not a clinical
     * dosage. They were chosen to be cautious: it is easy to add an exercise in the plan
     * editor and hard to recover from a first week that felt impossible.
     */
    fun size(profile: PatientProfile): Int {
        var n = 4
        if (profile.goal == Goal.GET_STRONGER) n = 5
        if (profile.goal == Goal.RECOVER) n = 4

        when (profile.painAtRest) {
            PainAtRest.BAD -> n = minOf(n, 2)
            PainAtRest.SOME -> n = minOf(n, 3)
            PainAtRest.NONE -> Unit
        }
        if (profile.stage == RecoveryStage.FRESH) n = minOf(n, 3)
        if (profile.mobility == Mobility.SITTING_ONLY) n = minOf(n, 3)
        if (profile.olderAdult) n = minOf(n, 3)
        return n.coerceIn(MIN_ITEMS, MAX_ITEMS)
    }

    /**
     * How many exercises for one body part a plan may hold.
     *
     * Someone being treated for a knee should get knee work, so a named part may fill most of
     * the plan. For everybody else, four exercises for the same joint is not a plan for a
     * body, so the rest are spread out.
     */
    private fun roomFor(part: BodyPart, profile: PatientProfile): Int =
        if (profile.affects(part)) 3 else 2

    private fun notes(profile: PatientProfile, items: List<PlannedExercise>, advice: Advice): List<Reason> {
        val out = mutableListOf<Reason>()
        out += Reason(R.string.plan_note_starting_point)
        if (items.isEmpty()) {
            out += Reason(R.string.plan_note_nothing)
            return out
        }
        if (profile.painAtRest != PainAtRest.NONE || profile.stage == RecoveryStage.FRESH) {
            out += Reason(R.string.plan_note_small_start)
        }
        if (items.any { it.cautions.isNotEmpty() }) out += Reason(R.string.plan_note_cautions)
        if (advice.suggestions.any { it.verdict == Verdict.NOT_NOW }) {
            out += Reason(R.string.plan_note_some_left_out)
        }
        if (StarterPlan(items, emptyList()).repsPerDay > BUSY_PLAN_REPS) {
            out += Reason(R.string.plan_note_busy)
        }
        return out
    }
}
