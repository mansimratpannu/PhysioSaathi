package com.physiosaathi.data

import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.domain.WalkResult
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The patient's walks and runs: saving a finished one, and adding them up. */
class WalkRepository(db: PhysioDatabase) {
    private val dao = db.walkDao()
    private val stepsDao = db.dayStepsDao()

    /**
     * Steps counted on each day in the range, for the awards.
     *
     * Days the phone recorded nothing are simply absent rather than present as zero, so a
     * day somebody left the phone at home is never counted as a day they walked nothing.
     */
    fun observeStepsBetween(fromDay: Long, toDay: Long): Flow<Map<Long, Int>> =
        stepsDao.observeBetween(fromDay, toDay).map { rows -> rows.associate { it.day to it.steps } }

    fun observeBetween(fromDay: Long, toDay: Long): Flow<List<WalkEntity>> = dao.observeBetween(fromDay, toDay)

    fun observeDay(day: Long): Flow<List<WalkEntity>> = dao.observeBetween(day, day)

    /** Everything done on one day, added up for the Home card. */
    fun observeDayTotals(day: Long): Flow<WalkTotals> = observeDay(day).map { Walks.total(it) }

    suspend fun getBetween(fromDay: Long, toDay: Long): List<WalkEntity> = dao.getBetween(fromDay, toDay)

    /**
     * Saves a finished walk, keeping the figures exactly as the screen showed them. Nothing is
     * recomputed here: see [WalkEntity] for why.
     */
    suspend fun save(result: WalkResult, day: Long, startedAtMillis: Long): Long = dao.insert(
        WalkEntity(
            day = day,
            startedAtMillis = startedAtMillis,
            durationMs = result.durationMs,
            steps = result.steps,
            metres = result.metres,
            kilocalories = result.kilocalories,
            activity = result.activity,
            gait = result.gait,
            strideCm = result.stride.centimetres,
            strideSource = result.stride.source,
        ),
    )

    suspend fun delete(id: Long) = dao.delete(id)
}
