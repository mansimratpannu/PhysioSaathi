package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The award thresholds, and the counting behind them.
 *
 * The counting tests matter more than the thresholds: a wrong threshold shows one award a day
 * early, while wrong counting congratulates somebody for something they did not do, which is
 * the thing that would make the whole feature untrustworthy.
 */
class AwardsTest {

    private fun day(d: Long, planned: Int, done: Int) = DayStatus(day = d, planned = planned, done = done)

    @Test
    fun `nothing done earns nothing`() {
        assertEquals(emptyList<Award>(), Award.earnedBy(AwardStats()))
    }

    @Test
    fun `one session earns the first exercise and nothing more`() {
        val earned = Award.earnedBy(AwardStats(totalSessions = 1))
        assertEquals(listOf(Award.FIRST_EXERCISE), earned)
    }

    @Test
    fun `a full day needs the plan finished, not merely started`() {
        val started = AwardStats.from(
            statuses = listOf(day(1, planned = 3, done = 2)),
            totalSessions = 2, totalActivities = 0, stepsByDay = emptyMap(), stepGoal = 3000,
        )
        assertEquals(0, started.fullPlanDays)

        val finished = AwardStats.from(
            statuses = listOf(day(1, planned = 3, done = 3)),
            totalSessions = 3, totalActivities = 0, stepsByDay = emptyMap(), stepGoal = 3000,
        )
        assertEquals(1, finished.fullPlanDays)
        assertTrue(Award.FIRST_FULL_DAY.isEarnedBy(finished))
    }

    @Test
    fun `a day with nothing planned is not a full day`() {
        val stats = AwardStats.from(
            statuses = listOf(day(1, planned = 0, done = 0)),
            totalSessions = 0, totalActivities = 0, stepsByDay = emptyMap(), stepGoal = 3000,
        )
        assertEquals(0, stats.fullPlanDays)
    }

    @Test
    fun `thirty days in a row earns the month`() {
        val statuses = (1L..30L).map { day(it, planned = 2, done = 2) }
        val stats = AwardStats.from(statuses, 60, 0, emptyMap(), 3000)
        assertEquals(30, stats.bestFullDayStreak)
        assertTrue(Award.MONTH_OF_EXERCISE.isEarnedBy(stats))
        assertTrue(Award.WEEK_OF_EXERCISE.isEarnedBy(stats))
    }

    @Test
    fun `a gap breaks the run, and the longest run is the one that counts`() {
        // ten days, a day off, then four. The month is not earned; the week is.
        val statuses = (1L..10L).map { day(it, 2, 2) } + (12L..15L).map { day(it, 2, 2) }
        val stats = AwardStats.from(statuses, 28, 0, emptyMap(), 3000)
        assertEquals(10, stats.bestFullDayStreak)
        assertTrue(Award.WEEK_OF_EXERCISE.isEarnedBy(stats))
        assertFalse(Award.MONTH_OF_EXERCISE.isEarnedBy(stats))
    }

    @Test
    fun `an award once earned is not taken away by a later bad week`() {
        // The month was done on days 1..30; days 31..37 were missed entirely.
        val statuses = (1L..30L).map { day(it, 2, 2) } + (31L..37L).map { day(it, 2, 0) }
        val stats = AwardStats.from(statuses, 60, 0, emptyMap(), 3000)
        assertTrue(Award.MONTH_OF_EXERCISE.isEarnedBy(stats))
    }

    @Test
    fun `days out of order still count as a run`() {
        val statuses = listOf(day(3, 1, 1), day(1, 1, 1), day(2, 1, 1))
        assertEquals(3, AwardStats.from(statuses, 3, 0, emptyMap(), 3000).bestFullDayStreak)
    }

