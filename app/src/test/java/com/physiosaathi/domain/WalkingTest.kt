package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

/**
 * The walking maths.
 *
 * Every figure the patient sees except the step count and the clock comes out of this file, so
 * it is where the awkward cases belong: no height, no weight, a phone restart mid-walk, a
 * stopwatch that has not started yet.
 */
class WalkingTest {

    // ----- Stride -----

    @Test
    fun `a measured stride beats everything else`() {
        val stride = Walking.stride(heightCm = 170, gait = Gait.WALK, measuredStrideCm = 78f)
        assertEquals(StrideSource.MEASURED, stride.source)
        assertEquals(78f, stride.centimetres, 0.01f)
    }

    @Test
    fun `an impossible measured stride is ignored, not used`() {
        // 5 cm is a typing slip, not a step. We fall back rather than report a 50 m walk as 3 m.
        val stride = Walking.stride(heightCm = 170, gait = Gait.WALK, measuredStrideCm = 5f)
        assertEquals(StrideSource.HEIGHT, stride.source)
    }

    @Test
    fun `stride comes from height when there is no measurement`() {
        val stride = Walking.stride(heightCm = 170, gait = Gait.WALK)
        assertEquals(StrideSource.HEIGHT, stride.source)
        assertEquals(70.4f, stride.centimetres, 0.5f)
    }

    @Test
    fun `a taller patient is given a longer step`() {
        val short = Walking.stride(150, Gait.WALK).centimetres
        val tall = Walking.stride(190, Gait.WALK).centimetres
        assertTrue("a 190 cm patient should not be credited with a 150 cm patient's step", tall > short)
    }

    @Test
    fun `running reaches further than walking`() {
        assertTrue(Walking.stride(170, Gait.RUN).centimetres > Walking.stride(170, Gait.WALK).centimetres)
    }

    @Test
    fun `with no height we say the stride is only an average`() {
        val stride = Walking.stride(heightCm = null, gait = Gait.WALK)
        assertEquals(StrideSource.AVERAGE, stride.source)
        assertTrue(stride.centimetres > 0f)
    }

    @Test
    fun `an impossible height is treated as no height at all`() {
        assertEquals(StrideSource.AVERAGE, Walking.stride(heightCm = 5, gait = Gait.WALK).source)
        assertEquals(StrideSource.AVERAGE, Walking.stride(heightCm = 400, gait = Gait.WALK).source)
    }

    // ----- Walking or running -----

    @Test
    fun `a stroll is walking and a jog is running`() {
        assertEquals(Gait.WALK, Walking.gaitFrom(cadenceSpm = 95f))
        assertEquals(Gait.RUN, Walking.gaitFrom(cadenceSpm = 165f))
    }

    @Test
    fun `gait is decided before the stride, so the two cannot disagree`() {
        // A run and a walk over the same minute get different strides, which is the whole point
        // of deciding the gait from cadence first.
        val walk = Walking.summarise(steps = 100, durationMs = 60_000, heightCm = 170)
        val run = Walking.summarise(steps = 170, durationMs = 60_000, heightCm = 170)
        assertEquals(Gait.WALK, walk.gait)
        assertEquals(Gait.RUN, run.gait)
        assertTrue(run.stride.centimetres > walk.stride.centimetres)
    }

    // ----- Distance, calories, pace -----

    @Test
    fun `a thousand steps at a 70 cm stride is seven hundred metres`() {
        val result = Walking.summarise(steps = 1_000, durationMs = 600_000, measuredStrideCm = 70f)
        assertEquals(700, result.metres)
        assertEquals(0.7f, result.kilometres, 0.001f)
    }

    @Test
    fun `calories need a weight, and say nothing without one`() {
        val withWeight = Walking.summarise(steps = 2_000, durationMs = 1_200_000, heightCm = 170, weightKg = 70f)
        val without = Walking.summarise(steps = 2_000, durationMs = 1_200_000, heightCm = 170)
        assertNotNull(withWeight.kilocalories)
        assertTrue(withWeight.kilocalories!! > 0)
        assertNull("with no weight we must not invent a calorie figure", without.kilocalories)
    }

