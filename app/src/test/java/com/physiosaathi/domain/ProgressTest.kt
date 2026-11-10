package com.physiosaathi.domain

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressTest {
    private val day = 20_000L   // any epoch day

    private val squats = PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.EITHER, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = day - 30)
    private val pill = MedicineEntity(id = 7, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480, 1200), startDay = day - 30)

    private fun session(d: Long, reps: Int = 20, pain: Boolean = false, exerciseId: String = "mini_squat", side: Side = Side.EITHER) =
        SessionEntity(planExerciseId = 1, exerciseId = exerciseId, side = side, day = d, startedAtMillis = 0, durationMs = 60_000,
            targetReps = 20, reps = reps, repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = pain)

    private fun dose(d: Long, time: Int) = DoseLogEntity(medicineId = 7, day = d, timeOfDay = time, takenAtMillis = 0)

    private fun status(d: Long, sessions: List<SessionEntity>, doses: List<DoseLogEntity>) =
        Progress.dayStatus(d, listOf(squats), sessions, listOf(pill), doses)

    @Test fun `everything done is complete`() {
        val s = status(day, listOf(session(day), session(day)), listOf(dose(day, 480), dose(day, 1200)))
        assertEquals(4, s.planned)
        assertEquals(DayKind.COMPLETE, s.kind)
    }

    @Test fun `a missed medicine dose makes the day partial`() {
        val s = status(day, listOf(session(day), session(day)), listOf(dose(day, 480)))
        assertEquals(DayKind.PARTIAL, s.kind)
    }

    @Test fun `extra sessions do not replace a missed dose`() {
        val s = status(day, List(5) { session(day) }, listOf(dose(day, 480)))
        assertEquals(3, s.done)
        assertEquals(DayKind.PARTIAL, s.kind)
    }

    @Test fun `unfinished and pain-stopped sessions are not done`() {
        val p = Progress.exerciseProgress(day, listOf(squats), listOf(session(day, reps = 12), session(day, pain = true)))
        assertEquals(0, p.single().done)
    }

    @Test fun `session for the other side does not count`() {
        val leftKnee = squats.copy(side = Side.LEFT)
        val p = Progress.exerciseProgress(day, listOf(leftKnee), listOf(session(day, side = Side.RIGHT)))
        assertEquals(0, p.single().done)
    }

    @Test fun `nothing done is missed, nothing planned is neutral`() {
        assertEquals(DayKind.MISSED, status(day, emptyList(), emptyList()).kind)
        val beforePlan = Progress.dayStatus(day - 100, listOf(squats), emptyList(), listOf(pill), emptyList())
        assertEquals(DayKind.NOTHING_PLANNED, beforePlan.kind)
    }

    @Test fun `plan items only count while active`() {
        val ended = squats.copy(endDay = day - 1)
        assertEquals(0, Progress.exerciseProgress(day, listOf(ended), emptyList()).size)
        assertEquals(1, Progress.exerciseProgress(day - 1, listOf(ended), emptyList()).size)
    }

    @Test fun `two identical plan rows share the sessions instead of each taking them all`() {
        // A session records the exercise and the side, not which plan row it belongs to, so one
        // finished session must mark only ONE of two identical rows as done.
        val once = squats.copy(timesPerDay = 1)
        val rows = listOf(once, once.copy(id = 2))

        val afterOne = Progress.exerciseProgress(day, rows, listOf(session(day)))
        assertEquals(listOf(1, 0), afterOne.map { it.done })
        assertEquals(listOf(true, false), afterOne.map { it.finished })
        assertEquals(DayKind.PARTIAL, Progress.dayStatus(day, rows, listOf(session(day)), emptyList(), emptyList()).kind)

        val two = listOf(session(day), session(day))
        assertEquals(listOf(1, 1), Progress.exerciseProgress(day, rows, two).map { it.done })
        assertEquals(DayKind.COMPLETE, Progress.dayStatus(day, rows, two, emptyList(), emptyList()).kind)
    }

    @Test fun `the only row of its kind still keeps the extra sessions`() {
        // Nothing to share with, so it takes everything: dayStatus caps it, reminders subtract it.
        assertEquals(5, Progress.exerciseProgress(day, listOf(squats), List(5) { session(day) }).single().done)
    }

    @Test fun `dose slots are sorted by time and marked`() {
        val slots = Progress.doseSlots(day, listOf(pill), listOf(dose(day, 1200)))
        assertEquals(listOf(480, 1200), slots.map { it.timeOfDay })
        assertEquals(listOf(false, true), slots.map { it.taken })
    }

    // ----- Streak -----

    private fun streakOf(today: Long, complete: Set<Long>, planned: Boolean = true): Int =
        Progress.streak(today) { d -> DayStatus(d, if (planned) 1 else 0, if (d in complete) 1 else 0) }

    @Test fun `streak counts complete days in a row`() =
        assertEquals(3, streakOf(day, setOf(day, day - 1, day - 2, day - 4)))

    @Test fun `unfinished today does not break the streak`() =
        assertEquals(2, streakOf(day, setOf(day - 1, day - 2)))

    @Test fun `missed yesterday ends the streak`() =
        assertEquals(0, streakOf(day, setOf(day - 2, day - 3)))

    @Test fun `no plan means no streak`() =
        assertEquals(0, streakOf(day, setOf(day, day - 1), planned = false))

    @Test fun `missed days ignore today and unplanned days`() {
        val statuses = listOf(
            DayStatus(day - 3, 0, 0),   // nothing planned
            DayStatus(day - 2, 2, 1),   // partial → missed
            DayStatus(day - 1, 2, 2),   // complete
            DayStatus(day, 2, 0),       // today, not over yet
        )
        assertEquals(1, Progress.missedDays(statuses, today = day))
    }
}
