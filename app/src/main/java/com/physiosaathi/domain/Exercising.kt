package com.physiosaathi.domain

import com.physiosaathi.engine.Effort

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
    }

    fun kilocalories(effort: Effort, weightKg: Float?, durationMs: Long): Int {
        if (weightKg == null || weightKg <= 0f || durationMs <= 0L) return 0
        val hours = durationMs / 3_600_000f
        return (met(effort) * weightKg * hours).toInt()
    }
}