    @Test
    fun `a heavier patient burns more over the same walk`() {
        val light = Walking.summarise(3_000, 1_800_000, 170, 55f).kilocalories!!
        val heavy = Walking.summarise(3_000, 1_800_000, 170, 95f).kilocalories!!
        assertTrue(heavy > light)
    }

    @Test
    fun `an impossible weight gives no estimate rather than a wrong one`() {
        assertNull(Walking.kilocalories(speedKmh = 5f, weightKg = 2f, durationMs = 600_000))
        assertNull(Walking.kilocalories(speedKmh = 5f, weightKg = 500f, durationMs = 600_000))
    }

    @Test
    fun `half an hour at four kilometres an hour is a believable number of calories`() {
        // 3 METs x 70 kg x 0.5 h = 105 kcal. If this ever drifts far from that, the bands moved.
        val kcal = Walking.kilocalories(speedKmh = 4.5f, weightKg = 70f, durationMs = 1_800_000)
        assertNotNull(kcal)
        assertTrue("expected roughly 100 kcal, got $kcal", kcal!! in 90..120)
    }

    @Test
    fun `effort rises with speed and never falls`() {
        var previous = 0f
        for (speed in listOf(0.5f, 2f, 3.5f, 4.5f, 5f, 6f, 7f, 9f, 10f, 14f)) {
            val met = Walking.met(speed)
            assertTrue("MET went down between $previous and $speed", met >= previous)
            previous = met
        }
    }

    @Test
    fun `pace is withheld over a distance too short to mean anything`() {
        val tiny = Walking.summarise(steps = 20, durationMs = 20_000, measuredStrideCm = 70f)
        assertNull(tiny.paceMinPerKm)
        val real = Walking.summarise(steps = 1_500, durationMs = 900_000, measuredStrideCm = 70f)
        assertNotNull(real.paceMinPerKm)
    }

    @Test
    fun `a kilometre in ten minutes is a ten minute pace`() {
        val result = Walking.summarise(steps = 1_000, durationMs = 600_000, measuredStrideCm = 100f)
        assertEquals(1_000, result.metres)
        assertEquals(10f, result.paceMinPerKm!!, 0.05f)
    }

    // ----- Nothing has happened yet -----

    @Test
    fun `a walk that has not started does not divide by zero`() {
        val result = Walking.summarise(steps = 0, durationMs = 0)
        assertEquals(0, result.steps)
        assertEquals(0, result.metres)
        assertEquals(0f, result.cadenceSpm, 0.001f)
        assertEquals(0f, result.speedKmh, 0.001f)
        assertNull(result.paceMinPerKm)
        assertEquals(Gait.WALK, result.gait)
    }

    @Test
    fun `negative input cannot produce a negative walk`() {
        val result = Walking.summarise(steps = -50, durationMs = -1_000)
        assertEquals(0, result.steps)
        assertEquals(0, result.metres)
        assertTrue(result.durationMs >= 0L)
    }

    // ----- The step counter -----

    @Test
    fun `a walk starts at zero, not at this morning's step count`() {
        val tally = StepTally()
        assertEquals(0, tally.update(8_432))   // the phone had been counting all day
        assertEquals(18, tally.update(8_450))
    }

    @Test
    fun `steps add up as the readings come in`() {
        val tally = StepTally()
        tally.update(1_000)
        assertEquals(10, tally.update(1_010))
        assertEquals(60, tally.update(1_060))
        assertEquals(300, tally.update(1_300))
    }

    @Test
    fun `a phone restart mid-walk keeps the steps already counted`() {
        val tally = StepTally()
        tally.update(5_000)
        assertEquals(200, tally.update(5_200))
        // The phone restarts: the counter begins again from nothing.
        assertEquals(200, tally.update(0))
        assertEquals(230, tally.update(30))
        assertTrue("a restart must never produce a negative count", tally.steps >= 0)
    }

    @Test
    fun `a repeated reading does not count the same steps twice`() {
        val tally = StepTally()
        tally.update(100)
        assertEquals(50, tally.update(150))
        assertEquals(50, tally.update(150))
        assertEquals(50, tally.update(150))
    }

