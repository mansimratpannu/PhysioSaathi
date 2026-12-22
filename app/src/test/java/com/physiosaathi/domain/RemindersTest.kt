package com.physiosaathi.domain

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RemindersTest {
    private val date = LocalDate.of(2026, 11, 2)
    private val day = date.toEpochDay()
    private fun at(h: Int, m: Int) = LocalDateTime.of(date, java.time.LocalTime.of(h, m))

    @Test fun `next reminder later today`() =
        assertEquals(ReminderSlot(day, 18 * 60), ReminderPlanner.next(at(10, 0), listOf(9 * 60, 18 * 60)))

    @Test fun `after the last reminder the next one is tomorrow morning`() =
        assertEquals(ReminderSlot(day + 1, 9 * 60), ReminderPlanner.next(at(20, 0), listOf(18 * 60, 9 * 60)))

    @Test fun `a reminder at the current minute is not repeated`() =
        assertEquals(ReminderSlot(day + 1, 9 * 60), ReminderPlanner.next(at(9, 0), listOf(9 * 60)))

    @Test fun `no times means no reminder`() = assertNull(ReminderPlanner.next(at(9, 0), emptyList()))

    @Test fun `several reminders ahead, rolling over midnight`() = assertEquals(
        listOf(
            ReminderSlot(day, 18 * 60),
            ReminderSlot(day + 1, 9 * 60),
            ReminderSlot(day + 1, 18 * 60),
            ReminderSlot(day + 2, 9 * 60),
        ),
        ReminderPlanner.nextSlots(at(10, 0), listOf(18 * 60, 9 * 60), count = 4),
    )

    @Test fun `one time a day gives one reminder a day`() = assertEquals(
        listOf(ReminderSlot(day + 1, 540), ReminderSlot(day + 2, 540), ReminderSlot(day + 3, 540)),
        ReminderPlanner.nextSlots(at(9, 0), listOf(540), count = 3),
    )

    @Test fun `the same time twice is one reminder`() = assertEquals(
        listOf(ReminderSlot(day, 600), ReminderSlot(day + 1, 600)),
        ReminderPlanner.nextSlots(at(9, 0), listOf(600, 600), count = 2),
    )

    @Test fun `nothing to schedule without times`() {
        assertTrue(ReminderPlanner.nextSlots(at(9, 0), emptyList(), count = 3).isEmpty())
        assertTrue(ReminderPlanner.nextSlots(at(9, 0), listOf(540), count = 0).isEmpty())
    }

    private val squats = PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 2, startDay = day - 5)
    private val pill = MedicineEntity(id = 3, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480, 1260), startDay = day - 5)
    private val stopped = MedicineEntity(id = 4, name = "Old", dose = "x", timesOfDay = listOf(600), startDay = day - 10, endDay = day - 1)

    @Test fun `exercise times only scheduled when the plan has exercises`() {
        val withEx = ReminderPlanner.reminderTimes(true, listOf(540, 1080), true, listOf(squats), listOf(pill, stopped), day)
        assertEquals(setOf(540, 1080, 480, 1260), withEx)
        val noEx = ReminderPlanner.reminderTimes(true, listOf(540, 1080), true, emptyList(), listOf(pill), day)
        assertEquals(setOf(480, 1260), noEx)
    }

    @Test fun `switched off reminders are not scheduled`() {
        assertTrue(ReminderPlanner.reminderTimes(false, listOf(540), false, listOf(squats), listOf(pill), day).isEmpty())
    }

    private fun session() = SessionEntity(planExerciseId = 1, exerciseId = "mini_squat", side = Side.EITHER, day = day, startedAtMillis = 0,
        durationMs = 1, targetReps = 10, reps = 10, repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = false)

    @Test fun `exercise reminder says how many sessions are left`() {
        val c = ReminderPlanner.content(ReminderSlot(day, 540), true, listOf(540), true, listOf(squats), listOf(session()), listOf(pill), emptyList())
        assertEquals(1, c.exerciseSessionsLeft)
        assertTrue(c.medicinesDue.isEmpty())   // no medicine at 9:00
    }

    @Test fun `no exercise reminder when everything is done`() {
        val c = ReminderPlanner.content(ReminderSlot(day, 540), true, listOf(540), true, listOf(squats), listOf(session(), session()), emptyList(), emptyList())
        assertNull(c.exerciseSessionsLeft)
    }

    @Test fun `medicine reminder skips doses already taken`() {
        val taken = DoseLogEntity(medicineId = 3, day = day, timeOfDay = 480, takenAtMillis = 0)
        val before = ReminderPlanner.content(ReminderSlot(day, 480), true, listOf(540), true, emptyList(), emptyList(), listOf(pill), emptyList())
        assertEquals(listOf(pill), before.medicinesDue)
        val after = ReminderPlanner.content(ReminderSlot(day, 480), true, listOf(540), true, emptyList(), emptyList(), listOf(pill), listOf(taken))
        assertTrue(after.medicinesDue.isEmpty())
    }

    @Test fun `a dose is only missed after the grace hour`() {
        val slots = listOf(
            DoseSlot(pill, timeOfDay = 480, taken = false),
            DoseSlot(pill, timeOfDay = 1260, taken = false),
        )
        assertTrue(MissedDoses.missed(slots, nowMinuteOfDay = 539).isEmpty())
        assertEquals(listOf(480), MissedDoses.missed(slots, nowMinuteOfDay = 540).map { it.timeOfDay })
    }

    @Test fun `a bedtime dose is still asked about before midnight`() {
        // 23:00 plus a grace hour lands at minute 1440, which the clock never reaches,
        // so the full hour would mean never asking about the dose most easily forgotten.
        val slots = listOf(DoseSlot(pill, timeOfDay = 1380, taken = false))
        assertTrue(MissedDoses.missed(slots, nowMinuteOfDay = 1438).isEmpty())
        assertEquals(
            listOf(1380),
            MissedDoses.missed(slots, nowMinuteOfDay = MissedDoses.LAST_MINUTE_OF_DAY)
                .map { it.timeOfDay },
        )
    }

    @Test fun `an evening dose still gets its full grace hour`() {
        // The end-of-day clamp must not make earlier doses missed any sooner.
        val slots = listOf(DoseSlot(pill, timeOfDay = 1260, taken = false))
        assertTrue(MissedDoses.missed(slots, nowMinuteOfDay = 1319).isEmpty())
        assertEquals(listOf(1260), MissedDoses.missed(slots, nowMinuteOfDay = 1320).map { it.timeOfDay })
    }

    @Test fun `a taken dose is never missed`() {
        val slots = listOf(DoseSlot(pill, timeOfDay = 480, taken = true))
        assertTrue(MissedDoses.missed(slots, nowMinuteOfDay = 1200).isEmpty())
    }

    @Test fun `next dose is the earliest untaken one today, overdue included`() {
        val slots = listOf(
            DoseSlot(pill, timeOfDay = 480, taken = false),
            DoseSlot(pill, timeOfDay = 1260, taken = false),
        )
        assertEquals(NextDose(day, 480, listOf(pill)), ReminderPlanner.nextDose(slots, listOf(pill), day))
    }

    @Test fun `next dose groups medicines due at the same time`() {
        val other = MedicineEntity(id = 5, name = "Iron", dose = "1 tablet", timesOfDay = listOf(480), startDay = day - 5)
        val slots = listOf(
            DoseSlot(pill, timeOfDay = 480, taken = true),
            DoseSlot(pill, timeOfDay = 1260, taken = false),
            DoseSlot(other, timeOfDay = 480, taken = false),
        )
        assertEquals(NextDose(day, 480, listOf(other)), ReminderPlanner.nextDose(slots, listOf(pill, other), day))
    }

    @Test fun `when today is done the next dose is tomorrow's first`() {
        val slots = listOf(
            DoseSlot(pill, timeOfDay = 480, taken = true),
            DoseSlot(pill, timeOfDay = 1260, taken = true),
        )
        assertEquals(NextDose(day + 1, 480, listOf(pill)), ReminderPlanner.nextDose(slots, listOf(pill, stopped), day))
    }

    @Test fun `no active medicine means no next dose`() {
        assertNull(ReminderPlanner.nextDose(emptyList(), listOf(stopped), day))
        assertNull(ReminderPlanner.nextDose(emptyList(), emptyList(), day))
    }
}
