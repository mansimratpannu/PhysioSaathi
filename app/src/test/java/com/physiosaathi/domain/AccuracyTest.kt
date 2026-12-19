package com.physiosaathi.domain

import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccuracyTest {

    private fun session(reps: Int, warned: Int, watched: Boolean = true) = SessionEntity(
        planExerciseId = null,
        exerciseId = "mini_squat",
        side = Side.LEFT,
        day = 1,
        startedAtMillis = 0,
        durationMs = 60_000,
        targetReps = reps,
        reps = reps,
        repsWithWarning = warned,
        warningCounts = emptyMap(),
        stoppedForPain = false,
        bestAngle = if (watched) 90f else null,
    )

    @Test
    fun `no camera sessions means no figure at all`() {
        // Not 100. A patient who never turned the camera on has not been measured, and a
        // perfect score would be the app making one up.
        assertNull(Accuracy.percent(emptyList()))
        assertNull(Accuracy.percent(listOf(session(10, 0, watched = false))))
    }

    @Test
    fun `clean reps give a full score`() {
        assertEquals(100, Accuracy.percent(listOf(session(10, 0))))
    }

    @Test
    fun `warnings pull the figure down by the share of reps`() {
        assertEquals(80, Accuracy.percent(listOf(session(10, 2))))
        assertEquals(50, Accuracy.percent(listOf(session(8, 4))))
    }

    @Test
    fun `the figure is over all reps, not an average of sessions`() {
        // A 20-rep session and a 2-rep session do not count equally: 22 reps, 2 warned.
        assertEquals(91, Accuracy.percent(listOf(session(20, 2), session(2, 0))))
    }

    @Test
    fun `sessions the camera did not watch are left out, not counted as perfect`() {
        val mixed = listOf(session(10, 5), session(10, 0, watched = false))
        assertEquals(50, Accuracy.percent(mixed))
    }

    @Test
    fun `more warnings than reps cannot push the figure below zero`() {
        assertEquals(0, Accuracy.percent(listOf(session(5, 9))))
    }
}
