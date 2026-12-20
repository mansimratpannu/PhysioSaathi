package com.physiosaathi.data

import androidx.room.withTransaction
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side
import kotlinx.coroutines.flow.Flow

/**
 * The patient's plan: exercises and medicines copied from the doctor's sheet.
 * Edits keep history (see Entities.kt): changes apply from today onwards.
 */
class PlanRepository(
    private val db: PhysioDatabase,
    /** Told when an edit ends a medicine and carries it on as a new row from today. */
    private val onMedicineReplaced: suspend (oldId: Long, newId: Long) -> Unit = { _, _ -> },
) {
    private val dao = db.planDao()

    val exercises: Flow<List<PlanExerciseEntity>> = dao.observeExercises()
    val medicines: Flow<List<MedicineEntity>> = dao.observeMedicines()

    suspend fun addExercise(exerciseId: String, side: Side, sets: Int, repsPerSet: Int, timesPerDay: Int, today: Long) {
        dao.insertExercise(PlanExerciseEntity(exerciseId = exerciseId, side = side, sets = sets, repsPerSet = repsPerSet, timesPerDay = timesPerDay, startDay = today))
    }

    suspend fun editExercise(old: PlanExerciseEntity, side: Side, sets: Int, repsPerSet: Int, timesPerDay: Int, today: Long) {
        val updated = old.copy(side = side, sets = sets, repsPerSet = repsPerSet, timesPerDay = timesPerDay)
        if (old.startDay >= today) {
            dao.updateExercise(updated)                       // added today: just change it
        } else {
            db.withTransaction {
                dao.updateExercise(old.copy(endDay = today - 1)) // old version ends yesterday
                dao.insertExercise(updated.copy(id = 0, startDay = today, endDay = null))
            }
        }
    }

    suspend fun removeExercise(item: PlanExerciseEntity, today: Long) {
        if (item.startDay >= today) dao.deleteExercise(item.id) else dao.updateExercise(item.copy(endDay = today - 1))
    }

    suspend fun addMedicine(name: String, dose: String, timesOfDay: List<Int>, today: Long) {
        dao.insertMedicine(MedicineEntity(name = name.trim(), dose = dose.trim(), timesOfDay = timesOfDay.sorted(), startDay = today))
    }

    suspend fun editMedicine(old: MedicineEntity, name: String, dose: String, timesOfDay: List<Int>, today: Long) {
        val updated = old.copy(name = name.trim(), dose = dose.trim(), timesOfDay = timesOfDay.sorted())
        if (old.startDay >= today) {
            dao.updateMedicine(updated)
        } else {
            val newId = db.withTransaction {
                dao.updateMedicine(old.copy(endDay = today - 1))
                val inserted = dao.insertMedicine(updated.copy(id = 0, startDay = today, endDay = null))
                db.doseDao().moveLogs(old.id, inserted, fromDay = today)  // keep doses already ticked today
                inserted
            }
            onMedicineReplaced(old.id, newId)
        }
    }

    suspend fun removeMedicine(item: MedicineEntity, today: Long) {
        if (item.startDay >= today) dao.deleteMedicine(item.id) else dao.updateMedicine(item.copy(endDay = today - 1))
    }
}
