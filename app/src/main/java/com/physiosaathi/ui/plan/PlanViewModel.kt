package com.physiosaathi.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the user filled in the exercise editor. */
data class ExerciseDraft(
    val exerciseId: String,
    val side: Side,
    val sets: Int = 2,
    val repsPerSet: Int = 10,
    val timesPerDay: Int = 2,
)

class PlanViewModel(private val plan: PlanRepository) : ViewModel() {

    /** Exercises in the current plan (ended ones are hidden). */
    val exercises: StateFlow<List<PlanExerciseEntity>> = plan.exercises
        .map { list -> list.filter { it.endDay == null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** True if the same exercise on the same side is already in the plan (other than [editing]). */
    fun isDuplicate(draft: ExerciseDraft, editing: PlanExerciseEntity?): Boolean =
        exercises.value.any { it.id != editing?.id && it.exerciseId == draft.exerciseId && it.side == draft.side }

    fun save(draft: ExerciseDraft, editing: PlanExerciseEntity?) = viewModelScope.launch {
        val today = todayEpochDay()
        if (editing == null) {
            plan.addExercise(draft.exerciseId, draft.side, draft.sets, draft.repsPerSet, draft.timesPerDay, today)
        } else {
            plan.editExercise(editing, draft.side, draft.sets, draft.repsPerSet, draft.timesPerDay, today)
        }
    }

    fun remove(item: PlanExerciseEntity) = viewModelScope.launch { plan.removeExercise(item, todayEpochDay()) }

    /** A doctor's own exercise, counted by tapping. False if the name is empty. */
    fun addCustom(name: String, sets: Int, repsPerSet: Int, timesPerDay: Int): Boolean {
        val id = com.physiosaathi.domain.CustomExercise.idFor(name) ?: return false
        viewModelScope.launch {
            plan.addExercise(id, Side.EITHER, sets, repsPerSet, timesPerDay, todayEpochDay())
        }
        return true
    }

    /** Medicines in the current plan (ended ones are hidden). */
    val medicines: StateFlow<List<MedicineEntity>> = plan.medicines
        .map { list -> list.filter { it.endDay == null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveMedicine(name: String, dose: String, times: List<Int>, editing: MedicineEntity?) = viewModelScope.launch {
        val today = todayEpochDay()
        if (editing == null) plan.addMedicine(name, dose, times, today) else plan.editMedicine(editing, name, dose, times, today)
    }

    fun removeMedicine(item: MedicineEntity) = viewModelScope.launch { plan.removeMedicine(item, todayEpochDay()) }

    companion object {
        val Factory = physioViewModelFactory { PlanViewModel(it.planRepository) }
    }
}
