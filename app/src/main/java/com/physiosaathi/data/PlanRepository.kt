package com.physiosaathi.data

import androidx.room.withTransaction
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanChanges
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import kotlinx.coroutines.flow.Flow

/**
 * The patient's plan: the exercises and medicines their doctor gave them.
 * Edits keep history (see Entities.kt): changes apply from today onwards.
 */
class PlanRepository(private val db: PhysioDatabase) {
    private val dao = db.planDao()

    val exercises: Flow<List<PlanExerciseEntity>> = dao.observeExercises()
    val medicines: Flow<List<MedicineEntity>> = dao.observeMedicines()

    /**
     * Makes the plan on this phone the same as [wanted], all of it or none of it, and says what
     * that changed. Doing it again changes nothing.
     */
    suspend fun follow(wanted: DoctorPlan, today: Long, knownExerciseIds: Set<String>): PlanChanges =
        db.withTransaction {
            val changes = PlanChanges.between(
                dao.getExercises(), dao.getMedicines(), wanted, today, knownExerciseIds,
            )
            changes.endExercises.forEach { removeExercise(it, today) }
            changes.changeExercises.forEach { (old, new) ->
                editExercise(old, new.side, new.sets, new.reps, new.timesPerDay, new.holdSeconds, today)
            }
            changes.addExercises.forEach {
                addExercise(it.exerciseId, it.side, it.sets, it.reps, it.timesPerDay, it.holdSeconds, today)
            }
            changes.endMedicines.forEach { removeMedicine(it, today) }
            changes.changeMedicines.forEach { (old, new) ->
                editMedicine(old, new.name, new.dose, new.times, today)
            }
            changes.addMedicines.forEach { addMedicine(it.name, it.dose, it.times, today) }
            changes
        }

    suspend fun addExercise(
        exerciseId: String, side: Side, sets: Int, repsPerSet: Int, timesPerDay: Int, holdSeconds: Int?, today: Long,
    ) {
        dao.insertExercise(PlanExerciseEntity(exerciseId = exerciseId, side = side, sets = sets, repsPerSet = repsPerSet, timesPerDay = timesPerDay, startDay = today, holdSeconds = holdSeconds))
    }

    suspend fun editExercise(
        old: PlanExerciseEntity, side: Side, sets: Int, repsPerSet: Int, timesPerDay: Int, holdSeconds: Int?, today: Long,
    ) {
        val updated = old.copy(side = side, sets = sets, repsPerSet = repsPerSet, timesPerDay = timesPerDay, holdSeconds = holdSeconds)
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

    /** Ends any exercise the app has since deleted. Past days keep it, so their totals do not change. */
    suspend fun endDeleted(today: Long) = db.withTransaction {
        dao.getExercises()
            .filter { it.exerciseId in Exercises.DELETED && it.activeOn(today) }
            .forEach { removeExercise(it, today) }
    }

    suspend fun addMedicine(name: String, dose: String, timesOfDay: List<Int>, today: Long) {
        dao.insertMedicine(MedicineEntity(name = name.trim(), dose = dose.trim(), timesOfDay = timesOfDay.sorted(), startDay = today))
    }

    suspend fun editMedicine(old: MedicineEntity, name: String, dose: String, timesOfDay: List<Int>, today: Long) {
        val updated = old.copy(name = name.trim(), dose = dose.trim(), timesOfDay = timesOfDay.sorted())
        if (old.startDay >= today) {
            dao.updateMedicine(updated)
        } else {
            db.withTransaction {
                dao.updateMedicine(old.copy(endDay = today - 1))
                val inserted = dao.insertMedicine(updated.copy(id = 0, startDay = today, endDay = null))
                db.doseDao().moveLogs(old.id, inserted, fromDay = today)  // keep doses already ticked today
            }
        }
    }

    suspend fun removeMedicine(item: MedicineEntity, today: Long) {
        if (item.startDay >= today) dao.deleteMedicine(item.id) else dao.updateMedicine(item.copy(endDay = today - 1))
    }
}
