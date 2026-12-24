package com.physiosaathi.data

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Progress
import com.physiosaathi.domain.ReportBuilder
import com.physiosaathi.domain.ReportData
import com.physiosaathi.domain.RomTrend
import com.physiosaathi.domain.StepWeek
import com.physiosaathi.domain.Trends
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walks
import com.physiosaathi.domain.WeekBar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek

/** Medicine doses of one day (for the medicine history list). */
data class DoseDay(val day: Long, val slots: List<DoseSlot>) {
    val taken get() = slots.count { it.taken }
}

/** Everything about one day, for the Home screen and the history calendar. */
data class DayDetails(
    val status: DayStatus,
    val exercises: List<ExerciseProgress>,
    val doses: List<DoseSlot>,
    val sessions: List<SessionEntity>,
    val walks: List<WalkEntity> = emptyList(),
) {
    val walkTotals: WalkTotals get() = Walks.total(walks)
}

/** Everything the progress charts draw: one range-of-motion line per exercise, and the weeks. */
data class TrendData(
    val rom: List<RomTrend>,
    val weeks: List<WeekBar>,
    /** Steps walked in each of the same weeks, in the same order. */
    val stepWeeks: List<StepWeek> = emptyList(),
)

/**
 * What the patient has done: sessions, doses taken, day statuses and streak.
 */
class HistoryRepository(private val db: PhysioDatabase) {
    private val planDao = db.planDao()
    private val sessionDao = db.sessionDao()
    private val doseDao = db.doseDao()
    private val walkDao = db.walkDao()
    private val stepsDao = db.dayStepsDao()

    suspend fun saveSession(session: SessionEntity): Long = sessionDao.insert(session)

    /** 0 = none, 1 = some, 2 = bad. Asked after the session, so it arrives after the row exists. */
    /** How many sessions have been finished altogether. */
    suspend fun sessionCount(): Int = sessionDao.count()

    suspend fun setSessionPain(sessionId: Long, level: Int) = sessionDao.setPainLevel(sessionId, level)

    /** 0-10 pain score; the old none/some/bad level is derived so charts keep working. */
    suspend fun setSessionPainScore(sessionId: Long, score: Int) {
        val level = when {
            score <= 0 -> 0
            score <= 5 -> 1
            else -> 2
        }
        sessionDao.setPainScore(sessionId, score.coerceIn(0, 10), level)
    }

    suspend fun setDoseTaken(medicineId: Long, day: Long, timeOfDay: Int, taken: Boolean, nowMillis: Long) {
        // Only a real change moves the tablet count: marking an already-marked dose
        // again must not eat a second tablet, and un-marking puts one back.
        val existing = doseDao.get(medicineId, day, timeOfDay)
        if (taken) {
            doseDao.insert(DoseLogEntity(medicineId = medicineId, day = day, timeOfDay = timeOfDay, takenAtMillis = nowMillis))
            if (existing == null) adjustTablets(medicineId, -1)
        } else {
            doseDao.delete(medicineId, day, timeOfDay)
            if (existing != null) adjustTablets(medicineId, +1)
        }
    }

    private suspend fun adjustTablets(medicineId: Long, delta: Int) {
        val medicine = planDao.getMedicine(medicineId) ?: return
        val left = medicine.tabletsLeft ?: return
        planDao.updateMedicine(medicine.copy(tabletsLeft = (left + delta).coerceAtLeast(0)))
    }

    /** Sets how many tablets are left, or null to stop counting. */
    suspend fun setTabletsLeft(medicineId: Long, count: Int?) {
        val medicine = planDao.getMedicine(medicineId) ?: return
        planDao.updateMedicine(medicine.copy(tabletsLeft = count?.coerceAtLeast(0)))
    }

    /** Status of every day in a range, updated live. */
    fun observeStatuses(fromDay: Long, toDay: Long): Flow<Map<Long, DayStatus>> = combine(
        planDao.observeExercises(),
        planDao.observeMedicines(),
        sessionDao.observeBetween(fromDay, toDay),
        doseDao.observeBetween(fromDay, toDay),
    ) { exercises, medicines, sessions, doses ->
        Progress.dayStatuses(fromDay, toDay, exercises, sessions, medicines, doses)
    }

