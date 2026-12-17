package com.physiosaathi.domain

import androidx.annotation.StringRes
import com.physiosaathi.R

/**
 * The line across the top of Home.
 *
 * It is chosen from what the patient has actually done today, not picked at random. "Great job
 * today" shown to somebody who has not got out of bed is a lie that the app only gets to tell
 * once before the whole screen stops meaning anything -- and in a rehabilitation app the person
 * reading it may be having a genuinely bad week.
 *
 * So the warm lines are earned, and the rest are an invitation rather than a telling-off.
 * Nothing here ever says "you missed", "you failed", or counts days lost.
 */
object Affirmations {

    /**
     * @param done how many of today's planned things are finished
     * @param planned how many were planned for today
     * @param steps steps so far today
     * @param stepGoal the daily target, 0 when there is not one
     * @param streakDays days in a row up to and including yesterday
     */
    @StringRes
    fun forToday(done: Int, planned: Int, steps: Int, stepGoal: Int, streakDays: Int): Int = when {
        // Everything done. The best thing the day can be.
        planned > 0 && done >= planned -> when {
            streakDays >= 7 -> R.string.affirm_all_done_streak
            else -> R.string.affirm_all_done
        }

        // Part-way. Worth saying out loud: a half-finished day is the one most likely to be
        // abandoned, and it is also the one where encouragement does the most good.
        planned > 0 && done > 0 -> R.string.affirm_part_done

        // Nothing from the plan, but they have been walking. Still a day they moved.
        stepGoal > 0 && steps >= stepGoal -> R.string.affirm_steps_done

        // Within sight of the step goal. The most useful moment to say anything at all: a
        // person 400 steps short will often go and do those 400 steps.
        stepGoal > 0 && steps >= (stepGoal * NEARLY_THERE).toInt() -> R.string.affirm_nearly

        steps >= STEPS_WORTH_MENTIONING -> R.string.affirm_walking

        // Nothing yet today, but they have been keeping it up.
        streakDays >= 3 -> R.string.affirm_streak_waiting

        // Nothing done at all. An invitation, never a reproach.
        planned > 0 -> R.string.affirm_lets_go
        else -> R.string.affirm_welcome
    }

    /** Enough walking to be worth a word, even with nothing else done. */
    const val STEPS_WORTH_MENTIONING = 1_000

    /** How much of the step goal counts as nearly there. */
    const val NEARLY_THERE = 0.75f
}
