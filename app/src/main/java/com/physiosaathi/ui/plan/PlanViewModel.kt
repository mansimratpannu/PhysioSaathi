package com.physiosaathi.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.sync.storedDoctorPlan
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import com.physiosaathi.util.todayFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PlanUiState(
    val loading: Boolean = true,
    /** The doctor's latest plan, or null while no doctor has sent one. */
    val fromDoctor: StoredPlan? = null,
    /** What is in force on this phone, whoever put it there. */
    val exercises: List<PlanExerciseEntity> = emptyList(),
    val medicines: List<MedicineEntity> = emptyList(),
    /** How many times each exercise on today's plan has been done today, by its id. */
    val doneToday: Map<Long, Int> = emptyMap(),
    /** For a doctor to add this patient by. */
    val shareId: String? = null,
) {
    val isEmpty: Boolean get() = exercises.isEmpty() && medicines.isEmpty()

    /**
     * Things typed in here before plans came from the doctor. They can be taken away, but not
     * changed or added to, and the doctor's first plan takes the place of all of them.
     */
    val isOwnOldPlan: Boolean get() = !loading && fromDoctor == null && !isEmpty
}

/** The patient's plan, to read. Only the doctor writes it (see DoctorPlanSync). */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModel(
    private val plan: PlanRepository,
    history: HistoryRepository,
    settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<PlanUiState> = combine(
        settings.storedDoctorPlan,
        plan.exercises,
        plan.medicines,
        todayFlow().flatMapLatest { history.observeDay(it) },
        settings.shareId,
    ) { stored, exercises, medicines, today, shareId ->
        PlanUiState(
            loading = false,
            fromDoctor = stored,
            exercises = exercises.filter { it.endDay == null },
            medicines = medicines.filter { it.endDay == null },
            doneToday = today.exercises.associate { it.item.id to it.done },
            shareId = shareId,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanUiState())

    fun remove(item: PlanExerciseEntity) = viewModelScope.launch {
        if (state.value.isOwnOldPlan) plan.removeExercise(item, todayEpochDay())
    }

    fun removeMedicine(item: MedicineEntity) = viewModelScope.launch {
        if (state.value.isOwnOldPlan) plan.removeMedicine(item, todayEpochDay())
    }

    companion object {
        val Factory = physioViewModelFactory { PlanViewModel(it.planRepository, it.historyRepository, it.settingsRepository) }
    }
}
