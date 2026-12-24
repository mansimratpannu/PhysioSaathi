package com.physiosaathi.domain

import androidx.annotation.StringRes
import com.physiosaathi.R
import com.physiosaathi.engine.Effort

/**
 * Breathing guidance during an exercise.
 *
 * WHY: people hold their breath when they strain, almost always without noticing. Bearing
 * down against a closed throat drives blood pressure up sharply, which matters for exactly the
 * patients this app is for -- older, often on blood-pressure medicine, exercising with nobody
 * in the room. A physiotherapist standing there would say "keep breathing"; nobody is standing
 * there, so the app says it.
 *
 * The guidance is derived from the exercise's [Effort] rather than written per exercise. That
 * is deliberate: "breathe out on the effort" is the general rule for working a muscle and
 * "breathe evenly" for moving a joint, and inventing a bespoke instruction for each exercise
 * would be inventing physiotherapy we are not qualified to invent. Where the rule stops being
 * general, that is a question for the physiotherapist reviewing the thresholds, not for us.
 */
object Breathing {

    /** The line shown with the written steps, before the exercise starts. */
    @StringRes
    fun guidance(effort: Effort): Int = when (effort) {
        Effort.STRENGTHENING, Effort.HIGH_ACTIVITY -> R.string.breathe_strengthening
        Effort.GENTLE_RANGE -> R.string.breathe_gentle
    }

    /** The short reminder said aloud and shown mid-exercise. */
    @StringRes
    fun cue(effort: Effort): Int = when (effort) {
        Effort.STRENGTHENING, Effort.HIGH_ACTIVITY -> R.string.breathe_cue_strengthening
        Effort.GENTLE_RANGE -> R.string.breathe_cue_gentle
    }

    /** The first reminder comes early, so the habit is set before the strain builds. */
    const val FIRST_CUE_REP = 2

    /** Then no more often than this many reps apart. */
    const val REPS_BETWEEN = 5

    /** And no more often than this, for someone moving slowly. */
    const val MS_BETWEEN = 25_000L

    /**
     * At most this many in one set.
     *
     * A reminder that arrives twenty times stops being a reminder and becomes noise someone
     * turns off -- and then they get none at all. Four is enough to be heard and few enough
     * to be tolerated.
     */
    const val MAX_PER_SET = 4

    /** While holding still: half-way through, and in a long hold about as often as while moving. */
    const val SECONDS_BETWEEN_IN_HOLD = 25
}

/** What the coach remembers between reps. Kept outside the coach so it is easy to test. */
data class BreathingState(
    val cuesThisSet: Int = 0,
    val lastCueRep: Int = 0,
    val lastCueAtMs: Long = 0L,
) {
    /** Called when a set ends: the allowance starts again, the clock does not. */
    fun newSet(): BreathingState = copy(cuesThisSet = 0, lastCueRep = 0)
}

/**
 * Decides when to remind someone to breathe.
 *
 * Pure: it is given the state and returns whether a cue is due, so the rules can be tested
 * without a phone, a camera or a speech engine.
 */
object BreathingCoach {

    /**
     * @param repInSet reps completed in the current set.
     * @param correctionSpeaking true while a form correction is being said. A correction is
     *   about doing the exercise safely at all, so it always wins: two voices over each other
     *   would leave the patient with neither.
     */
    fun isCueDue(
        state: BreathingState,
        repInSet: Int,
        nowMs: Long,
        enabled: Boolean,
        correctionSpeaking: Boolean,
    ): Boolean {
        if (!enabled) return false
        if (correctionSpeaking) return false
        if (state.cuesThisSet >= Breathing.MAX_PER_SET) return false
        if (repInSet < Breathing.FIRST_CUE_REP) return false
        if (state.cuesThisSet == 0) return true
        val repsSince = repInSet - state.lastCueRep
        val msSince = nowMs - state.lastCueAtMs
        // Both gates must pass. Either one alone misreads somebody: reps alone nags a fast
        // mover, time alone nags a slow one.
        return repsSince >= Breathing.REPS_BETWEEN && msSince >= Breathing.MS_BETWEEN
    }

    /** Whether to remind somebody [second] seconds into a hold of [holdSeconds]. Never as it ends. */
    fun isHoldCueDue(second: Int, holdSeconds: Int): Boolean {
        val every = (holdSeconds / 2).coerceIn(1, Breathing.SECONDS_BETWEEN_IN_HOLD)
        return second > 0 && second % every == 0 && second <= holdSeconds - every
    }

    fun afterCue(state: BreathingState, repInSet: Int, nowMs: Long): BreathingState =
        state.copy(cuesThisSet = state.cuesThisSet + 1, lastCueRep = repInSet, lastCueAtMs = nowMs)
}
