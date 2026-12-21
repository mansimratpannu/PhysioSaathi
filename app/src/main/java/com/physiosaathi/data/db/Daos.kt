package com.physiosaathi.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Transaction
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Database access ("Data Access Objects"). A Flow updates automatically when the table changes. */

@Dao
interface PlanDao {
    @Query("SELECT * FROM plan_exercises ORDER BY id")
    fun observeExercises(): Flow<List<PlanExerciseEntity>>

    @Query("SELECT * FROM plan_exercises ORDER BY id")
    suspend fun getExercises(): List<PlanExerciseEntity>

    @Insert
    suspend fun insertExercise(item: PlanExerciseEntity): Long

    @Update
    suspend fun updateExercise(item: PlanExerciseEntity)

    @Query("DELETE FROM plan_exercises WHERE id = :id")
    suspend fun deleteExercise(id: Long)

    @Query("SELECT * FROM medicines ORDER BY id")
    fun observeMedicines(): Flow<List<MedicineEntity>>

    @Query("SELECT * FROM medicines ORDER BY id")
    suspend fun getMedicines(): List<MedicineEntity>

    @Query("SELECT * FROM medicines WHERE id = :id")
    suspend fun getMedicine(id: Long): MedicineEntity?

    @Insert
    suspend fun insertMedicine(item: MedicineEntity): Long

    @Update
    suspend fun updateMedicine(item: MedicineEntity)

    @Query("DELETE FROM medicines WHERE id = :id")
    suspend fun deleteMedicine(id: Long)
}

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: SessionEntity): Long

    @Query("SELECT * FROM sessions WHERE day BETWEEN :fromDay AND :toDay ORDER BY startedAtMillis")
    fun observeBetween(fromDay: Long, toDay: Long): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE day BETWEEN :fromDay AND :toDay ORDER BY startedAtMillis")
    suspend fun getBetween(fromDay: Long, toDay: Long): List<SessionEntity>

    /** The most recent sessions of ONE exercise, newest first, for its own page. */
    @Query(
        "SELECT * FROM sessions WHERE exerciseId = :exerciseId " +
            "ORDER BY startedAtMillis DESC LIMIT :limit"
    )
    fun observeForExercise(exerciseId: String, limit: Int): Flow<List<SessionEntity>>

    /** Records the pain the patient reported after a session (asked on the summary screen). */
    /** How many sessions the patient has finished, ever. Used to decide when to ask about weight. */
    @Query("SELECT COUNT(*) FROM sessions")
    suspend fun count(): Int

    @Query("UPDATE sessions SET painLevel = :level WHERE id = :id")
    suspend fun setPainLevel(id: Long, level: Int)

    @Query("UPDATE sessions SET painScore = :score, painLevel = :level WHERE id = :id")
    suspend fun setPainScore(id: Long, score: Int, level: Int)
}

@Dao
interface WalkDao {
    @Insert
    suspend fun insert(walk: WalkEntity): Long

    @Query("SELECT * FROM walks WHERE day BETWEEN :fromDay AND :toDay ORDER BY startedAtMillis")
    fun observeBetween(fromDay: Long, toDay: Long): Flow<List<WalkEntity>>

    @Query("SELECT * FROM walks WHERE day BETWEEN :fromDay AND :toDay ORDER BY startedAtMillis")
    suspend fun getBetween(fromDay: Long, toDay: Long): List<WalkEntity>

    @Query("DELETE FROM walks WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface DoseDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(log: DoseLogEntity)

    @Query("DELETE FROM dose_logs WHERE medicineId = :medicineId AND day = :day AND timeOfDay = :timeOfDay")
    suspend fun delete(medicineId: Long, day: Long, timeOfDay: Int)

    @Query("SELECT * FROM dose_logs WHERE medicineId = :medicineId AND day = :day AND timeOfDay = :timeOfDay")
    suspend fun get(medicineId: Long, day: Long, timeOfDay: Int): DoseLogEntity?

    /** Moves today's logs to a new version of a medicine (used when a medicine is edited). */
    @Query("UPDATE dose_logs SET medicineId = :newId WHERE medicineId = :oldId AND day >= :fromDay")
    suspend fun moveLogs(oldId: Long, newId: Long, fromDay: Long)

    @Query("SELECT * FROM dose_logs WHERE day BETWEEN :fromDay AND :toDay")
    fun observeBetween(fromDay: Long, toDay: Long): Flow<List<DoseLogEntity>>

    @Query("SELECT * FROM dose_logs WHERE day BETWEEN :fromDay AND :toDay")
    suspend fun getBetween(fromDay: Long, toDay: Long): List<DoseLogEntity>
}

/**
 * The day-by-day step totals.
 *
 * Upserted rather than inserted: a day is read and written many times as the phone's counter
 * is sampled through the day.
 */
@Dao
interface DayStepsDao {
    @Upsert
    suspend fun put(row: DayStepsEntity)

    @Query("SELECT * FROM day_steps WHERE day = :day")
    fun observe(day: Long): Flow<DayStepsEntity?>

    @Query("SELECT * FROM day_steps WHERE day = :day")
    suspend fun get(day: Long): DayStepsEntity?

    @Query("SELECT * FROM day_steps WHERE day BETWEEN :from AND :to ORDER BY day")
    fun observeBetween(from: Long, to: Long): Flow<List<DayStepsEntity>>

