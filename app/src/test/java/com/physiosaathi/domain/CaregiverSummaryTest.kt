package com.physiosaathi.domain

import com.physiosaathi.data.db.BackupSnapshot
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
import java.time.LocalDate

/**
 * The family dashboard's figures, from a fixed snapshot.
 *
 * The fixture: one exercise twice a day and one medicine twice a day, both running for
 * a month. Today is half done; the two days before were complete; the day before that
 * missed a dose, which is what stops the streak at two.
 */
class CaregiverSummaryTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 21)
    private val t: Long = today.toEpochDay()

    private fun session(
        day: Long,
        hour: Int,
        painScore: Int? = null,
        completed: Boolean = true,
        bestAngle: Float? = null,
    ) =
        SessionEntity(
            id = day * 10 + hour,
            planExerciseId = 1,
            exerciseId = "mini_squat",
            side = Side.EITHER,
            day = day,
            startedAtMillis = day * 86_400_000 + hour * 3_600_000L,
            durationMs = 60_000,
            targetReps = 10,
            reps = if (completed) 10 else 4,
            repsWithWarning = 0,
            warningCounts = emptyMap(),
            stoppedForPain = false,
            painScore = painScore,
            bestAngle = bestAngle,
        )

    private fun dose(day: Long, timeOfDay: Int) = DoseLogEntity(
        id = day * 2 + timeOfDay,
        medicineId = 1,
        day = day,
        timeOfDay = timeOfDay,
        takenAtMillis = day * 86_400_000,
    )

    private fun fixture() = BackupSnapshot(
        planExercises = listOf(
            PlanExerciseEntity(
                id = 1, exerciseId = "mini_squat", side = Side.EITHER,
                sets = 2, repsPerSet = 5, timesPerDay = 2, startDay = t - 30,
            ),
        ),
        medicines = listOf(
            MedicineEntity(
                id = 1, name = "Medicine", dose = "1 tablet",
                timesOfDay = listOf(480, 1200), startDay = t - 30,
            ),
        ),
        sessions = listOf(
            session(t, 9, painScore = 4),
            session(t, 10, completed = false),          // started, not finished: not done
            session(t - 1, 9, painScore = 6),
            session(t - 1, 18, painScore = 2),
            session(t - 2, 9, painScore = 8),
            session(t - 2, 18),
            session(t - 3, 9),
            session(t - 3, 18),
            session(t - 8, 9, painScore = 10),
            session(t - 10, 9, painScore = 6),
        ),
        doseLogs = listOf(
            dose(t, 480),
            dose(t - 1, 480), dose(t - 1, 1200),
            dose(t - 2, 480), dose(t - 2, 1200),
            dose(t - 3, 480),                            // evening dose missed: streak stops here
        ),
    )

    @Test
    fun `today and the last seven days are counted against the plan`() {
        val summary = CaregiverSummary.from(fixture(), today)

        assertEquals(2, summary.exercisesTodayPlanned)
        assertEquals(1, summary.exercisesTodayDone)
        assertEquals(2, summary.medicinesTodayPlanned)
        assertEquals(1, summary.medicinesTodayTaken)

        assertEquals(14, summary.exercisesWeekPlanned)
        assertEquals(7, summary.exercisesWeekDone)
        assertEquals(14, summary.medicinesWeekPlanned)
        assertEquals(6, summary.medicinesWeekTaken)
        assertEquals(43, summary.medicineAdherenceWeekPercent)
    }

    @Test
    fun `the streak uses the patient rule and stops at the missed dose`() {
        val summary = CaregiverSummary.from(fixture(), today)
        // Today is unfinished, yesterday and the day before complete, then a missed dose.
        assertEquals(2, summary.streakDays)
        assertEquals(t, summary.lastSessionDay)
    }

    @Test
    fun `pain is the latest score and the two weekly averages`() {
        val summary = CaregiverSummary.from(fixture(), today)
        assertEquals(4, summary.latestPainScore)
        assertEquals(5.0, summary.painAverageWeek!!, 0.001)          // 4, 6, 2, 8
        assertEquals(8.0, summary.painAveragePreviousWeek!!, 0.001)  // 10, 6
    }

    @Test
    fun `extra sessions beyond the plan do not inflate today`() {
        val snapshot = fixture().copy(
            sessions = fixture().sessions + listOf(session(t, 12), session(t, 13), session(t, 14)),
        )
        val summary = CaregiverSummary.from(snapshot, today)
        assertEquals(2, summary.exercisesTodayDone)
    }

    @Test
    fun `an empty snapshot says so rather than inventing figures`() {
        val summary = CaregiverSummary.from(BackupSnapshot(), today)
        assertEquals(0, summary.exercisesTodayPlanned)
        assertEquals(0, summary.medicinesWeekPlanned)
        assertNull(summary.medicineAdherenceWeekPercent)
        assertEquals(0, summary.streakDays)
        assertNull(summary.lastSessionDay)
        assertNull(summary.latestPainScore)
        assertNull(summary.painAverageWeek)
        assertNull(summary.painAveragePreviousWeek)
    }

    @Test
    fun `range of motion compares the latest angle with the earlier average`() {
        val snapshot = fixture().copy(
            sessions = listOf(
                session(t - 20, 9, bestAngle = 100f),
                session(t - 10, 9, bestAngle = 110f),
                session(t - 1, 9, bestAngle = 120f),
                session(t - 1, 18),   // unmeasured: not part of the trend
            ),
        )
        val summary = CaregiverSummary.from(snapshot, today)
        val trend = summary.romTrends.single()
        assertEquals("mini_squat", trend.exerciseId)
        assertEquals(120f, trend.latestAngle, 0.001f)
        assertEquals(105f, trend.earlierAverageAngle, 0.001f)
        assertEquals(15f, trend.changeDegrees, 0.001f)
        assertEquals(3, trend.measuredSessions)
        assertEquals(2, summary.sessionsWeek)
        assertEquals(4, summary.sessionsMonth)
    }

    @Test
    fun `a backup older than two days is stale, a missing one is not judged`() {
        val now = 1_800_000_000_000L
        assertFalse(CaregiverSummary.isStale(now - 60_000, now))
        assertFalse(CaregiverSummary.isStale(now - CaregiverSummary.STALE_AFTER_MILLIS, now))
        assertTrue(CaregiverSummary.isStale(now - CaregiverSummary.STALE_AFTER_MILLIS - 1, now))
        assertFalse(CaregiverSummary.isStale(null, now))
    }
}
