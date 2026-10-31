package com.physiosaathi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepCounterTest {

    private fun squatCounter() = RepCounter(RepDirection.DECREASE, restAngle = 160f, targetAngle = 140f)
    private fun RepCounter.feed(angles: List<Double>) = angles.count { update(it.toFloat()) }

    @Test fun `three clean squats count three reps`() {
        val c = squatCounter()
        val completed = c.feed(FakePoses.repAngles(170.0, 130.0, reps = 3))
        assertEquals(3, completed)
        assertEquals(3, c.reps)
    }

    @Test fun `half rep that never reaches the target is not counted`() {
        val c = squatCounter()
        c.feed(FakePoses.ramp(170.0, 145.0, 10) + FakePoses.ramp(145.0, 170.0, 10))
        assertEquals(0, c.reps)
    }

    @Test fun `going down without coming back up is not a rep yet`() {
        val c = squatCounter()
        c.feed(FakePoses.ramp(170.0, 120.0, 10))
        assertEquals(0, c.reps)
        assertEquals(RepCounter.State.TARGET, c.state)
        c.feed(FakePoses.ramp(120.0, 170.0, 10))
        assertEquals(1, c.reps)
    }

    @Test fun `jitter around the target does not add extra reps`() {
        val c = squatCounter()
        // Go down, then wobble 137..143 around the 140 target many times, then stand up once.
        val wobble = List(40) { i -> if (i % 2 == 0) 137.0 else 143.0 }
        c.feed(FakePoses.ramp(170.0, 138.0, 10) + wobble + FakePoses.ramp(138.0, 170.0, 10))
        assertEquals(1, c.reps)
    }

    @Test fun `jitter around the rest angle does not add extra reps`() {
        val c = squatCounter()
        c.feed(FakePoses.repAngles(170.0, 130.0, reps = 1))
        val wobble = List(40) { i -> if (i % 2 == 0) 158.0 else 162.0 }
        c.feed(wobble)
        assertEquals(1, c.reps)
    }

    @Test fun `a single-frame spike past the target is ignored`() {
        val c = squatCounter()
        c.feed(listOf(170.0, 170.0, 130.0, 170.0, 170.0, 170.0))
        assertEquals(0, c.reps)
        assertEquals(RepCounter.State.REST, c.state)
    }

    @Test fun `raising exercises count with INCREASE`() {
        val c = RepCounter(RepDirection.INCREASE, restAngle = 30f, targetAngle = 80f)
        assertEquals(2, c.feed(FakePoses.repAngles(15.0, 95.0, reps = 2)))
    }

    @Test fun `update returns true only on the completing frame`() {
        val c = squatCounter()
        val results = FakePoses.repAngles(170.0, 130.0, reps = 1).map { c.update(it.toFloat()) }
        assertEquals(1, results.count { it })
        assertTrue(results.last() || results.dropLast(1).any { it })
        assertFalse(results.first())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `wrong threshold order is rejected`() {
        RepCounter(RepDirection.DECREASE, restAngle = 120f, targetAngle = 160f)
    }
}
