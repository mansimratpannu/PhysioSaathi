package com.physiosaathi.domain

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportBuilderTest {
    private val today = 20_100L
    private val from = today - 6          // a 7-day report

    private val squats = PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 2, startDay = today - 30)
    private val arm = PlanExerciseEntity(id = 2, exerciseId = "shoulder_abduction", side = Side.LEFT, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 2)
    private val calcium = MedicineEntity(id = 5, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today - 30)

    private fun session(day: Long, exerciseId: String = "mini_squat", side: Side = Side.EITHER, reps: Int = 10, warn: Int = 0,
                        warnings: Map<String, Int> = emptyMap(), pain: Boolean = false, at: Long = day * 86_400_000L) =
        SessionEntity(planExerciseId = 1, exerciseId = exerciseId, side = side, day = day, startedAtMillis = at, durationMs = 60_000,
            targetReps = 10, reps = reps, repsWithWarning = warn, warningCounts = warnings, stoppedForPain = pain)

    private fun build(sessions: List<SessionEntity> = emptyList(), doses: List<DoseLogEntity> = emptyList(), exercises: List<PlanExerciseEntity> = listOf(squats, arm)) =
        ReportBuilder.build("Asha", "Dr Singh", from, today, today, exercises, sessions, listOf(calcium), doses, currentStreak = 3)

    @Test fun `planned sessions follow times per day and start date`() {
        val r = build()
        assertEquals(14, r.exercises.first { it.exerciseId == "mini_squat" }.sessionsPlanned)        // 7 days x 2
        assertEquals(3, r.exercises.first { it.exerciseId == "shoulder_abduction" }.sessionsPlanned) // started 2 days ago: 3 days x 1
    }

    @Test fun `done, reps and warnings are added up`() {
        val r = build(listOf(
            session(today - 1, warn = 2, warnings = mapOf("lean_forward" to 2)),
            session(today - 1, warn = 4, warnings = mapOf("knee_forward" to 4)),
            session(today, reps = 4, warn = 1, warnings = mapOf("lean_forward" to 1), pain = true),
        ))
        val row = r.exercises.first { it.exerciseId == "mini_squat" }
        assertEquals(2, row.sessionsDone)      // the pain-stopped session is not "done"
        assertEquals(24, row.totalReps)        // but its reps still count
        assertEquals(7, row.repsWithWarning)
        assertEquals("knee_forward", row.mostCommonWarning) // knee 4 vs lean 2+1=3
    }

    @Test fun `sessions outside the date range are ignored`() {
        val r = build(listOf(session(from - 1), session(today + 1)))
        assertEquals(0, r.exercises.first { it.exerciseId == "mini_squat" }.totalReps)
    }

    @Test fun `no warnings gives no most common warning`() =
        assertNull(build(listOf(session(today))).exercises.first().mostCommonWarning)

    @Test fun `practice sessions of exercises not in the plan are listed with 0 planned`() {
        val r = build(listOf(session(today, exerciseId = "hip_abduction", side = Side.RIGHT)))
        val hip = r.exercises.first { it.exerciseId == "hip_abduction" }
        assertEquals(0, hip.sessionsPlanned)
        assertEquals(1, hip.sessionsDone)
    }

    @Test fun `medicine doses taken vs scheduled`() {
        val doses = listOf(today - 3, today - 1, today).map { DoseLogEntity(medicineId = 5, day = it, timeOfDay = 480, takenAtMillis = 0) }
        val med = build(doses = doses).medicines.single()
        assertEquals(3, med.taken)
        assertEquals(7, med.scheduled)
    }

    @Test fun `an edited medicine is still one row`() {
        val old = calcium.copy(endDay = today - 3)
        val new = calcium.copy(id = 6, timesOfDay = listOf(480, 1200), startDay = today - 2)
        val r = ReportBuilder.build("A", "B", from, today, today, emptyList(), emptyList(), listOf(old, new), emptyList(), 0)
        assertEquals(1, r.medicines.size)
        assertEquals(4 + 3 * 2, r.medicines.single().scheduled)
    }

    @Test fun `pain stops are listed in time order`() {
        val r = build(listOf(
            session(today, pain = true, at = 2_000),
            session(today - 2, exerciseId = "shoulder_abduction", side = Side.LEFT, pain = true, at = 1_000),
            session(today - 1),
        ))
        assertEquals(listOf("shoulder_abduction", "mini_squat"), r.painStops.map { it.exerciseId })
    }

    @Test fun `days are told apart as all done, some done and nothing done`() {
        // Nothing done at all: 6 past days missed (today is not over yet).
        assertEquals(DayTally(complete = 0, partial = 0, missed = 6), build().days)

        val dose = { day: Long -> DoseLogEntity(medicineId = 5, day = day, timeOfDay = 480, takenAtMillis = 0) }
        val r = build(
            // Three days ago everything (2 squats and the tablet), two days ago one squat of two.
            sessions = listOf(session(today - 3), session(today - 3), session(today - 2)),
            doses = listOf(dose(today - 3)),
            exercises = listOf(squats),
        )
        assertEquals(DayTally(complete = 1, partial = 1, missed = 4), r.days)
    }

    @Test fun `today counts as a day done as soon as it is, and never as missed`() {
        val r = build(
            sessions = listOf(session(today), session(today)),
            doses = listOf(DoseLogEntity(medicineId = 5, day = today, timeOfDay = 480, takenAtMillis = 0)),
            exercises = listOf(squats),
        )
        assertEquals(DayTally(complete = 1, partial = 0, missed = 6), r.days)
    }

    @Test fun `the totals add up the plan, and extra sessions do not cover another exercise`() {
        val r = build(
            sessions = List(5) { session(today, exerciseId = "shoulder_abduction", side = Side.LEFT) } + session(today - 1),
            doses = listOf(DoseLogEntity(medicineId = 5, day = today, timeOfDay = 480, takenAtMillis = 0)),
        )
        assertEquals(DoneOf(done = 3 + 1, planned = 14 + 3), r.sessions)   // 5 arm raises for the 3 asked count as 3
        assertEquals(DoneOf(done = 1, planned = 7), r.doses)
    }

    @Test fun `with no exercise done, pain is unknown rather than none`() {
        assertNull(build().painStopCount)
        assertEquals(0, build(listOf(session(today))).painStopCount)
        assertEquals(1, build(listOf(session(today, pain = true))).painStopCount)
    }

    private fun bare(stepsByDay: Map<Long, Int> = emptyMap(), exercises: List<PlanExerciseEntity> = emptyList()) =
        ReportBuilder.build("A", "B", from, today, today, exercises, emptyList(), emptyList(), emptyList(), 0, stepsByDay = stepsByDay)

    @Test fun `only a period with no plan and no record is empty`() {
        assertTrue(bare().isEmpty)
        assertNull(bare().sessions)
        assertNull(bare().doses)
        assertFalse("steps are something to send", bare(stepsByDay = mapOf(today to 900)).isEmpty)
        assertFalse("a plan nobody did is news for the doctor", bare(exercises = listOf(squats)).isEmpty)
    }

    @Test fun `the periods offered start with the one the report opens on`() {
        fun offered(lastVisit: Long?, vararg plan: Long) = ReportBuilder.periodChoices(today, lastVisit, plan.toList())
        val week = PeriodChoice(ReportPeriod.WEEK, today - 6)
        val month = PeriodChoice(ReportPeriod.MONTH, today - 29)

        assertEquals(listOf(PeriodChoice(ReportPeriod.SINCE_VISIT, today - 20), week, month), offered(today - 20, today - 50))
        assertEquals(listOf(PeriodChoice(ReportPeriod.SINCE_PLAN, today - 50), week, month), offered(null, today - 50))
        assertEquals("a long plan is cut at 90 days, and not called the whole plan",
            listOf(week, month, PeriodChoice(ReportPeriod.QUARTER, today - 89)), offered(null, today - 400))
        assertEquals("nothing to go by", listOf(week, month), offered(null))
        assertEquals("a plan that starts tomorrow is not a start", listOf(week, month), offered(null, today + 1))
    }

    @Test fun `future part of the range is ignored`() {
        val r = ReportBuilder.build("A", "B", from, today + 10, today, listOf(squats), emptyList(), emptyList(), emptyList(), 0)
        assertEquals(14, r.exercises.single().sessionsPlanned)
    }

    @Test fun `default start uses last visit, else plan start, else a week`() {
        assertEquals(today - 20, ReportBuilder.defaultFromDay(today, today - 20, listOf(today - 50)))
        assertEquals(today - 50, ReportBuilder.defaultFromDay(today, null, listOf(today - 50, today - 10)))
        assertEquals(today - 89, ReportBuilder.defaultFromDay(today, null, listOf(today - 400)))
        assertEquals(today - 6, ReportBuilder.defaultFromDay(today, null, emptyList()))
    }

    // ---------- Range of motion and pain ----------

    @Test fun `best angle takes the deepest bend of the period`() {
        val r = build(listOf(
            session(today - 2).copy(bestAngle = 132f),
            session(today - 1).copy(bestAngle = 119f),
            session(today).copy(bestAngle = 140f),
        ))
        assertEquals(119f, r.exercises.first { it.exerciseId == "mini_squat" }.bestAngle!!, 0.01f)
    }

    @Test fun `best angle takes the highest raise for a raising exercise`() {
        val r = build(listOf(
            session(today - 1, exerciseId = "shoulder_abduction", side = Side.LEFT).copy(bestAngle = 72f),
            session(today, exerciseId = "shoulder_abduction", side = Side.LEFT).copy(bestAngle = 95f),
        ))
        assertEquals(95f, r.exercises.first { it.exerciseId == "shoulder_abduction" }.bestAngle!!, 0.01f)
    }

    @Test fun `best angle is null when no session recorded one`() {
        val r = build(listOf(session(today)))
        assertNull(r.exercises.first { it.exerciseId == "mini_squat" }.bestAngle)
    }

    @Test fun `reported pain is counted by level, unanswered sessions ignored`() {
        val r = build(listOf(
            session(today - 1).copy(painLevel = 0),
            session(today - 1).copy(painLevel = 2),
            session(today).copy(painLevel = 0),
            session(today),
        ))
        assertEquals(mapOf(0 to 2, 2 to 1), r.painCounts)
    }

    // ---------- The range-of-motion lines drawn at the foot of the report ----------

    @Test fun `the report carries a line of how far the joint moved`() {
        val r = build(
            listOf(
                session(today - 4).copy(bestAngle = 152f),
                session(today - 1).copy(bestAngle = 131f),
            ),
        )
        val trend = r.romTrends.single()
        assertEquals("mini_squat", trend.exerciseId)
        assertEquals(listOf(today - 4, today - 1), trend.points.map { it.day })
        assertEquals(21f, trend.improvement, 0.01f)
    }

    @Test fun `the line only covers the report's own period`() {
        val r = build(
            listOf(
                session(from - 3).copy(bestAngle = 170f),   // before the period
                session(today - 1).copy(bestAngle = 130f),
            ),
        )
        assertEquals(listOf(today - 1), r.romTrends.single().points.map { it.day })
    }

    @Test fun `sessions that never measured an angle leave no line`() {
        val r = build(listOf(session(today - 1)))
        assertEquals(emptyList<RomTrend>(), r.romTrends)
    }

    private fun steps(vararg byDay: Pair<Long, Int>) = ReportBuilder.build(
        "A", "B", from, today, today, emptyList(), emptyList(), emptyList(), emptyList(), 0,
        stepsByDay = mapOf(*byDay),
    ).steps

    @Test fun `steps are totalled, averaged over the days counted, and the highest day named`() {
        val s = steps(today - 4 to 2_000, today - 2 to 5_000, today to 1_000)!!
        assertEquals(8_000, s.total)
        assertEquals(3, s.daysCounted)
        assertEquals(2_666, s.perDay)
        assertEquals(5_000, s.mostInADay)
        assertEquals(today - 2, s.mostOnDay)
    }

    @Test fun `a day with no steps is not averaged in, and other periods are left out`() {
        val s = steps(from - 1 to 9_000, today - 1 to 0, today to 3_000)!!
        assertEquals(3_000, s.total)
        assertEquals(1, s.daysCounted)
        assertEquals(3_000, s.perDay)
    }

    @Test fun `no steps at all says so rather than showing zeros`() {
        assertNull(steps())
        assertNull(steps(today to 0))
    }
}
