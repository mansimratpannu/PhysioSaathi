package com.physiosaathi.domain

import androidx.annotation.StringRes
import com.physiosaathi.R
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Effort
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side

// ┌──────────────────────────────────────────────────────────────────────────────┐
// │  EVERY RULE BELOW MUST BE REVIEWED BY A PHYSIOTHERAPIST BEFORE REAL USE.     │
// │  They were written by students from general teaching, not from a protocol.   │
// │                                                                              │
// │  The design is deliberate: the advisor may REORDER the list and may say       │
// │  "not yet", but it never invents an exercise, never changes a prescription,   │
// │  and never hides the reason for what it says. Every sentence it shows is in   │
// │  this file, so a physiotherapist can read the whole of its thinking in one    │
// │  sitting and tell us which line is wrong.                                    │
// └──────────────────────────────────────────────────────────────────────────────┘

/**
 * One sentence shown to the patient, kept as a string resource plus its arguments so the
 * advice speaks Punjabi and Hindi like the rest of the app.
 */
data class Reason(@StringRes val messageRes: Int, val args: List<Any> = emptyList())

/** An argument that is itself a translated word (a body part, a weight band). */
data class ResArg(@StringRes val res: Int)

/** How strongly the advisor puts an exercise forward. */
enum class Verdict {
    /** Matches what is being treated and nothing stands in the way. */
    RECOMMENDED,

    /** Safe as far as we can tell, but not what this patient came for. */
    OPTIONAL,

    /** Leave this one until something changes. [Suggestion.blockers] says what. */
    NOT_NOW,
}

/** A starting amount to put in the plan. The doctor's own numbers always replace it. */
data class Dose(val sets: Int, val repsPerSet: Int, val timesPerDay: Int)

/** The advisor's verdict on one exercise, with every sentence behind it. */
data class Suggestion(
    val exercise: ExerciseDefinition,
    val verdict: Verdict,
    val side: Side,
    val dose: Dose,
    val reasons: List<Reason>,
    val cautions: List<Reason>,
    val blockers: List<Reason>,
    val score: Int,
)

/** Everything the advisor screen shows. */
data class Advice(
    val suggestions: List<Suggestion>,
    val notes: List<Reason>,
) {
    val recommended: List<Suggestion> get() = suggestions.filter { it.verdict == Verdict.RECOMMENDED }
    val optional: List<Suggestion> get() = suggestions.filter { it.verdict == Verdict.OPTIONAL }
    val notNow: List<Suggestion> get() = suggestions.filter { it.verdict == Verdict.NOT_NOW }

    /** True when every single exercise was ruled out: the patient needs a person, not an app. */
    val nothingFits: Boolean get() = suggestions.all { it.verdict == Verdict.NOT_NOW }
}

object Recommender {

    /** The plan editor's own limits. A suggested dose the editor cannot hold would be a bug. */
    const val MIN_SETS = 1
    const val MAX_SETS = 10
    const val MIN_REPS = 1
    const val MAX_REPS = 50
    const val MIN_TIMES = 1
    const val MAX_TIMES = 6

    /**
     * Sorts [exercises] for this patient and says why.
     *
     * Pure function: same answers in, same advice out, which is what makes it testable
     * and what lets a physiotherapist check it without running the app.
     */
    fun advise(profile: PatientProfile, exercises: List<ExerciseDefinition> = Exercises.ALL): Advice {
        val suggestions = exercises
            .map { judge(it, profile) }
            .sortedWith(compareBy({ it.verdict.ordinal }, { -it.score }))
        return Advice(suggestions, notes(profile, suggestions))
    }

    private fun judge(exercise: ExerciseDefinition, profile: PatientProfile): Suggestion {
        val blockers = blockers(exercise, profile)
        val cautions = if (blockers.isEmpty()) cautions(exercise, profile) else emptyList()
        val reasons = if (blockers.isEmpty()) reasons(exercise, profile) else emptyList()
        val verdict = when {
            blockers.isNotEmpty() -> Verdict.NOT_NOW
            profile.affectedAreas.isEmpty() ->
                // Nothing injured to match against, so the goal decides what goes first. For
                // somebody recovering (or who told us nothing) that is still the gentle work;
                // for somebody here to get stronger, suggesting only gentle movement would be
                // useless advice politely given.
                if (suitsGoal(exercise, profile.goal)) Verdict.RECOMMENDED else Verdict.OPTIONAL
            profile.affects(exercise.bodyPart) -> Verdict.RECOMMENDED
            else -> Verdict.OPTIONAL
        }
        return Suggestion(
            exercise = exercise,
            verdict = verdict,
            side = suggestedSide(exercise, profile),
            dose = dose(exercise, profile),
            reasons = reasons,
            cautions = cautions,
            blockers = blockers,
            score = score(exercise, profile, cautions.size),
        )
    }

    // ----- Why an exercise waits ------------------------------------------------------------

