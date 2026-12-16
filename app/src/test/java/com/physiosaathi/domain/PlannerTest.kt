package com.physiosaathi.domain

import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The starter plan.
 *
 * The questions worth asking of it are not "does it return a list" but "could this plan ever
 * put somebody on an exercise they must not do", and "is this an amount a real person would
 * still be doing in a fortnight".
 */
class PlannerTest {

    private fun profile(
        age: Int? = null,
        height: Int? = null,
        weight: Float? = null,
        areas: Set<BodyPart> = emptySet(),
        side: Side = Side.EITHER,
        pain: PainAtRest = PainAtRest.NONE,
        stage: RecoveryStage = RecoveryStage.UNKNOWN,
        mobility: Mobility = Mobility.STANDS_FREELY,
        unsteady: Boolean = false,
        goal: Goal? = null,
    ) = PatientProfile(
        goal = goal,
        ageYears = age,
        heightCm = height,
        weightKg = weight,
        affectedAreas = areas,
        affectedSide = side,
        painAtRest = pain,
        stage = stage,
        mobility = mobility,
        unsteady = unsteady,
    )

    // ----- Safety ---------------------------------------------------------------------------

    @Test
    fun `a plan never holds an exercise the advisor said to wait on`() {
        // The single most important property in this file.
        Goal.entries.forEach { goal ->
            listOf(
                profile(goal = goal, unsteady = true),
                profile(goal = goal, mobility = Mobility.SITTING_ONLY),
                profile(goal = goal, pain = PainAtRest.BAD),
                profile(goal = goal, stage = RecoveryStage.FRESH),
            ).forEach { p ->
                val advice = Recommender.advise(p)
                val blocked = advice.notNow.map { it.exercise.id }.toSet()
                val planned = Planner.build(p, advice).items.map { it.exercise.id }.toSet()
                assertTrue(
                    "$goal: planned a blocked exercise ${planned intersect blocked}",
                    (planned intersect blocked).isEmpty(),
                )
            }
        }
    }

    @Test
    fun `somebody who cannot stand is given nothing that needs standing`() {
        val plan = Planner.build(profile(mobility = Mobility.SITTING_ONLY, goal = Goal.RECOVER))
        assertTrue(plan.items.isNotEmpty())
        assertTrue(plan.items.none { it.exercise.posture.needsStanding })
    }

    // ----- How much ------------------------------------------------------------------------

    @Test
    fun `bad pain gets the shortest plan`() {
        assertEquals(2, Planner.size(profile(pain = PainAtRest.BAD)))
        assertEquals(3, Planner.size(profile(pain = PainAtRest.SOME)))
        assertEquals(4, Planner.size(profile(pain = PainAtRest.NONE)))
    }

    @Test
    fun `a fresh injury and old age both keep the plan small`() {
        assertEquals(3, Planner.size(profile(stage = RecoveryStage.FRESH)))
        assertEquals(3, Planner.size(profile(age = 70)))
        // The reductions do not stack below the floor.
        assertEquals(2, Planner.size(profile(age = 70, pain = PainAtRest.BAD, stage = RecoveryStage.FRESH)))
    }

    @Test
    fun `wanting to get stronger earns one more exercise, but no more than the cap`() {
        assertEquals(5, Planner.size(profile(goal = Goal.GET_STRONGER)))
        Goal.entries.forEach {
            assertTrue(Planner.size(profile(goal = it)) <= Planner.MAX_ITEMS)
            assertTrue(Planner.size(profile(goal = it)) >= Planner.MIN_ITEMS)
        }
    }

    @Test
    fun `the plan is never longer than the size allows`() {
        Goal.entries.forEach { goal ->
            val p = profile(goal = goal)
            assertTrue(Planner.build(p).items.size <= Planner.size(p))
        }
    }

    // ----- What goes in it -------------------------------------------------------------------

    @Test
    fun `everybody gets something to start with`() {
        Goal.entries.forEach { goal ->
            val plan = Planner.build(profile(goal = goal))
            assertFalse("$goal got an empty plan", plan.isEmpty)
            assertTrue("$goal got too few", plan.items.size >= Planner.MIN_ITEMS)
        }
    }

    @Test
    fun `the treated joint fills most of the plan`() {
        val plan = Planner.build(profile(areas = setOf(BodyPart.KNEE), goal = Goal.RECOVER))
        val knees = plan.items.count { it.exercise.bodyPart == BodyPart.KNEE }
        assertTrue("expected the knee to dominate, got $knees of ${plan.items.size}", knees >= 2)
    }

    @Test
    fun `a healthy person is not given four exercises for one joint`() {
        // Nothing is being treated, so the plan should move the whole body about.
        val plan = Planner.build(profile(goal = Goal.STAY_HEALTHY))
        val perPart = plan.items.groupingBy { it.exercise.bodyPart }.eachCount()
        assertTrue("one joint took over the plan: $perPart", perPart.values.all { it <= 2 })
        assertTrue(perPart.keys.size >= 2)
    }

    @Test
    fun `a one-sided exercise goes on the side being treated`() {
        val plan = Planner.build(profile(areas = setOf(BodyPart.KNEE), side = Side.LEFT, goal = Goal.RECOVER))
        plan.items.filter { it.exercise.oneSided }.forEach {
            assertEquals(Side.LEFT, it.side)
        }
    }

    // ----- What it says about itself ---------------------------------------------------------

    @Test
    fun `every plan says it is only a starting point`() {
        Goal.entries.forEach { goal ->
            val plan = Planner.build(profile(goal = goal))
            assertTrue(plan.notes.any { it.messageRes == com.physiosaathi.R.string.plan_note_starting_point })
        }
    }

    @Test
    fun `a plan kept small for pain says why`() {
        val plan = Planner.build(profile(pain = PainAtRest.SOME, goal = Goal.RECOVER))
        assertTrue(plan.notes.any { it.messageRes == com.physiosaathi.R.string.plan_note_small_start })
    }

    @Test
    fun `the daily load of a starting plan stays sane`() {
        // Not a clinical limit: a guard against a plan nobody would do twice.
        Goal.entries.forEach { goal ->
            val plan = Planner.build(profile(goal = goal))
            assertTrue(
                "$goal asks for ${plan.repsPerDay} reps a day",
                plan.repsPerDay <= 400,
            )
        }
    }
}