    @Query("SELECT * FROM day_steps WHERE day BETWEEN :from AND :to ORDER BY day")
    suspend fun getBetween(from: Long, to: Long): List<DayStepsEntity>
}

/** The single account row. */
@Dao
interface AccountDao {
    @Upsert
    suspend fun put(account: AccountEntity)

    @Query("SELECT * FROM account WHERE id = 1")
    suspend fun get(): AccountEntity?

    @Query("SELECT * FROM account WHERE id = 1")
    fun observe(): Flow<AccountEntity?>

    @Query("SELECT COUNT(*) FROM account")
    suspend fun count(): Int

    @Query("DELETE FROM account")
    suspend fun clear()
}

/**
 * Reading and writing whole tables, for backup and restore.
 *
 * Separate from the ordinary DAOs because this is the only place that treats the database as
 * one object rather than as a plan, a history and a set of walks. A restore replaces
 * everything in one transaction: a restore that half-succeeds would leave somebody with
 * sessions pointing at exercises that are no longer in their plan.
 */
@Dao
interface BackupDao {
    @Query("SELECT * FROM plan_exercises ORDER BY id")
    suspend fun planExercises(): List<PlanExerciseEntity>

    @Query("SELECT * FROM medicines ORDER BY id")
    suspend fun medicines(): List<MedicineEntity>

    @Query("SELECT * FROM sessions ORDER BY id")
    suspend fun sessions(): List<SessionEntity>

    @Query("SELECT * FROM dose_logs ORDER BY id")
    suspend fun doseLogs(): List<DoseLogEntity>

    @Query("SELECT * FROM walks ORDER BY id")
    suspend fun walks(): List<WalkEntity>

    @Query("SELECT * FROM day_steps ORDER BY day")
    suspend fun daySteps(): List<DayStepsEntity>

    @Query("SELECT * FROM weights ORDER BY day")
    suspend fun weights(): List<WeightEntity>

    /** The most recent moment anything was recorded, used to decide which side is ahead. */
    @Query(
        """
        SELECT MAX(t) FROM (
            SELECT MAX(startedAtMillis) AS t FROM sessions
            UNION ALL SELECT MAX(startedAtMillis) FROM walks
            UNION ALL SELECT MAX(takenAtMillis) FROM dose_logs
            UNION ALL SELECT MAX(recordedAtMillis) FROM weights
        )
        """,
    )
    suspend fun lastRecordedAtMillis(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPlanExercises(rows: List<PlanExerciseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMedicines(rows: List<MedicineEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSessions(rows: List<SessionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDoseLogs(rows: List<DoseLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putWalks(rows: List<WalkEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDaySteps(rows: List<DayStepsEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putWeights(rows: List<WeightEntity>)

    @Query("DELETE FROM plan_exercises")
    suspend fun clearPlanExercises()

    @Query("DELETE FROM medicines")
    suspend fun clearMedicines()

    @Query("DELETE FROM sessions")
    suspend fun clearSessions()

    @Query("DELETE FROM dose_logs")
    suspend fun clearDoseLogs()

    @Query("DELETE FROM walks")
    suspend fun clearWalks()

    @Query("DELETE FROM day_steps")
    suspend fun clearDaySteps()

    @Query("DELETE FROM weights")
    suspend fun clearWeights()

    /**
     * Replaces everything with [snapshot], or changes nothing at all.
     *
     * @Transaction is what makes the "or nothing at all" true: a restore interrupted halfway
     * leaves the phone exactly as it was, not holding half of somebody else's history.
     */
    @Transaction
    suspend fun replaceAll(snapshot: BackupSnapshot) {
        clearDoseLogs()
        clearSessions()
        clearPlanExercises()
        clearMedicines()
        clearWalks()
        clearDaySteps()
        clearWeights()
        putMedicines(snapshot.medicines)
        putPlanExercises(snapshot.planExercises)
        putSessions(snapshot.sessions)
        putDoseLogs(snapshot.doseLogs)
        putWalks(snapshot.walks)
        putDaySteps(snapshot.daySteps)
        putWeights(snapshot.weights)
    }
}

/** Every table that a backup carries, read out or about to be written in. */
data class BackupSnapshot(
    val planExercises: List<PlanExerciseEntity> = emptyList(),
    val medicines: List<MedicineEntity> = emptyList(),
    val sessions: List<SessionEntity> = emptyList(),
    val doseLogs: List<DoseLogEntity> = emptyList(),
    val walks: List<WalkEntity> = emptyList(),
    val daySteps: List<DayStepsEntity> = emptyList(),
    /** The weighings behind the profile's current weight. Empty in backups made before these were carried. */
    val weights: List<WeightEntity> = emptyList(),
)

@Dao
interface WeightDao {

    @Upsert
    suspend fun upsert(entry: WeightEntity)

    /** Newest first, because every question asked of this list starts at the recent end. */
    @Query("SELECT * FROM weights ORDER BY day DESC")
    suspend fun all(): List<WeightEntity>

    @Query("SELECT * FROM weights ORDER BY day DESC")
    fun watch(): Flow<List<WeightEntity>>

    @Query("SELECT * FROM weights ORDER BY day DESC LIMIT 1")
    suspend fun latest(): WeightEntity?

    @Query("DELETE FROM weights WHERE day = :day")
    suspend fun delete(day: Long)
}
