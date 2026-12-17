package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightProgressTest {

    private fun profile(
        goal: Goal? = Goal.LOSE_WEIGHT,
        pain: PainAtRest = PainAtRest.NONE,
        stage: RecoveryStage = RecoveryStage.UNKNOWN,
        mobility: Mobility = Mobility.STANDS_FREELY,
    ) = PatientProfile(goal = goal, painAtRest = pain, stage = stage, mobility = mobility)

    /** Weighings every [every] days, each [stepKg] lighter than the last. */
    private fun series(count: Int, startKg: Float, stepKg: Float, every: Long = 7) =
        (0 until count).map { Weighing(day = it * every, kilograms = startKg - stepKg * it) }

    // ----- the trend --------------------------------------------------------------------

    @Test
    fun `two weighings are not a trend`() {
        assertEquals(WeightTrend.TOO_SOON, WeightProgress.trend(series(2, 80f, 0.5f)))
    }

    @Test
    fun `three weighings crammed into a week are not a trend either`() {
        // The span matters as much as the count: three readings over five days is one reading
        // and two echoes of it.
        val quick = listOf(Weighing(0, 80f), Weighing(2, 79f), Weighing(5, 78f))
        assertEquals(WeightTrend.TOO_SOON, WeightProgress.trend(quick))
    }

    @Test
    fun `steady loss is left alone`() {
        assertEquals(WeightTrend.LOSING, WeightProgress.trend(series(4, 90f, 0.5f)))
    }

    @Test
    fun `a stall is a stall`() {
        assertEquals(WeightTrend.STUCK, WeightProgress.trend(series(4, 90f, 0f)))
    }

    @Test
    fun `gaining weight counts as stuck, not as something worse`() {
        assertEquals(WeightTrend.STUCK, WeightProgress.trend(series(4, 90f, -0.4f)))
    }

    @Test
    fun `a trickle is called a trickle`() {
        // 150 g a week: real on paper, invisible on a bathroom scale.
        assertEquals(WeightTrend.BARELY_MOVING, WeightProgress.trend(series(4, 90f, 0.15f)))
    }

    @Test
    fun `losing very fast is flagged rather than praised`() {
        assertEquals(WeightTrend.FALLING_FAST, WeightProgress.trend(series(4, 90f, 1.5f)))
    }

    @Test
    fun `weighings out of order still give the same answer`() {
        val shuffled = series(4, 90f, 0.5f).reversed()
        assertEquals(WeightTrend.LOSING, WeightProgress.trend(shuffled))
    }

    @Test
    fun `an empty list says too soon rather than crashing`() {
        assertEquals(WeightTrend.TOO_SOON, WeightProgress.trend(emptyList()))
    }

    // ----- the safety gates -------------------------------------------------------------

    @Test
    fun `a stall never adds work for somebody in bad pain`() {
        val stuck = WeightTrend.STUCK
        assertEquals(
            ProgressSuggestion.NO_CHANGE_NOT_SAFE,
            WeightProgress.suggestion(stuck, profile(pain = PainAtRest.BAD)),
        )
    }

    @Test
    fun `a stall never adds work during a fresh injury`() {
        assertEquals(
            ProgressSuggestion.NO_CHANGE_NOT_SAFE,
            WeightProgress.suggestion(WeightTrend.STUCK, profile(stage = RecoveryStage.FRESH)),
        )
    }

    @Test
    fun `a stall never adds work for somebody who cannot stand`() {
        assertEquals(
            ProgressSuggestion.NO_CHANGE_NOT_SAFE,
            WeightProgress.suggestion(WeightTrend.STUCK, profile(mobility = Mobility.SITTING_ONLY)),
        )
    }

    @Test
    fun `a stall does offer more work when that is safe`() {
        assertEquals(ProgressSuggestion.DO_MORE, WeightProgress.suggestion(WeightTrend.STUCK, profile()))
        assertEquals(
            ProgressSuggestion.DO_MORE,
            WeightProgress.suggestion(WeightTrend.BARELY_MOVING, profile()),
        )
    }

    @Test
    fun `losing weight explicitly changes nothing`() {
        assertEquals(ProgressSuggestion.NO_CHANGE, WeightProgress.suggestion(WeightTrend.LOSING, profile()))
    }

    @Test
    fun `falling fast sends them to a person, not to more exercises`() {
        assertEquals(
            ProgressSuggestion.SEE_SOMEBODY,
            WeightProgress.suggestion(WeightTrend.FALLING_FAST, profile()),
        )
    }

    // ----- when to ask ------------------------------------------------------------------

    @Test
    fun `nobody is asked to weigh themselves unless losing weight is the goal`() {
        for (goal in Goal.entries.filter { it != Goal.LOSE_WEIGHT }) {
            assertFalse(
                "$goal should not be asked",
                WeightProgress.shouldAskForAWeighing(goal, sessionsDone = 50, lastCheckDay = null, today = 100),
            )
        }
    }

    @Test
    fun `somebody who has barely exercised is not asked why the scales have not moved`() {
        assertFalse(
            WeightProgress.shouldAskForAWeighing(Goal.LOSE_WEIGHT, sessionsDone = 1, lastCheckDay = null, today = 90),
        )
    }

    @Test
    fun `after a fair stretch of exercising they are asked once`() {
        assertTrue(
            WeightProgress.shouldAskForAWeighing(
                Goal.LOSE_WEIGHT,
                sessionsDone = WeightProgress.SESSIONS_BEFORE_ASKING,
                lastCheckDay = null,
                today = 30,
            ),
        )
    }

    @Test
    fun `having just weighed themselves they are left in peace`() {
        assertFalse(
            WeightProgress.shouldAskForAWeighing(Goal.LOSE_WEIGHT, sessionsDone = 20, lastCheckDay = 28, today = 30),
        )
    }

    @Test
    fun `a fortnight later they are asked again`() {
        assertTrue(
            WeightProgress.shouldAskForAWeighing(Goal.LOSE_WEIGHT, sessionsDone = 20, lastCheckDay = 10, today = 24),
        )
    }

    // ----- the numbers offered ----------------------------------------------------------

    @Test
    fun `a raised step goal stays inside what the step advice considers sane`() {
        assertEquals(StepGoalAdvice.HIGHEST, WeightProgress.raisedStepGoal(StepGoalAdvice.HIGHEST))
        assertEquals(3_500, WeightProgress.raisedStepGoal(3_000))
    }

    @Test
    fun `the extra work offered is one repetition, not a recalculation`() {
        assertEquals(1, WeightProgress.EXTRA_REPS_PER_SET)
    }

    @Test
    fun `lost so far reads the right way round`() {
        assertEquals(1.5f, WeightProgress.lostSoFar(series(4, 90f, 0.5f)), 0.001f)
        assertTrue("gaining should read negative", WeightProgress.lostSoFar(series(4, 90f, -0.5f)) < 0f)
        assertEquals(0f, WeightProgress.lostSoFar(listOf(Weighing(0, 80f))), 0.001f)
    }

    @Test
    fun `an impossible weighing is rejected before it reaches the trend`() {
        assertFalse(WeightProgress.isPlausible(0f))
        assertFalse(WeightProgress.isPlausible(650f))
        assertTrue(WeightProgress.isPlausible(72.5f))
    }
}
