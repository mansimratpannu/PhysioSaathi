package com.physiosaathi.domain

import com.physiosaathi.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AffirmationsTest {

    @Test
    fun `finishing everything is praised`() {
        assertEquals(
            R.string.affirm_all_done,
            Affirmations.forToday(done = 3, planned = 3, steps = 0, stepGoal = 4000, streakDays = 0),
        )
    }

    @Test
    fun `a long streak gets its own line`() {
        assertEquals(
            R.string.affirm_all_done_streak,
            Affirmations.forToday(done = 3, planned = 3, steps = 0, stepGoal = 4000, streakDays = 10),
        )
    }

    @Test
    fun `a half-finished day is encouraged, not scolded`() {
        assertEquals(
            R.string.affirm_part_done,
            Affirmations.forToday(done = 1, planned = 3, steps = 0, stepGoal = 4000, streakDays = 0),
        )
    }

    @Test
    fun `somebody who has done nothing is never told they did well`() {
        // The whole reason this is a rule and not a random line.
        val nothing = Affirmations.forToday(done = 0, planned = 3, steps = 0, stepGoal = 4000, streakDays = 0)
        assertNotEquals(R.string.affirm_all_done, nothing)
        assertNotEquals(R.string.affirm_all_done_streak, nothing)
        assertNotEquals(R.string.affirm_part_done, nothing)
        assertEquals(R.string.affirm_lets_go, nothing)
    }

    @Test
    fun `walking counts even when no exercise was done`() {
        assertEquals(
            R.string.affirm_steps_done,
            Affirmations.forToday(done = 0, planned = 2, steps = 4200, stepGoal = 4000, streakDays = 0),
        )
        assertEquals(
            R.string.affirm_walking,
            Affirmations.forToday(done = 0, planned = 2, steps = 1500, stepGoal = 9000, streakDays = 0),
        )
    }

    @Test
    fun `a few steps is not treated as an achievement`() {
        assertEquals(
            R.string.affirm_lets_go,
            Affirmations.forToday(done = 0, planned = 2, steps = 40, stepGoal = 4000, streakDays = 0),
        )
    }

    @Test
    fun `somebody on a streak with nothing done yet is not nagged`() {
        assertEquals(
            R.string.affirm_streak_waiting,
            Affirmations.forToday(done = 0, planned = 2, steps = 0, stepGoal = 4000, streakDays = 5),
        )
    }

    @Test
    fun `being nearly at the step goal is said out loud`() {
        // 3,100 of 4,000. The moment somebody will actually go and finish it.
        assertEquals(
            R.string.affirm_nearly,
            Affirmations.forToday(done = 0, planned = 2, steps = 3_100, stepGoal = 4_000, streakDays = 0),
        )
    }

    @Test
    fun `somebody with no plan at all is welcomed`() {
        assertEquals(
            R.string.affirm_welcome,
            Affirmations.forToday(done = 0, planned = 0, steps = 0, stepGoal = 0, streakDays = 0),
        )
    }

    @Test
    fun `a finished plan still wins when there is no step goal`() {
        assertEquals(
            R.string.affirm_all_done,
            Affirmations.forToday(done = 2, planned = 2, steps = 0, stepGoal = 0, streakDays = 1),
        )
    }
}