    /**
     * The only hard rules. Each one answers "what would hurt this patient today", and each is
     * a thing the patient told us about themselves — never a thing we inferred.
     */
    private fun blockers(exercise: ExerciseDefinition, profile: PatientProfile): List<Reason> {
        val out = mutableListOf<Reason>()
        if (exercise.posture.needsStanding && profile.mobility == Mobility.SITTING_ONLY) {
            out += Reason(R.string.rec_block_standing)
        }
        if (exercise.needsSteadyFooting && (profile.unsteady || profile.mobility == Mobility.SITTING_ONLY)) {
            out += Reason(R.string.rec_block_balance)
        }
        if (exercise.carriesBodyWeight && profile.painAtRest == PainAtRest.BAD) {
            out += Reason(R.string.rec_block_weight_pain)
        }
        if (exercise.carriesBodyWeight && profile.stage == RecoveryStage.FRESH) {
            out += Reason(R.string.rec_block_weight_fresh)
        }
        return out
    }

    /** Things to do differently, rather than reasons to wait. */
    private fun cautions(exercise: ExerciseDefinition, profile: PatientProfile): List<Reason> {
        val out = mutableListOf<Reason>()
        if (exercise.carriesBodyWeight && profile.carriesExtraWeight) {
            out += Reason(R.string.rec_caution_weight)
        }
        if (exercise.needsSteadyFooting && (profile.mobility == Mobility.STANDS_WITH_SUPPORT || profile.olderAdult)) {
            out += Reason(R.string.rec_caution_balance)
        }
        if (exercise.effort == Effort.STRENGTHENING && profile.painAtRest == PainAtRest.SOME) {
            out += Reason(R.string.rec_caution_pain)
        }
        return out
    }

    /** Why this one is worth doing, in the patient's own terms. */
    private fun reasons(exercise: ExerciseDefinition, profile: PatientProfile): List<Reason> {
        val out = mutableListOf<Reason>()
        if (profile.affects(exercise.bodyPart)) {
            out += Reason(R.string.rec_reason_area, listOf(ResArg(partName(exercise.bodyPart))))
        }
        if (wantsGentleWork(profile) && exercise.effort == Effort.GENTLE_RANGE) {
            out += Reason(R.string.rec_reason_gentle_now)
        }
        if (!wantsGentleWork(profile) && exercise.effort == Effort.STRENGTHENING && profile.stage == RecoveryStage.SETTLED) {
            out += Reason(R.string.rec_reason_build_now)
        }
        if (profile.carriesExtraWeight && !exercise.carriesBodyWeight) {
            out += Reason(R.string.rec_reason_no_weight)
        }
        if (exercise.everydayMovement && profile.olderAdult) {
            out += Reason(R.string.rec_reason_everyday)
        }
        if (profile.mobility != Mobility.STANDS_FREELY && !exercise.posture.needsStanding) {
            out += Reason(R.string.rec_reason_can_sit)
        }
        profile.goal?.let { goal ->
            if (suitsGoal(exercise, goal) && goal != Goal.RECOVER) {
                out += Reason(goalReason(goal))
            }
        }
        if (out.isEmpty() && exercise.effort == Effort.GENTLE_RANGE && profile.affectedAreas.isEmpty()) {
            out += Reason(R.string.rec_reason_general)
        }
        return out
    }

    /**
     * Only orders the list; it never decides the verdict. The weights are rough on purpose —
     * the gap between "the joint being treated" and everything else is the one that matters.
     */
    private fun score(exercise: ExerciseDefinition, profile: PatientProfile, cautionCount: Int): Int {
        var score = 0
        if (profile.affects(exercise.bodyPart)) score += 50
        if (wantsGentleWork(profile) && exercise.effort == Effort.GENTLE_RANGE) score += 18
        if (!wantsGentleWork(profile) && exercise.effort == Effort.STRENGTHENING && profile.stage == RecoveryStage.SETTLED) score += 12
        if (profile.carriesExtraWeight && !exercise.carriesBodyWeight) score += 12
        if (exercise.everydayMovement && profile.olderAdult) score += 10
        if (profile.mobility != Mobility.STANDS_FREELY && !exercise.posture.needsStanding) score += 8
        // Deliberately smaller than the 50 the treated joint is worth: for someone recovering,
        // what the doctor is treating still outranks what they came hoping to do.
        if (suitsGoal(exercise, profile.goal)) score += GOAL_BONUS
        return score - CAUTION_PENALTY * cautionCount
    }

    /**
     * Whether an exercise is the kind of thing this goal came for.
     *
     * This decides ORDER ONLY. It can promote an exercise and it can demote one, but it can
     * never unblock anything: a goal is a want, and [blockers] are about harm. Somebody here
     * to get stronger who also told us they feel unsteady is still kept off one-legged work.
     */
    private fun suitsGoal(exercise: ExerciseDefinition, goal: Goal?): Boolean = when (goal) {
        // Bigger movements that carry the body burn more than a seated ankle circle.
        Goal.LOSE_WEIGHT -> exercise.carriesBodyWeight || exercise.effort == Effort.STRENGTHENING

        Goal.GET_STRONGER -> exercise.effort == Effort.STRENGTHENING

        // Movement that resembles ordinary life: standing up, reaching, walking about.
        Goal.STAY_HEALTHY, Goal.MANAGE_CONDITION ->
            exercise.everydayMovement || exercise.effort == Effort.GENTLE_RANGE

        // Recovering, or we were never told: the gentle ones, as the app has always done.
        Goal.RECOVER, null -> exercise.effort == Effort.GENTLE_RANGE
    }

