package com.physiosaathi.domain

import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A doctor's proposal meeting the patient's plan.
 *
 * The rules being pinned: adding what is already there changes it instead of doubling
 * it; changing or removing what the patient has since taken out is skipped, never
 * resurrected; an exercise this build does not know is skipped while the rest applies;
 * and numbers outside the safe ranges are refused, not clamped into something the
 * doctor did not ask for.
 */
class DoctorProposalTest {

    private val today = 20_000L
    private val known = setOf("mini_squat", "heel_slide", "ankle_pump")

    private fun row(
        id: Long,
        exerciseId: String,
        side: Side = Side.EITHER,
        sets: Int = 2,
        reps: Int = 10,
        times: Int = 1,
        startDay: Long = today - 30,
        endDay: Long? = null,
    ) = PlanExerciseEntity(id, exerciseId, side, sets, reps, times, startDay, endDay)

    private val plan = listOf(
        row(1, "mini_squat"),
        row(2, "heel_slide", side = Side.LEFT),
        row(3, "custom:Wall slides"),
        row(4, "ankle_pump", endDay = today - 1),   // ended: history, not the plan
    )

    private fun item(
        exerciseId: String,
        action: ProposalAction,
        sets: Int = 3,
        reps: Int = 12,
        times: Int = 2,
        side: Side = Side.EITHER,
    ) = ProposalExercise(exerciseId, action, sets, reps, times, side)

    @Test
    fun `add change and remove all land`() {
        val result = ProposalApply.plan(
            plan,
            DoctorProposal(
                exercises = listOf(
                    item("ankle_pump", ProposalAction.ADD),
                    item("mini_squat", ProposalAction.CHANGE, sets = 4),
                    item("heel_slide", ProposalAction.REMOVE, side = Side.LEFT),
                ),
            ),
            today,
            known,
        )
        assertEquals(1, result.additions.size)
        assertEquals("ankle_pump", result.additions.single().exerciseId)
        assertEquals(today, result.additions.single().startDay)
        assertEquals(1, result.changes.size)
        assertEquals(1L, result.changes.single().first.id)
        assertEquals(4, result.changes.single().second.sets)
        assertEquals(listOf(2L), result.removals.map { it.id })
        assertTrue(result.skipped.isEmpty())
    }

    @Test
    fun `adding what is already there changes it instead of doubling it`() {
        val result = ProposalApply.plan(
            plan,
            DoctorProposal(exercises = listOf(item("mini_squat", ProposalAction.ADD, sets = 5))),
            today,
            known,
        )
        assertTrue(result.additions.isEmpty())
        assertEquals(1, result.changes.size)
        assertEquals(5, result.changes.single().second.sets)
    }

    @Test
    fun `change or remove of something no longer in the plan is skipped`() {
        val result = ProposalApply.plan(
            plan,
            DoctorProposal(
                exercises = listOf(
                    item("ankle_pump", ProposalAction.CHANGE),   // ended yesterday
                    item("ankle_pump", ProposalAction.REMOVE),
                ),
            ),
            today,
            known,
        )
        assertEquals(0, result.appliedCount)
        assertEquals(2, result.skipped.size)
    }

    @Test
    fun `an unknown exercise is skipped and the rest still applies`() {
        val result = ProposalApply.plan(
            plan,
            DoctorProposal(
                exercises = listOf(
                    item("exercise_from_the_future", ProposalAction.ADD),
                    item("mini_squat", ProposalAction.CHANGE, sets = 3),
                ),
            ),
            today,
            known,
        )
        assertEquals(1, result.changes.size)
        assertEquals(listOf("exercise_from_the_future"), result.skipped.map { it.exerciseId })
    }

    @Test
    fun `a custom exercise already in the plan can be changed and removed`() {
        val result = ProposalApply.plan(
            plan,
            DoctorProposal(
                exercises = listOf(item("custom:Wall slides", ProposalAction.REMOVE)),
            ),
            today,
            known,
        )
        assertEquals(listOf(3L), result.removals.map { it.id })
    }

    @Test
    fun `numbers outside the safe ranges are skipped, never clamped`() {
        val result = ProposalApply.plan(
            plan,
            DoctorProposal(
                exercises = listOf(
                    item("ankle_pump", ProposalAction.ADD, sets = 50),
                    item("mini_squat", ProposalAction.CHANGE, reps = 0),
                ),
            ),
            today,
            known,
        )
        assertEquals(0, result.appliedCount)
        assertEquals(2, result.skipped.size)
    }

    @Test
    fun `validation catches empty, duplicate, unknown and out-of-range proposals`() {
        assertEquals(ProposalProblem.EMPTY, DoctorProposal().problem(known))
        assertNull(DoctorProposal(note = "Keep going.").problem(known))
        assertEquals(
            ProposalProblem.DUPLICATE_EXERCISE,
            DoctorProposal(
                exercises = listOf(
                    item("mini_squat", ProposalAction.CHANGE),
                    item("mini_squat", ProposalAction.REMOVE),
                ),
            ).problem(known),
        )
        assertEquals(
            ProposalProblem.UNKNOWN_EXERCISE,
            DoctorProposal(exercises = listOf(item("nope", ProposalAction.ADD))).problem(known),
        )
        // Removing a custom exercise is fine even though the catalog does not know it.
        assertNull(
            DoctorProposal(
                exercises = listOf(item("custom:Wall slides", ProposalAction.REMOVE)),
            ).problem(known),
        )
        assertEquals(
            ProposalProblem.NUMBERS_OUT_OF_RANGE,
            DoctorProposal(
                exercises = listOf(item("mini_squat", ProposalAction.CHANGE, times = 9)),
            ).problem(known),
        )
        assertEquals(
            ProposalProblem.NOTE_TOO_LONG,
            DoctorProposal(note = "x".repeat(DoctorProposal.MAX_NOTE_LENGTH + 1)).problem(known),
        )
    }
}
