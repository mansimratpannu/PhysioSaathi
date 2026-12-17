package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StepGoalAdviceTest {

    private fun profile(
        goal: Goal? = Goal.STAY_HEALTHY,
        age: Int? = null,
        mobility: Mobility = Mobility.STANDS_FREELY,
        unsteady: Boolean = false,
        pain: PainAtRest = PainAtRest.NONE,
        stage: RecoveryStage = RecoveryStage.UNKNOWN,
    ) = PatientProfile(
        goal = goal,
        ageYears = age,
        mobility = mobility,
        unsteady = unsteady,
        painAtRest = pain,
        stage = stage,
    )

    @Test
    fun `somebody who cannot stand is given no step goal at all`() {
        // Not a small goal. Showing a walking target to somebody who told us they cannot stand
        // is the app ignoring an answer it asked for.
        assertEquals(0, StepGoalAdvice.recommend(profile(mobility = Mobility.SITTING_ONLY)))
        assertEquals(listOf(StepGoalReason.SITTING_ONLY), StepGoalAdvice.reasons(profile(mobility = Mobility.SITTING_ONLY)))
    }

    @Test
    fun `losing weight asks for more walking than recovering from an injury`() {
        assertTrue(
            StepGoalAdvice.recommend(profile(goal = Goal.LOSE_WEIGHT)) >
                StepGoalAdvice.recommend(profile(goal = Goal.RECOVER)),
        )
    }

    @Test
    fun `every reason to walk less lowers the number`() {
        val easy = StepGoalAdvice.recommend(profile())
        assertTrue(StepGoalAdvice.recommend(profile(mobility = Mobility.STANDS_WITH_SUPPORT)) < easy)
        assertTrue(StepGoalAdvice.recommend(profile(unsteady = true)) < easy)
        assertTrue(StepGoalAdvice.recommend(profile(pain = PainAtRest.SOME)) < easy)
        assertTrue(StepGoalAdvice.recommend(profile(pain = PainAtRest.BAD)) < easy)
        assertTrue(StepGoalAdvice.recommend(profile(stage = RecoveryStage.FRESH)) < easy)
        assertTrue(StepGoalAdvice.recommend(profile(age = 80)) < easy)
    }

    @Test
    fun `worse pain lowers it further than mild pain`() {
        assertTrue(
            StepGoalAdvice.recommend(profile(pain = PainAtRest.BAD)) <
                StepGoalAdvice.recommend(profile(pain = PainAtRest.SOME)),
        )
    }

    @Test
    fun `age lowers it in steps rather than all at once`() {
        val young = StepGoalAdvice.recommend(profile(age = 40))
        val sixty = StepGoalAdvice.recommend(profile(age = 60))
        val seventy = StepGoalAdvice.recommend(profile(age = 70))
        val eighty = StepGoalAdvice.recommend(profile(age = 80))
        assertTrue(young >= sixty)
        assertTrue(sixty >= seventy)
        assertTrue(seventy >= eighty)
    }

    @Test
    fun `the worst case still leaves a goal somebody could actually reach`() {
        // Everything stacked. It must not collapse to zero for somebody who can still walk --
        // a goal of nothing tells a recovering patient not to bother.
        val hardest = profile(
            goal = Goal.RECOVER,
            age = 82,
            mobility = Mobility.STANDS_WITH_SUPPORT,
            unsteady = true,
            pain = PainAtRest.BAD,
            stage = RecoveryStage.FRESH,
        )
        assertEquals(StepGoalAdvice.LOWEST, StepGoalAdvice.recommend(hardest))
    }

    @Test
    fun `the most eager case is still not ten thousand`() {
        val keenest = profile(goal = Goal.LOSE_WEIGHT, age = 20)
        assertTrue(StepGoalAdvice.recommend(keenest) <= StepGoalAdvice.HIGHEST)
    }

    @Test
    fun `goals are round numbers`() {
        // 3,847 reads as a measurement of something. A goal should look like a decision.
        for (age in 18..90 step 7) {
            for (goal in Goal.entries) {
                val steps = StepGoalAdvice.recommend(profile(goal = goal, age = age))
                assertEquals("$goal at $age was $steps", 0, steps % 500)
            }
        }
    }

    @Test
    fun `somebody with nothing in the way is told so`() {
        assertEquals(listOf(StepGoalReason.NOTHING_IN_THE_WAY), StepGoalAdvice.reasons(profile(age = 30)))
    }

    @Test
    fun `the reasons given match the things that lowered it`() {
        val reasons = StepGoalAdvice.reasons(profile(age = 70, pain = PainAtRest.SOME, unsteady = true))
        assertTrue(reasons.containsAll(listOf(StepGoalReason.AGE, StepGoalReason.PAIN, StepGoalReason.UNSTEADY)))
    }
}
