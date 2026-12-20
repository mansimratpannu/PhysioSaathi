package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Distance and effort for a ride, where the rider supplies the distance.
 *
 * The point of these is that nothing is ever invented. A ride with no distance typed in must
 * still show no kilometres, exactly as before -- the new field is an opportunity to be
 * accurate, not a licence to guess.
 */
class CyclingDistanceTest {

    private val hour = 3_600_000L

    @Test
    fun `a ride with no distance typed in still shows none`() {
        val r = Walking.summarise(steps = 0, durationMs = hour, activity = ActivityType.CYCLE)
        assertEquals(0, r.metres)
        assertEquals(0f, r.speedKmh, 0.01f)
    }

    @Test
    fun `steps recorded during a ride are ignored`() {
        // A pedometer picks up road vibration. None of it is a step, and none of it is distance.
        val r = Walking.summarise(steps = 4000, durationMs = hour, activity = ActivityType.CYCLE)
        assertEquals(0, r.steps)
        assertEquals(0, r.metres)
    }

    @Test
    fun `a typed distance is used, and the speed follows from it`() {
        val r = Walking.summarise(
            steps = 0, durationMs = hour, activity = ActivityType.CYCLE, enteredMetres = 20_000,
        )
        assertEquals(20_000, r.metres)
        assertEquals(20f, r.speedKmh, 0.01f)
        assertEquals(20f, r.kilometres, 0.01f)
    }

    @Test
    fun `a typed distance on a walk is ignored, because the steps know better`() {
        val r = Walking.summarise(
            steps = 1000, durationMs = hour, heightCm = 170,
            activity = ActivityType.WALK, enteredMetres = 99_000,
        )
        assertTrue("walk distance should come from steps", r.metres in 500..900)
    }

    @Test
    fun `a negative distance is treated as none`() {
        val r = Walking.summarise(
            steps = 0, durationMs = hour, activity = ActivityType.CYCLE, enteredMetres = -5,
        )
        assertEquals(0, r.metres)
    }

    @Test
    fun `effort on a bicycle follows the speed once there is one`() {
        val potter = Walking.kilocalories(12f, 70f, hour, ActivityType.CYCLE, hasRealSpeed = true)
        val hard = Walking.kilocalories(28f, 70f, hour, ActivityType.CYCLE, hasRealSpeed = true)
        assertTrue("a hard ride must cost more than a potter", hard!! > potter!!)
    }

    @Test
    fun `with no distance the ride falls back to the fixed figure, not to resting`() {
        val unknown = Walking.kilocalories(0f, 70f, hour, ActivityType.CYCLE, hasRealSpeed = false)
        assertEquals((6.8f * 70f).toInt(), unknown)
    }

    @Test
    fun `only cycling takes a typed distance`() {
        assertTrue(ActivityType.CYCLE.entersDistance)
        ActivityType.entries.filter { it != ActivityType.CYCLE }.forEach {
            assertTrue("$it should not take a typed distance", !it.entersDistance)
        }
    }

    @Test
    fun `everything that covers ground has a distance, and meditation does not`() {
        // Meditation is the one activity with no distance at all, and that is not a gap to be
        // filled in later: a distance for sitting still would be a nonsense figure.
        ActivityType.entries.filter { it != ActivityType.MEDITATE }.forEach {
            assertTrue("$it shows no distance at all", it.hasDistance)
        }
        assertTrue("meditation must not claim a distance", !ActivityType.MEDITATE.hasDistance)
    }

    @Test
    fun `meditation records its minutes and nothing it cannot know`() {
        val r = Walking.summarise(
            steps = 400,                       // a pocket jostled during a sit
            durationMs = 20 * 60_000L,
            weightKg = 70f,
            activity = ActivityType.MEDITATE,
        )
        assertEquals(0, r.steps)
        assertEquals(0, r.metres)
        assertEquals(20 * 60_000L, r.durationMs)
        // Barely above resting, which is the honest figure for sitting quietly.
        assertEquals((1.3f * 70f / 3f).toInt(), r.kilocalories)
    }
}
