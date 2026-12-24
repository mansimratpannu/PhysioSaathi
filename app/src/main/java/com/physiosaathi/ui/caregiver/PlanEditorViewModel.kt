package com.physiosaathi.ui.caregiver

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.domain.CustomExercise
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanChanges
import com.physiosaathi.domain.PlanExercise
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.domain.PlanProblem
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A doctor writing the plan of one patient.
 *
 * One of these belongs to one patient for as long as it lives, so a half-written plan can never
 * be sent to somebody else. It starts from what the patient has now, because the plan it sends
 * takes the place of all of it: whatever is not in here stops. For the same reason nothing can
 * be written until what they have now has been loaded.
 */
class PlanEditorViewModel(
    private val caregiver: CaregiverRepository,
    private val patient: LinkedPatient,
) : ViewModel() {

    private val _state = MutableStateFlow(PlanEditorState())
    val state: StateFlow<PlanEditorState> = _state.asStateFlow()

    init {
        load()
    }

    /** Starts over from what the patient has now, dropping anything not sent. */
    fun load() {
        if (_state.value.busy) return
        _state.value = PlanEditorState(busy = true)
        viewModelScope.launch {
            _state.value = when (val stored = caregiver.patientPlan(patient.email)) {
                is CaregiverResult.Ok -> stored.value?.plan?.let { ready(it, stored.value.rev) }
                    ?: fromTheirPhone(stored.value?.rev ?: 0)
                is CaregiverResult.Failed -> PlanEditorState(error = stored.kind)
                else -> PlanEditorState(error = SyncErrorKind.SIGNED_OUT)
            }
        }
    }

    /** No plan from a doctor yet, so start from what the patient's own phone last saved. */
    private suspend fun fromTheirPhone(rev: Int): PlanEditorState =
        when (val saved = caregiver.patientSnapshot(patient)) {
            is CaregiverResult.Ok -> with(saved.value.snapshot) {
                ready(DoctorPlan.from(planExercises, medicines, todayEpochDay()), rev).copy(notYetSent = true)
            }
            is CaregiverResult.Failed ->
                if (saved.kind == SyncErrorKind.NO_BACKUP_THERE) ready(DoctorPlan(), rev).copy(notYetSent = true)
                else PlanEditorState(error = saved.kind)
            else -> PlanEditorState(error = SyncErrorKind.SIGNED_OUT)
        }

    private fun ready(plan: DoctorPlan, rev: Int) =
        PlanEditorState(loaded = true, rev = rev, before = plan, plan = plan)

    private fun edit(change: (DoctorPlan) -> DoctorPlan) = _state.update {
        if (!it.loaded || it.busy) it else it.copy(plan = change(it.plan), problem = null, error = null)
    }

    fun setNote(note: String) = edit { it.copy(note = note) }

    /** One-sided exercises are added for the left, or for the right if the left is there. */
    fun addExercise(exerciseId: String) = edit { plan ->
        val taken = plan.exercises.filter { it.exerciseId == exerciseId }.map { it.side }
        val sides = if (Exercises.byId(exerciseId)?.oneSided == true) listOf(Side.LEFT, Side.RIGHT) else listOf(Side.EITHER)
        val side = sides.firstOrNull { it !in taken } ?: return@edit plan
        plan.copy(exercises = plan.exercises + PlanExercise(exerciseId, side, holdSeconds = Exercises.holdSeconds(exerciseId, null)))
    }

    /** An exercise the app does not have, by name. The patient counts it by tapping. */
    fun addCustomExercise(name: String) {
        CustomExercise.idFor(name)?.let(::addExercise)
    }

    fun changeExercise(index: Int, exercise: PlanExercise) = edit { plan ->
        plan.copy(exercises = plan.exercises.mapIndexed { i, old -> if (i == index) exercise else old })
    }

    fun removeExercise(index: Int) = edit { plan ->
        plan.copy(exercises = plan.exercises.filterIndexed { i, _ -> i != index })
    }

    /** Adds [medicine], or puts it in the place of the one at [index]. */
    fun saveMedicine(index: Int?, medicine: PlanMedicine) = edit { plan ->
        plan.copy(
            medicines = if (index == null) plan.medicines + medicine
            else plan.medicines.mapIndexed { i, old -> if (i == index) medicine else old },
        )
    }

    fun removeMedicine(index: Int) = edit { plan ->
        plan.copy(medicines = plan.medicines.filterIndexed { i, _ -> i != index })
    }

    /** Checks the plan and asks the doctor to look once more. Nothing is sent yet. */
    fun review() = _state.update {
        val problem = it.plan.problem()
        it.copy(problem = problem, confirming = problem == null && it.loaded && !it.busy)
    }

    fun dismissReview() = _state.update { it.copy(confirming = false) }

    fun send() {
        val current = _state.value
        if (!current.confirming || current.busy) return
        _state.update { it.copy(confirming = false, busy = true, error = null) }
        viewModelScope.launch {
            val result = caregiver.sendPlan(patient.email, current.plan, current.rev)
            _state.update {
                when (result) {
                    is CaregiverResult.Ok -> it.copy(busy = false, sent = result.value, before = it.plan)
                    is CaregiverResult.Failed -> it.copy(busy = false, error = result.kind)
                    else -> it.copy(busy = false, error = SyncErrorKind.SIGNED_OUT)
                }
            }
        }
    }

    companion object {
        fun factory(patient: LinkedPatient) = physioViewModelFactory {
            PlanEditorViewModel(it.caregiverRepository, patient)
        }
    }
}

data class PlanEditorState(
    /** Loading or sending. */
    val busy: Boolean = false,
    /** What the patient has now is known, so the plan can be written. */
    val loaded: Boolean = false,
    /** The version this was started from. */
    val rev: Int = 0,
    /** What the patient has now. */
    val before: DoctorPlan = DoctorPlan(),
    /** [before] came from the patient's own phone, not from a doctor. */
    val notYetSent: Boolean = false,
    val plan: DoctorPlan = DoctorPlan(),
    val problem: PlanProblem? = null,
    val error: SyncErrorKind? = null,
    /** Asking once more before sending, because it starts by itself. */
    val confirming: Boolean = false,
    /** Set once it has been sent, which is when the page closes. */
    val sent: StoredPlan? = null,
) {
    /** What the patient typed in themselves may be sent as it is: that makes it the doctor's. */
    val canSend: Boolean get() = loaded && !busy && (plan != before || notYetSent)

    val hasUnsentChanges: Boolean get() = loaded && sent == null && plan != before

    /** What the patient does or takes now that this plan ends. */
    val stoppedExercises: List<PlanExercise>
        get() = PlanChanges.stoppedExercises(before, plan)
    val stoppedMedicines: List<PlanMedicine>
        get() = PlanChanges.stoppedMedicines(before, plan)
}