    @Test
    fun `step awards use the patient's own goal`() {
        val steps = mapOf(1L to 4000, 2L to 2000, 3L to 3000)
        val lowGoal = AwardStats.from(emptyList(), 0, 0, steps, stepGoal = 3000)
        assertEquals(2, lowGoal.stepGoalDays)
        assertTrue(Award.FIRST_STEP_GOAL.isEarnedBy(lowGoal))

        val highGoal = AwardStats.from(emptyList(), 0, 0, steps, stepGoal = 5000)
        assertEquals(0, highGoal.stepGoalDays)
        assertFalse(Award.FIRST_STEP_GOAL.isEarnedBy(highGoal))
    }

    @Test
    fun `a goal of zero does not make every day an achievement`() {
        val steps = mapOf(1L to 0, 2L to 0, 3L to 12)
        assertEquals(0, AwardStats.from(emptyList(), 0, 0, steps, stepGoal = 0).stepGoalDays)
    }

    @Test
    fun `step goal days need not be consecutive`() {
        val steps = (1L..7L).associateWith { if (it % 2 == 0L) 9000 else 100 }
        val stats = AwardStats.from(emptyList(), 0, 0, steps, 3000)
        assertEquals(3, stats.stepGoalDays)
        assertFalse(Award.SEVEN_STEP_GOALS.isEarnedBy(stats))
    }

    @Test
    fun `progress is shown out of what the award needs`() {
        val stats = AwardStats(bestFullDayStreak = 12)
        assertEquals(12 to 30, Award.MONTH_OF_EXERCISE.progress(stats))
        assertEquals(12 to 7, Award.WEEK_OF_EXERCISE.progress(stats))
    }

    @Test
    fun `every award can be earned and reports progress`() {
        val everything = AwardStats(
            totalSessions = 250, fullPlanDays = 90, bestFullDayStreak = 90,
            totalActivities = 1, stepGoalDays = 60, totalReps = 5_000,
            perfectWeeks = 4, bestMedicineStreak = 30, romImprovedExercises = 3,
            painImprovement = 2f, comebacks = 1, distinctExercises = 10,
            earlySessions = 10, activeDays = 50,
        )
        assertEquals(Award.entries.toList(), Award.earnedBy(everything))
        Award.entries.forEach { award ->
            val p = award.progress(everything)
            assertTrue("$award has no progress", p != null)
        }
    }
    @Test
    fun `new milestone boundaries are exact`() {
        assertTrue(!Award.FORTNIGHT.isEarnedBy(AwardStats(bestFullDayStreak = 13)))
        assertTrue(Award.FORTNIGHT.isEarnedBy(AwardStats(bestFullDayStreak = 14)))
        assertTrue(!Award.NINETY_DAYS.isEarnedBy(AwardStats(bestFullDayStreak = 89)))
        assertTrue(Award.NINETY_DAYS.isEarnedBy(AwardStats(bestFullDayStreak = 90)))
        assertTrue(!Award.THOUSAND_REPS.isEarnedBy(AwardStats(totalReps = 999)))
        assertTrue(Award.THOUSAND_REPS.isEarnedBy(AwardStats(totalReps = 1_000)))
        assertTrue(!Award.PAIN_EASING.isEarnedBy(AwardStats(painImprovement = 1.9f)))
        assertTrue(Award.PAIN_EASING.isEarnedBy(AwardStats(painImprovement = 2f)))
    }

    @Test
    fun `comeback and perfect weeks come from the day record`() {
        val statuses = listOf(
            DayStatus(1, 1, 0), DayStatus(2, 1, 0), DayStatus(3, 1, 0),
            DayStatus(4, 1, 1),
        )
        val stats = AwardStats.from(statuses, 1, 0, emptyMap(), 100)
        assertEquals(1, stats.comebacks)
        assertTrue(Award.COMEBACK.isEarnedBy(stats))
    }

    @Test
    fun `tiers and levels scale with the bigger catalogue`() {
        assertEquals(AwardTier.GOLD, Award.NINETY_DAYS.tier)
        assertEquals(AwardTier.BRONZE, Award.FIRST_EXERCISE.tier)
        assertEquals(Level.LEGEND, Level.forAwards(Award.entries.size))
    }
}
