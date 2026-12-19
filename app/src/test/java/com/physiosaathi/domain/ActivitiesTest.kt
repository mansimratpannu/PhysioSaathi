package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Activity types and the all-day step total.
 *
 * The question running through all of it: does the app ever claim to have measured something
 * it only guessed?
 */
class ActivitiesTest {

    // ----- What each activity can honestly claim ---------------------------------------------

    @Test
    fun `step activities claim a distance, and cycling only once it is given one`() {
        assertTrue(ActivityType.WALK.hasDistance)
        assertTrue(ActivityType.RUN.hasDistance)
        assertTrue(ActivityType.HIKE.hasDistance)
        assertTrue(ActivityType.STAIRS.hasDistance)
        // A pedometer still cannot measure a bicycle. Cycling claims a distance now only
        // because the rider can type one in; with nothing typed it shows none, which the
        // test below checks.
        assertTrue(ActivityType.CYCLE.hasDistance)
        assertFalse(ActivityType.CYCLE.countsSteps)
        assertEquals(0, Walking.summarise(0, 3_600_000L, activity = ActivityType.CYCLE).metres)
    }

    @Test
    fun `a cycle ride records time and energy but no steps or distance`() {
        val result = Walking.summarise(
            steps = 900,            // whatever the pedometer thought it saw in a pocket
            durationMs = 30 * 60_000L,
            heightCm = 170,
            weightKg = 70f,
            activity = ActivityType.CYCLE,
        )
        assertEquals(0, result.steps)
        assertEquals(0, result.metres)
        assertNotNull(result.kilocalories)
        assertTrue(result.kilocalories!! > 0)
    }

    @Test
    fun `energy for a time-only activity uses its own effort level`() {
        // 70 kg cycling for an hour at 6.8 METs = about 476 kcal.
        val result = Walking.summarise(
            steps = 0,
            durationMs = 3_600_000L,
            weightKg = 70f,
            activity = ActivityType.CYCLE,
        )
        assertEquals(476, result.kilocalories!!.toInt())
    }

    @Test
    fun `a ride with no distance is counted as gentler than climbing stairs`() {
        // Yoga used to stand here. It and the other stopwatch-only activities were removed,
        // so the comparison is now between the two kinds of figure the app still produces:
        // an activity's fixed estimate, and one measured from steps.
        val ride = Walking.summarise(0, 3_600_000L, weightKg = 70f, activity = ActivityType.CYCLE)
        val stairs = Walking.summarise(6000, 3_600_000L, weightKg = 70f, heightCm = 170, activity = ActivityType.STAIRS)
        assertTrue(ride.kilocalories!! < stairs.kilocalories!!)
    }

    @Test
    fun `no weight still means no calorie figure, whatever the activity`() {
        ActivityType.entries.forEach {
            val result = Walking.summarise(100, 600_000L, heightCm = 170, weightKg = null, activity = it)
            assertNull("$it invented a calorie figure", result.kilocalories)
        }
    }

    @Test
    fun `walking and running still use their measured speed`() {
        // Null fixedMet is what makes the speed-based ladder apply.
        assertNull(ActivityType.WALK.fixedMet)
        assertNull(ActivityType.RUN.fixedMet)
        assertNotNull(ActivityType.HIKE.fixedMet)
    }

    @Test
    fun `the two groups together are every activity`() {
        assertEquals(
            ActivityType.entries.toSet(),
            (ActivityType.STEP_BASED + ActivityType.TIME_ONLY).toSet(),
        )
        assertTrue((ActivityType.STEP_BASED intersect ActivityType.TIME_ONLY.toSet()).isEmpty())
    }

    // ----- All-day counting -------------------------------------------------------------------

    @Test
    fun `the first ever reading adds nothing`() {
        // The phone's total may hold days of walking done before the app was installed.
        // Crediting that to today would be a lie on the very first screen.
        assertEquals(0L, DaySteps.delta(rawNow = 48_000, rawLast = null))
    }

    @Test
    fun `an ordinary reading adds the difference`() {
        assertEquals(350L, DaySteps.delta(rawNow = 12_350, rawLast = 12_000))
        assertEquals(0L, DaySteps.delta(rawNow = 12_000, rawLast = 12_000))
    }

    @Test
    fun `after a restart the counter begins again and is not treated as a huge loss`() {
        // The phone restarted: its total went back to near zero. Without this the day would
        // go backwards, or the app would try to add a negative number of steps.
        assertEquals(120L, DaySteps.delta(rawNow = 120, rawLast = 48_000))
        assertTrue(DaySteps.delta(rawNow = 120, rawLast = 48_000) >= 0)
    }

    @Test
    fun `a day is built up from many readings`() {
        // Sampling twice or ten times a day reaches the same total: that is what makes it
        // safe to read on every app open as well as on the alarm.
        var last: Long? = null
        var total = 0L
        listOf(5_000L, 5_000L, 5_600L, 7_100L, 7_100L, 9_000L).forEach { raw ->
            total += DaySteps.delta(raw, last)
            last = raw
        }
        // First reading contributes nothing; the rest add 4,000.
        assertEquals(4_000L, total)
    }

    @Test
    fun `distance for a day of steps follows the same stride rules as a walk`() {
        val metres = DaySteps.metres(steps = 1_000, heightCm = 170)
        val walk = Walking.summarise(steps = 1_000, durationMs = 12 * 60_000L, heightCm = 170)
        // The walk's cadence puts it in the same gait, so the two should agree closely.
        assertEquals(walk.metres.toFloat(), metres.toFloat(), 5f)
    }

    @Test
    fun `a nonsense reading is ignored rather than trusted`() {
        assertEquals(0L, DaySteps.delta(rawNow = -5, rawLast = 100))
    }
}
