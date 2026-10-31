package com.physiosaathi.data

import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Progress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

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
)

/**
 * What the patient has done: sessions, doses taken, day statuses and streak.
 */
class HistoryRepository(private val db: PhysioDatabase) {
    private val planDao = db.planDao()
    private val sessionDao = db.sessionDao()
    private val doseDao = db.doseDao()

    suspend fun saveSession(session: SessionEntity): Long = sessionDao.insert(session)

    suspend fun setDoseTaken(medicineId: Long, day: Long, timeOfDay: Int, taken: Boolean, nowMillis: Long) {
        if (taken) doseDao.insert(DoseLogEntity(medicineId = medicineId, day = day, timeOfDay = timeOfDay, takenAtMillis = nowMillis))
        else doseDao.delete(medicineId, day, timeOfDay)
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

    /** Full details of one day. */
    fun observeDay(day: Long): Flow<DayDetails> = combine(
        planDao.observeExercises(),
        planDao.observeMedicines(),
        sessionDao.observeBetween(day, day),
        doseDao.observeBetween(day, day),
    ) { exercises, medicines, sessions, doses ->
        DayDetails(
            status = Progress.dayStatus(day, exercises, sessions, medicines, doses),
            exercises = Progress.exerciseProgress(day, exercises, sessions),
            doses = Progress.doseSlots(day, medicines, doses),
            sessions = sessions,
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

    /** Current streak, looking back up to [maxDays] days. */
    fun observeStreak(today: Long, maxDays: Long = 400): Flow<Int> =
        observeStatuses(today - maxDays, today).map { statuses -> Progress.streak(today) { statuses[it] } }
}
