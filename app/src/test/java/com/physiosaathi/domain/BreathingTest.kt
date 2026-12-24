package com.physiosaathi.domain

import com.physiosaathi.engine.Effort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The breathing reminders.
 *
 * The thing being tested is restraint: a reminder that fires on every rep would be turned off
 * within a day, and then it protects nobody.
 */
class BreathingTest {

    private val on = BreathingState()

    private fun due(
        state: BreathingState,
        rep: Int,
        nowMs: Long = 0L,
        enabled: Boolean = true,
        correction: Boolean = false,
    ) = BreathingCoach.isCueDue(state, rep, nowMs, enabled, correction)

    @Test
    fun `nothing is said before the first few reps`() {
        assertFalse(due(on, rep = 0))
        assertFalse(due(on, rep = 1))
        assertTrue(due(on, rep = Breathing.FIRST_CUE_REP))
    }

    @Test
    fun `turned off in settings means silence`() {
        assertFalse(due(on, rep = 5, enabled = false))
    }

    @Test
    fun `a form correction always wins`() {
        // Two voices over each other leave the patient with neither, and the correction is
        // about doing the exercise safely at all.
        assertTrue(due(on, rep = 5, correction = false))
        assertFalse(due(on, rep = 5, correction = true))
    }

    @Test
    fun `a second reminder needs both enough reps and enough time`() {
        val after = BreathingCoach.afterCue(on, repInSet = 2, nowMs = 0L)
        // Plenty of reps, but seconds later: somebody racing through them.
        assertFalse(due(after, rep = 2 + Breathing.REPS_BETWEEN, nowMs = 1_000L))
        // Plenty of time, but only one more rep: somebody going very slowly.
        assertFalse(due(after, rep = 3, nowMs = Breathing.MS_BETWEEN + 1))
        // Both.
        assertTrue(due(after, rep = 2 + Breathing.REPS_BETWEEN, nowMs = Breathing.MS_BETWEEN + 1))
    }

    @Test
    fun `it stops after a few reminders in one set`() {
        var state = on
        var nowMs = 0L
        var rep = Breathing.FIRST_CUE_REP
        var said = 0
        repeat(60) {
            if (BreathingCoach.isCueDue(state, rep, nowMs, enabled = true, correctionSpeaking = false)) {
                state = BreathingCoach.afterCue(state, rep, nowMs)
                said++
            }
            rep++
            nowMs += Breathing.MS_BETWEEN + 1
        }
        assertEquals(Breathing.MAX_PER_SET, said)
    }

    @Test
    fun `a new set earns a new allowance`() {
        var state = on
        repeat(Breathing.MAX_PER_SET) { state = BreathingCoach.afterCue(state, 5, 0L) }
        assertFalse(due(state, rep = 5, nowMs = 1_000_000L))
        assertTrue(due(state.newSet(), rep = 5, nowMs = 1_000_000L))
    }

    @Test
    fun `a hold has a reminder half-way, and a long one more, but never as it ends`() {
        fun cues(hold: Int) = (0..hold).filter { BreathingCoach.isHoldCueDue(it, hold) }
        assertEquals(listOf(2), cues(5))
        assertEquals(listOf(5), cues(10))
        assertEquals(listOf(15), cues(30))
        assertEquals(listOf(25), cues(60))
        assertEquals(listOf(25, 50, 75), cues(120))
    }

    @Test
    fun `the advice depends on whether a muscle is working`() {
        // Breathing out on the effort is the rule for working a muscle; breathing evenly is
        // the rule for moving a joint. They must not be the same sentence.
        assertNotEquals(
            Breathing.guidance(Effort.STRENGTHENING),
            Breathing.guidance(Effort.GENTLE_RANGE),
        )
        assertNotEquals(
            Breathing.cue(Effort.STRENGTHENING),
            Breathing.cue(Effort.GENTLE_RANGE),
        )
    }
}