    @Test
    fun `reset starts the next walk from scratch`() {
        val tally = StepTally()
        tally.update(100)
        tally.update(400)
        assertEquals(300, tally.steps)
        tally.reset()
        assertEquals(0, tally.steps)
        assertEquals(0, tally.update(900))
        assertEquals(10, tally.update(910))
    }

    // ----- Adding walks up -----

    private fun walk(day: Long, steps: Int, metres: Int, kcal: Int?, ms: Long = 600_000) =
        object : WalkStats {
            override val day = day
            override val steps = steps
            override val metres = metres
            override val kilocalories = kcal
            override val durationMs = ms
        }

    @Test
    fun `no walks is empty rather than a row of zeroes`() {
        assertTrue(Walks.total(emptyList()).isEmpty)
        assertNull(Walks.total(emptyList()).kilocalories)
    }

    @Test
    fun `a day's walks add up`() {
        val totals = Walks.total(listOf(walk(10, 1_000, 700, 40), walk(10, 2_000, 1_400, 80)))
        assertEquals(2, totals.walks)
        assertEquals(3_000, totals.steps)
        assertEquals(2_100, totals.metres)
        assertEquals(120, totals.kilocalories)
    }

    @Test
    fun `walks with no calorie estimate still contribute their steps`() {
        val totals = Walks.total(listOf(walk(10, 1_000, 700, 40), walk(10, 1_000, 700, null)))
        assertEquals(2_000, totals.steps)
        assertEquals(40, totals.kilocalories)
    }

    @Test
    fun `a set with no calorie estimates at all reports none`() {
        assertNull(Walks.total(listOf(walk(10, 1_000, 700, null))).kilocalories)
    }

    @Test
    fun `the goal bar is never over full and never negative`() {
        val totals = Walks.total(listOf(walk(10, 9_000, 6_300, 300)))
        assertEquals(1f, totals.goalFraction(3_000), 0.001f)
        assertTrue(totals.goalMet(3_000))
        assertEquals(0f, totals.goalFraction(0), 0.001f)
        assertTrue("a goal of zero is not an achievement", !totals.goalMet(0))
    }

    // ----- Weekly bars -----

    @Test
    fun `weeks line up with the exercise chart's weeks`() {
        val monday = java.time.LocalDate.of(2025, 1, 6).toEpochDay()
        val weeks = Trends.stepWeeks(monday, monday + 13, emptyList(), DayOfWeek.MONDAY)
        assertEquals(2, weeks.size)
        assertEquals(monday, weeks[0].startDay)
        assertEquals(monday + 7, weeks[1].startDay)
    }

    @Test
    fun `each week counts only its own walks`() {
        val monday = java.time.LocalDate.of(2025, 1, 6).toEpochDay()
        val weeks = Trends.stepWeeks(
            monday, monday + 13,
            listOf(walk(monday + 1, 2_000, 1_400, 80), walk(monday + 9, 5_000, 3_500, 200)),
            DayOfWeek.MONDAY,
        )
        assertEquals(2_000, weeks[0].steps)
        assertEquals(5_000, weeks[1].steps)
        assertEquals(1_400, weeks[0].metres)
    }

    @Test
    fun `a part week is judged against the days it actually had`() {
        // Three days of a week, with a 1000-step daily goal, is a 3000-step week and not 7000:
        // the first week of a report must not look like a failure for being short.
        val monday = java.time.LocalDate.of(2025, 1, 6).toEpochDay()
        val weeks = Trends.stepWeeks(monday, monday + 2, emptyList(), DayOfWeek.MONDAY, dailyGoal = 1_000)
        assertEquals(1, weeks.size)
        assertEquals(3_000, weeks[0].goalForWeek)
    }

    @Test
    fun `a backwards range gives no weeks rather than looping forever`() {
        assertTrue(Trends.stepWeeks(100, 50, emptyList(), DayOfWeek.MONDAY).isEmpty())
    }

    @Test
    fun `with no goal set a week claims nothing about success`() {
        val monday = java.time.LocalDate.of(2025, 1, 6).toEpochDay()
        val weeks = Trends.stepWeeks(monday, monday + 6, listOf(walk(monday, 500, 350, 20)), DayOfWeek.MONDAY)
        assertEquals(0f, weeks[0].fraction, 0.001f)
        assertTrue(!weeks[0].complete)
    }
}