    /** True while the tissue is still angry: pain at rest, or the first six weeks. */
    private fun wantsGentleWork(profile: PatientProfile): Boolean =
        profile.painAtRest != PainAtRest.NONE ||
            profile.stage == RecoveryStage.FRESH ||
            profile.stage == RecoveryStage.HEALING

    // ----- How much to do -------------------------------------------------------------------

    /**
     * A starting amount, not a prescription. Gentle movement goes little and often; strength
     * work goes in fewer, bigger helpings; pain and the first weeks cut everything down.
     */
    private fun dose(exercise: ExerciseDefinition, profile: PatientProfile): Dose {
        var sets = 2
        var reps = 10
        var times = 2
        if (exercise.effort == Effort.GENTLE_RANGE) times = 3
        if (exercise.effort == Effort.STRENGTHENING && profile.stage == RecoveryStage.SETTLED && profile.painAtRest == PainAtRest.NONE) {
            sets = 3
        }
        when (profile.painAtRest) {
            PainAtRest.BAD -> { sets = 1; reps = 5 }
            PainAtRest.SOME -> reps = minOf(reps, 8)
            PainAtRest.NONE -> Unit
        }
        if (profile.stage == RecoveryStage.FRESH) {
            sets = minOf(sets, 2)
            reps = minOf(reps, 8)
        }
        // A frail patient and an underfed one both run out of strength before the set does.
        if (profile.olderAdult || profile.bmiBand == BmiBand.UNDERWEIGHT) reps = minOf(reps, 8)
        return Dose(
            sets = sets.coerceIn(MIN_SETS, MAX_SETS),
            repsPerSet = reps.coerceIn(MIN_REPS, MAX_REPS),
            timesPerDay = times.coerceIn(MIN_TIMES, MAX_TIMES),
        )
    }

    /** A one-sided exercise goes on the side being treated; the plan editor can still change it. */
    private fun suggestedSide(exercise: ExerciseDefinition, profile: PatientProfile): Side = when {
        !exercise.oneSided -> Side.EITHER
        profile.affectedSide != Side.EITHER -> profile.affectedSide
        else -> Side.LEFT
    }

    // ----- What the screen says above the list ----------------------------------------------

    private fun notes(profile: PatientProfile, suggestions: List<Suggestion>): List<Reason> {
        val out = mutableListOf<Reason>()
        out += Reason(R.string.rec_note_disclaimer)
        profile.bmi?.let { bmi ->
            out += Reason(R.string.rec_note_bmi, listOf(bmi, ResArg(bandName(profile.bmiBand!!))))
        }
        if (profile.bmiBand == BmiBand.UNDERWEIGHT) out += Reason(R.string.rec_note_underweight)
        // Only worth saying to somebody who HAS an injury to tell us about. Telling a person
        // who came to lose weight that they have named no affected body part is nonsense.
        if (profile.affectedAreas.isEmpty() && profile.goal?.asksAboutInjury != false) {
            out += Reason(R.string.rec_note_no_area)
        }
        // Walking is the larger part of both of these, and it is not in this list at all.
        if (profile.goal == Goal.LOSE_WEIGHT || profile.goal == Goal.MANAGE_CONDITION) {
            out += Reason(R.string.rec_note_walking)
        }
        if (suggestions.isNotEmpty() && suggestions.all { it.verdict == Verdict.NOT_NOW }) {
            out += Reason(R.string.rec_note_nothing)
        }
        out += Reason(R.string.rec_note_review)
        return out
    }

    @StringRes
    private fun goalReason(goal: Goal): Int = when (goal) {
        Goal.LOSE_WEIGHT -> R.string.rec_reason_goal_weight
        Goal.GET_STRONGER -> R.string.rec_reason_goal_stronger
        Goal.STAY_HEALTHY -> R.string.rec_reason_goal_healthy
        Goal.MANAGE_CONDITION -> R.string.rec_reason_goal_condition
        Goal.RECOVER -> R.string.rec_reason_general
    }

    @StringRes
    fun partName(part: BodyPart): Int = when (part) {
        BodyPart.KNEE -> R.string.rec_part_knee
        BodyPart.ANKLE -> R.string.rec_part_ankle
        BodyPart.HIP -> R.string.rec_part_hip
        BodyPart.SHOULDER -> R.string.rec_part_shoulder
        BodyPart.NECK -> R.string.rec_part_neck
    }

    @StringRes
    fun bandName(band: BmiBand): Int = when (band) {
        BmiBand.UNDERWEIGHT -> R.string.rec_bmi_underweight
        BmiBand.HEALTHY -> R.string.rec_bmi_healthy
        BmiBand.OVERWEIGHT -> R.string.rec_bmi_overweight
        BmiBand.HIGH -> R.string.rec_bmi_high
    }

    private const val CAUTION_PENALTY = 14

    /** What the goal is worth when ordering. A nudge, not a verdict. */
    private const val GOAL_BONUS = 16
}
