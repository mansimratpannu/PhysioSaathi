package com.physiosaathi.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * Loading and removing the sample medicines (see domain/DemoMedicines.kt).
 *
 * Its own DAO so the everyday medicine DAOs stay as they are: none of this is used unless
 * somebody asks for sample data in Settings.
 */
@Dao
interface DemoMedicinesDao {
    @Insert
    suspend fun insertMedicines(rows: List<MedicineEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDoseLogs(rows: List<DoseLogEntity>)

    @Query("DELETE FROM dose_logs WHERE medicineId IN (:medicineIds)")
    suspend fun deleteDoseLogs(medicineIds: List<Long>)

    @Query("DELETE FROM medicines WHERE id IN (:ids)")
    suspend fun deleteMedicines(ids: List<Long>)

    /** Removes the medicines and every dose ever logged for them, together or not at all. */
    @Transaction
    suspend fun deleteAll(ids: List<Long>) {
        deleteDoseLogs(ids)
        deleteMedicines(ids)
    }
}
