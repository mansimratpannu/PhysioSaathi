package com.physiosaathi.domain

import com.physiosaathi.engine.Effort
import com.physiosaathi.engine.ExerciseDefinition

/**
 * Calories for a guided exercise session.
 *
 * Same method as walking (see [Walking.kilocalories]): a MET value for the effort, times
 * body weight, times the time spent. The MET figures below are the published compendium
 * values for therapeutic exercise and for light body-weight resistance work.
 *
 * Two honest limits, both of which keep the number small rather than flattering:
 *
 *  - Effort is read off the exercise's own [Effort], not off the patient. The compendium
 *    figure assumes a person of average fitness working at an ordinary pace.
 *  - The time counted is the time the session was running, rest between sets included,
 *    because that is what the clock on the screen shows. Counting only the reps would
 *    produce a larger number from a shorter time and look like a reward for resting less.
 *
 * It is a reasonable estimate and is labelled as one. It is not a measurement, and no
 * decision in the app is taken on the strength of it.
 */
object Exercising {

    fun met(effort: Effort): Float = when (effort) {
        // Moving a joint through its range, seated or lying. Barely above sitting still.
        Effort.GENTLE_RANGE -> 2.3f
        // Body-weight work against gravity.
        Effort.STRENGTHENING -> 3.5f
        // Brisk, whole-body work.
        Effort.HIGH_ACTIVITY -> 5.0f
    }

    /**
     * Seconds a single repetition takes, counting both halves of it.
     *
     * Four is not measured from anybody: it is the pace the app's own coaching asks for, a
     * slow count out and a slow count back, which is what the rep counter and the form checks
     * are tuned to. Somebody rushing will finish sooner and the clock on the session screen
     * will say so; this figure is only ever used to tell a patient roughly what they are
     * about to commit to before they start.
     */
    const val SECONDS_PER_REP = 4

    /** The same for an exercise done at speed. A little over the pace itself, to start and stop. */
    const val SECONDS_PER_QUICK_REP = 2

    /** Seconds to come out of one hold and get into position for the next. */
    const val SECONDS_BETWEEN_HOLDS = 5

    /** How long one repetition of [exercise] takes. For a hold, that is the hold itself. */
    fun secondsPerRep(exercise: ExerciseDefinition?): Int =
        exercise?.hold?.let { it.seconds + SECONDS_BETWEEN_HOLDS }
            ?: if (exercise?.quick == true) SECONDS_PER_QUICK_REP else SECONDS_PER_REP

    /** Seconds of rest between sets, as the plan intends them to be taken. */
    const val REST_SECONDS = 30

    /**
     * Roughly how long [sets] sets of [repsPerSet] will take, in milliseconds.
     *
     * Rest counts between sets but not after the last one, which is why this is sets - 1.
     * Deliberately an ESTIMATE and labelled as one wherever it is shown: a patient who is
     * told six minutes and takes nine has not failed at anything.
     */
    fun estimatedMs(sets: Int, repsPerSet: Int, secondsPerRep: Int = SECONDS_PER_REP): Long {
        if (sets <= 0 || repsPerSet <= 0) return 0L
        val working = sets.toLong() * repsPerSet * secondsPerRep
        val resting = (sets - 1).coerceAtLeast(0).toLong() * REST_SECONDS
        return (working + resting) * 1000L
    }

    fun kilocalories(effort: Effort, weightKg: Float?, durationMs: Long): Int {
        if (weightKg == null || weightKg <= 0f || durationMs <= 0L) return 0
        val hours = durationMs / 3_600_000f
        return (met(effort) * weightKg * hours).toInt()
    }
}