    /** One exercise's own recent sessions, newest first. */
    fun observeSessionsFor(exerciseId: String, limit: Int = 5): Flow<List<SessionEntity>> =
        sessionDao.observeForExercise(exerciseId, limit)

    /** Raw sessions over a range. Used for the accuracy figure, which needs the rep counts. */
    fun observeSessions(fromDay: Long, toDay: Long): Flow<List<SessionEntity>> =
        sessionDao.observeBetween(fromDay, toDay)

    /** Full details of one day. */
    fun observeDay(day: Long): Flow<DayDetails> = combine(
        planDao.observeExercises(),
        planDao.observeMedicines(),
        sessionDao.observeBetween(day, day),
        doseDao.observeBetween(day, day),
        walkDao.observeBetween(day, day),
    ) { exercises, medicines, sessions, doses, walks ->
        DayDetails(
            status = Progress.dayStatus(day, exercises, sessions, medicines, doses),
            exercises = Progress.exerciseProgress(day, exercises, sessions),
            doses = Progress.doseSlots(day, medicines, doses),
            sessions = sessions,
            walks = walks,
        )
    }

    /** Medicine doses per day from [fromDay] to [toDay], newest first; days without medicines are left out. */
    fun observeDoseHistory(fromDay: Long, toDay: Long): Flow<List<DoseDay>> = combine(
        planDao.observeMedicines(),
        doseDao.observeBetween(fromDay, toDay),
    ) { medicines, doses ->
        (toDay downTo fromDay)
            .map { day -> DoseDay(day, Progress.doseSlots(day, medicines, doses)) }
            .filter { it.slots.isNotEmpty() }
    }

    /**
     * The charts: how far the joint moved in each session, and how much of the plan was done
     * each week, over [fromDay]..[toDay].
     */
    fun observeTrends(fromDay: Long, toDay: Long, weekStartsOn: DayOfWeek): Flow<TrendData> = combine(
        planDao.observeExercises(),
        sessionDao.observeBetween(fromDay, toDay),
        walkDao.observeBetween(fromDay, toDay),
    ) { exercises, sessions, walks ->
        TrendData(
            rom = Trends.rom(sessions),
            weeks = Trends.weeks(fromDay, toDay, exercises, sessions, weekStartsOn),
            stepWeeks = Trends.stepWeeks(fromDay, toDay, walks, weekStartsOn),
        )
    }

    /** Collects everything for the report (see ReportBuilder for the rules). */
    suspend fun buildReport(patientName: String, doctorName: String, fromDay: Long, toDay: Long, today: Long): ReportData {
        val exercises = planDao.getExercises()
        val medicines = planDao.getMedicines()
        // Load a longer period so the current streak can be counted too.
        val streakFrom = today - 400
        val loadFrom = minOf(fromDay, streakFrom)
        val sessions = sessionDao.getBetween(loadFrom, today)
        val doses = doseDao.getBetween(loadFrom, today)
        val walks = walkDao.getBetween(fromDay, toDay)
        val steps = stepsDao.getBetween(fromDay, toDay).associate { it.day to it.steps }
        val statuses = Progress.dayStatuses(streakFrom, today, exercises, sessions, medicines, doses)
        val streak = Progress.streak(today) { statuses[it] }
        return ReportBuilder.build(patientName, doctorName, fromDay, toDay, today, exercises, sessions, medicines, doses, streak, walks, steps)
    }

    /** Start days of all plan items (for the default report period). */
    suspend fun planStartDays(): List<Long> = planDao.getExercises().map { it.startDay } + planDao.getMedicines().map { it.startDay }

    /** Current streak, looking back up to [maxDays] days. */
    fun observeStreak(today: Long, maxDays: Long = 400): Flow<Int> =
        observeStatuses(today - maxDays, today).map { statuses -> Progress.streak(today) { statuses[it] } }
}
