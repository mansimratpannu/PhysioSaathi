package com.physiosaathi.domain

import kotlin.math.abs

/** One weighing, as the rules below see it. */
data class Weighing(val day: Long, val kilograms: Float)

/** What the trail of weighings says, once there is enough of it to say anything. */
enum class WeightTrend {
    /** Not enough time or not enough weighings. Saying anything here would be noise. */
    TOO_SOON,

    /** Going down at a sensible rate. Leave the plan alone. */
    LOSING,

    /** Going down, but so little it could be the scales. */
    BARELY_MOVING,

    /** Not going down at all, or going up. */
    STUCK,

    /** Coming off faster than is usually safe. Worth a word, never an increase. */
    FALLING_FAST,
}

/**
 * Whether somebody trying to lose weight is actually losing it, and what to do about it.
 *
 * Only ever consulted for [Goal.LOSE_WEIGHT]. Weighing a knee-rehabilitation patient every
 * fortnight and telling them about it would be the app inventing a problem they did not come
 * here with.
 *
 * The thresholds are deliberately forgiving. Body weight swings by a kilogram or more across a
 * day on water alone, so a fortnight of "no change" is frequently a fortnight of real change
 * hidden under noise. Calling that failure and piling on repetitions would punish somebody who
 * was doing fine.
 *
 * **This never changes anybody's plan.** It produces a suggestion for the patient to accept or
 * ignore. The app does not prescribe, and a plan a doctor wrote is not ours to edit -- a rule
 * that matters most exactly when the app is confident.
 */
object WeightProgress {

    /** Below a fortnight, the scales are mostly measuring breakfast. */
    const val MIN_DAYS = 14

    /** Two weighings cannot show a trend; three can. */
    const val MIN_WEIGHINGS = 3

    /** Per week. Under this is noise, not loss. */
    const val BARELY_KG_PER_WEEK = 0.1f

    /** Per week. A healthy, sustainable rate sits at or above this. */
    const val GOOD_KG_PER_WEEK = 0.25f

    /** Per week. Above this is worth asking a doctor about, not celebrating. */
    const val TOO_FAST_KG_PER_WEEK = 1.0f

    /**
     * How many days of exercising before it is worth asking somebody to step on the scales.
     *
     * Not days since install: days they have actually done something. Asking a person who has
     * not exercised why their weight has not moved is a question that answers itself, unkindly.
     */
    const val SESSIONS_BEFORE_ASKING = 8

    /** How long to leave it before asking again. */
    const val DAYS_BETWEEN_CHECKS = 14

    /**
     * The trend, from the weighings and nothing else.
     *
     * Uses the first and last weighing rather than fitting a line: with a handful of points a
     * fortnight apart, a regression gives a more precise answer to a question the data cannot
     * answer that precisely. Two honest endpoints are less misleading.
     */
    fun trend(weighings: List<Weighing>): WeightTrend {
        if (weighings.size < MIN_WEIGHINGS) return WeightTrend.TOO_SOON

        val sorted = weighings.sortedBy { it.day }
        val first = sorted.first()
        val last = sorted.last()
        val days = last.day - first.day
        if (days < MIN_DAYS) return WeightTrend.TOO_SOON

        val lostKg = first.kilograms - last.kilograms
        val perWeek = lostKg / (days / 7f)

        return when {
            perWeek >= TOO_FAST_KG_PER_WEEK -> WeightTrend.FALLING_FAST
            perWeek >= GOOD_KG_PER_WEEK -> WeightTrend.LOSING
            perWeek > BARELY_KG_PER_WEEK -> WeightTrend.BARELY_MOVING
            else -> WeightTrend.STUCK
        }
    }

    /** Kilograms lost since the first weighing. Negative when it has gone up. */
    fun lostSoFar(weighings: List<Weighing>): Float {
        if (weighings.size < 2) return 0f
        val sorted = weighings.sortedBy { it.day }
        return sorted.first().kilograms - sorted.last().kilograms
    }

    /**
     * Whether to ask the patient to weigh themselves.
     *
     * @param sessionsDone how many exercise sessions they have finished
     * @param lastCheckDay the day of the most recent weighing, or null if never
     */
    fun shouldAskForAWeighing(
        goal: Goal?,
        sessionsDone: Int,
        lastCheckDay: Long?,
        today: Long,
    ): Boolean {
        if (goal != Goal.LOSE_WEIGHT) return false
        if (sessionsDone < SESSIONS_BEFORE_ASKING) return false
        if (lastCheckDay == null) return true
        return today - lastCheckDay >= DAYS_BETWEEN_CHECKS
    }

    /**
     * What to offer, given the trend and what the patient can safely manage.
     *
     * The safety gates are not politeness. Somebody with bad pain at rest, a fresh injury, or who
     * stands only with support must not be told to do more because a number on a scale did not
     * move -- the scale knows nothing about their knee.
     */
    fun suggestion(trend: WeightTrend, profile: PatientProfile): ProgressSuggestion = when (trend) {
        WeightTrend.TOO_SOON -> ProgressSuggestion.KEEP_GOING
        WeightTrend.LOSING -> ProgressSuggestion.NO_CHANGE
        WeightTrend.FALLING_FAST -> ProgressSuggestion.SEE_SOMEBODY
        WeightTrend.BARELY_MOVING, WeightTrend.STUCK -> when {
            !safeToDoMore(profile) -> ProgressSuggestion.NO_CHANGE_NOT_SAFE
            else -> ProgressSuggestion.DO_MORE
        }
    }

    /** Whether it is safe to propose more work at all. */
    fun safeToDoMore(profile: PatientProfile): Boolean = when {
        profile.painAtRest == PainAtRest.BAD -> false
        profile.stage == RecoveryStage.FRESH -> false
        profile.mobility == Mobility.SITTING_ONLY -> false
        else -> true
    }

    /**
     * How many more repetitions per set to offer.
     *
     * One. Not a percentage, not a recalculation: the smallest increase a person will actually
     * notice and still finish. A plan that jumps from ten to fifteen is a plan abandoned by
     * Thursday, and an abandoned plan loses more weight than no plan never did.
     */
    const val EXTRA_REPS_PER_SET = 1

    /** How many more steps a day to offer. Half a kilometre, near enough. */
    const val EXTRA_STEPS = 500

    /** The step goal to offer, kept inside what [StepGoalAdvice] considers sane. */
    fun raisedStepGoal(current: Int): Int =
        (current + EXTRA_STEPS).coerceAtMost(StepGoalAdvice.HIGHEST)

    /** True when the weighing is plausible for a person rather than a typo. */
    fun isPlausible(kilograms: Float): Boolean = kilograms in 20f..300f

    /** True when two weighings are close enough to be the same reading. */
    fun sameReading(a: Float, b: Float): Boolean = abs(a - b) < 0.05f
}

/** What the app offers once it has looked at the trend. Never what it does. */
enum class ProgressSuggestion {
    /** Not enough yet. Encourage, suggest nothing. */
    KEEP_GOING,

    /** It is working. Explicitly leave the plan alone. */
    NO_CHANGE,

    /** Stalled, and more work would be safe: offer more reps and more steps. */
    DO_MORE,

    /** Stalled, but more work would not be safe for this person. */
    NO_CHANGE_NOT_SAFE,

    /** Going down fast enough to be worth a conversation with a doctor. */
    SEE_SOMEBODY,
}
