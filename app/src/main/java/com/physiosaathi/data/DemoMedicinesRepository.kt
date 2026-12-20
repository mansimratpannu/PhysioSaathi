package com.physiosaathi.data

import androidx.room.withTransaction
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DemoMedicines
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Puts the sample medicines (domain/DemoMedicines.kt) in, and takes them out again.
 *
 * Which rows are samples is remembered in settings, not in the database, so no table had to
 * change for a feature that only matters on a demo phone.
 */
class DemoMedicinesRepository(
    private val db: PhysioDatabase,
    private val settings: SettingsRepository,
) {
    private val dao = db.demoMedicinesDao()

    /** True while sample medicines are loaded. */
    val loaded: Flow<Boolean> = settings.settings.map { it.demoMedicineIds.isNotEmpty() }.distinctUntilChanged()

    /** Adds the sample medicines with two weeks of doses. Does nothing if they are already there. */
    suspend fun load(now: LocalDateTime = LocalDateTime.now(), zone: ZoneId = ZoneId.systemDefault()) {
        if (settings.demoMedicineIds().isNotEmpty()) return
        val today = now.toLocalDate().toEpochDay()
        val ids = db.withTransaction {
            val ids = dao.insertMedicines(DemoMedicines.medicines(today))
            val doses = DemoMedicines.takenDoses(today, now.hour * 60 + now.minute, zone)
            dao.insertDoseLogs(DemoMedicines.doseLogs(doses, ids))
            ids
        }
        settings.setDemoMedicineIds(ids.toSet())
    }

    /** Removes the sample medicines and all their doses. The patient's own medicines stay. */
    suspend fun clear() {
        val ids = settings.demoMedicineIds()
        if (ids.isEmpty()) return
        dao.deleteAll(ids.toList())
        settings.setDemoMedicineIds(emptySet())
    }
}
