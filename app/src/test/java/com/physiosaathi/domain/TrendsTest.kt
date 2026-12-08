package com.physiosaathi.domain

import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.RepDirection
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class TrendsTest {

    /** A Monday, so the week-boundary tests read clearly. */
    private val monday = LocalDate.of(2026, 11, 2).toEpochDay()

    private fun session(
        day: Long,
        exerciseId: String = "mini_squat",
        side: Side = Side.EITHER,
        bestAngle: Float? = 130f,
        pain: Int? = null,
        reps: Int = 20,
        stoppedForPain: Boolean = false,
    ) = SessionEntity(
        planExerciseId = 1, exerciseId = exerciseId, side = side, day = day, startedAtMillis = 0,
        durationMs = 60_000, targetReps = 20, reps = reps, repsWithWarning = 0,
        warningCounts = emptyMap(), stoppedForPain = stoppedForPain, bestAngle = bestAngle, painLevel = pain,
    )

    private val squats = PlanExerciseEntity(
        id = 1, exerciseId = "mini_squat", side = Side.EITHER,
        sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = monday,
    )

    // ---------- Range of motion ----------

    @Test fun `one point per day, oldest first`() {
        val trend = Trends.rom(listOf(session(monday + 2), session(monday), session(monday + 1))).single()
        assertEquals(listOf(monday, monday + 1, monday + 2), trend.points.map { it.day })
    }

    @Test fun `for a bending exercise the deepest bend of the day is the day's point`() {
        val trend = Trends.rom(listOf(session(monday, bestAngle = 140f), session(monday, bestAngle = 122f))).single()
        assertEquals(1, trend.points.size)
        assertEquals(122f, trend.points.single().angle, 0.01f)
    }

    @Test fun `for a raising exercise the highest raise of the day is the day's point`() {
        val sessions = listOf(
            session(monday, exerciseId = "shoulder_abduction", bestAngle = 70f),
            session(monday, exerciseId = "shoulder_abduction", bestAngle = 95f),
        )
        val trend = Trends.rom(sessions).single()
        assertEquals(RepDirection.INCREASE, trend.direction)
        assertEquals(95f, trend.points.single().angle, 0.01f)
    }

    @Test fun `the two sides of the body are two separate lines`() {
        val trends = Trends.rom(
            listOf(
                session(monday, exerciseId = "seated_knee_extension", side = Side.LEFT, bestAngle = 150f),
                session(monday, exerciseId = "seated_knee_extension", side = Side.RIGHT, bestAngle = 120f),
            ),
        )
        assertEquals(2, trends.size)
        assertEquals(setOf(Side.LEFT, Side.RIGHT), trends.map { it.side }.toSet())
    }

    @Test fun `sessions with no measured angle are left out`() {
        assertTrue(Trends.rom(listOf(session(monday, bestAngle = null))).isEmpty())
    }

    @Test fun `an exercise the app no longer has is left out instead of crashing`() {
        assertTrue(Trends.rom(listOf(session(monday, exerciseId = "removed_exercise"))).isEmpty())
    }

    @Test fun `the worst pain of the day is kept, not an average`() {
        val trend = Trends.rom(
            listOf(session(monday, pain = 0), session(monday, pain = 2), session(monday, pain = null)),
        ).single()
        assertEquals(2, trend.points.single().painLevel)
    }

    @Test fun `bending further than at the start counts as improvement`() {
        val trend = Trends.rom(
            listOf(session(monday, bestAngle = 150f), session(monday + 7, bestAngle = 118f)),
        ).single()
        assertEquals(150f, trend.first, 0.01f)
        assertEquals(118f, trend.best, 0.01f)
        assertEquals(32f, trend.improvement, 0.01f)
    }

    @Test fun `raising higher than at the start counts as improvement`() {
        val trend = Trends.rom(
            listOf(
                session(monday, exerciseId = "shoulder_abduction", bestAngle = 55f),
                session(monday + 7, exerciseId = "shoulder_abduction", bestAngle = 88f),
            ),
        ).single()
        assertEquals(33f, trend.improvement, 0.01f)
    }

    @Test fun `going backwards is reported as a loss, not hidden`() {
        // A knee that bent to 120 in week one and only 160 now: the patient needs to know.
        val trend = Trends.rom(
            listOf(session(monday, bestAngle = 120f), session(monday + 7, bestAngle = 160f)),
        ).single()
        assertEquals(120f, trend.best, 0.01f)
        assertEquals(160f, trend.latest, 0.01f)
        assertEquals(0f, trend.improvement, 0.01f)   // never bettered the first day
    }

    @Test fun `better is always higher up the chart, whichever way the joint moves`() {
        val bending = Trends.rom(
            listOf(session(monday, bestAngle = 155f), session(monday + 1, bestAngle = 120f)),
        ).single()
        // 120 is a deeper bend than 155, so it must be drawn higher.
        assertTrue(bending.heightOf(120f) > bending.heightOf(155f))

        val raising = Trends.rom(
            listOf(
                session(monday, exerciseId = "shoulder_abduction", bestAngle = 40f),
                session(monday + 1, exerciseId = "shoulder_abduction", bestAngle = 90f),
            ),
        ).single()
        assertTrue(raising.heightOf(90f) > raising.heightOf(40f))
    }

    @Test fun `every drawn value stays inside the chart, target line included`() {
        val trend = Trends.rom(
            listOf(session(monday, bestAngle = 158f), session(monday + 1, bestAngle = 100f)),
        ).single()
        (trend.points.map { it.angle } + trend.targetAngle).forEach {
            assertTrue("$it fell outside the chart", trend.heightOf(it) in 0.02f..0.98f)
        }
    }

    @Test fun `a single session still gives a usable chart range`() {
        val trend = Trends.rom(listOf(session(monday, bestAngle = 140f))).single()
        assertEquals(1, trend.points.size)
        assertTrue(trend.range.endInclusive > trend.range.start)
        assertEquals(0f, trend.improvement, 0.01f)
    }

    @Test fun `reaching the prescribed angle is recorded`() {
        // The mini squat counts a rep at 140 degrees or less.
        assertFalse(Trends.rom(listOf(session(monday, bestAngle = 148f))).single().reachedTarget)
        assertTrue(Trends.rom(listOf(session(monday, bestAngle = 133f))).single().reachedTarget)
    }

    @Test fun `the most measured exercise comes first`() {
        val trends = Trends.rom(
            listOf(
                session(monday, exerciseId = "shoulder_abduction", bestAngle = 80f),
                session(monday, bestAngle = 130f),
                session(monday + 1, bestAngle = 128f),
            ),
        )
        assertEquals("mini_squat", trends.first().exerciseId)
    }

    // ---------- Weekly adherence ----------

    @Test fun `a full week of two sessions a day is complete`() {
        val sessions = (0..6).flatMap { d -> listOf(session(monday + d), session(monday + d)) }
        val bar = Trends.weeks(monday, monday + 6, listOf(squats), sessions, DayOfWeek.MONDAY).single()
        assertEquals(14, bar.planned)
        assertEquals(14, bar.done)
        assertTrue(bar.complete)
        assertEquals(1f, bar.fraction, 0.001f)
    }

    @Test fun `extra sessions on one day do not cover a missed day`() {
        val sessions = List(6) { session(monday) }      // six on Monday, none after
        val bar = Trends.weeks(monday, monday + 6, listOf(squats), sessions, DayOfWeek.MONDAY).single()
        assertEquals(2, bar.done)
        assertFalse(bar.complete)
    }

    @Test fun `weeks are split on the chosen first day of the week`() {
        val bars = Trends.weeks(monday, monday + 13, listOf(squats), emptyList(), DayOfWeek.MONDAY)
        assertEquals(2, bars.size)
        assertEquals(listOf(monday, monday + 7), bars.map { it.startDay })
        assertEquals(14, bars[0].planned)
    }

    @Test fun `a week starting on Sunday puts Monday in the week before`() {
        val bars = Trends.weeks(monday, monday + 6, listOf(squats), emptyList(), DayOfWeek.SUNDAY)
        // The Monday we start from belongs to the Sunday-week that began the day before.
        assertEquals(monday - 1, bars.first().startDay)
    }

    @Test fun `days outside the loaded period are not counted as missed`() {
        // Asked for Wednesday onwards: Monday and Tuesday of that week must not appear as planned.
        val wednesday = monday + 2
        val bar = Trends.weeks(wednesday, monday + 6, listOf(squats), emptyList(), DayOfWeek.MONDAY).single()
        assertEquals(monday, bar.startDay)
        assertEquals(10, bar.planned)      // Wednesday to Sunday, 5 days x 2
    }

    @Test fun `a week before the plan existed has nothing planned`() {
        val later = PlanExerciseEntity(
            id = 2, exerciseId = "mini_squat", side = Side.EITHER,
            sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = monday + 7,
        )
        val bars = Trends.weeks(monday, monday + 13, listOf(later), emptyList(), DayOfWeek.MONDAY)
        assertEquals(0, bars[0].planned)
        assertFalse(bars[0].complete)
        assertEquals(0f, bars[0].fraction, 0.001f)
        assertEquals(7, bars[1].planned)
    }

    @Test fun `an ended plan item stops counting`() {
        val stopped = squats.copy(endDay = monday + 2)
        val bar = Trends.weeks(monday, monday + 6, listOf(stopped), emptyList(), DayOfWeek.MONDAY).single()
        assertEquals(6, bar.planned)       // Monday to Wednesday only
    }

    @Test fun `an empty period gives no bars`() {
        assertTrue(Trends.weeks(monday, monday - 1, listOf(squats), emptyList(), DayOfWeek.MONDAY).isEmpty())
    }

    @Test fun `start of week`() {
        assertEquals(monday, Trends.startOfWeek(monday, DayOfWeek.MONDAY))
        assertEquals(monday, Trends.startOfWeek(monday + 6, DayOfWeek.MONDAY))
        assertEquals(monday + 7, Trends.startOfWeek(monday + 7, DayOfWeek.MONDAY))
    }
}
