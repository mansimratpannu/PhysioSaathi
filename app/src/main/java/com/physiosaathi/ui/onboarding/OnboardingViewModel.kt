package com.physiosaathi.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Dose
import com.physiosaathi.domain.PlannedExercise
import com.physiosaathi.domain.Planner
import com.physiosaathi.domain.StarterPlan
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The onboarding pages, in order.
 *
 * GOAL comes before everything the app asks about the person, because the answer decides what
 * is worth asking at all: somebody here to lose weight is not asked which knee is injured, and
 * is not asked for the camera until they first open a guided session.
 */
enum class OnboardingStep { DISCLAIMER, LANGUAGE, GOAL, DETAILS, ABOUT_YOU, PLAN, PERMISSIONS }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.DISCLAIMER,
    val patientName: String = "",
    val doctorName: String = "",
    val nextVisit: LocalDate? = null,
    val showNameError: Boolean = false,
    /** Everything the questions collect, built up as the pages go by and saved at the end. */
    val profile: PatientProfile = PatientProfile(),
    val plan: StarterPlanState = StarterPlanState(),
) {
    /** The goal decides which later questions and which permissions are worth showing. */
    val goal: Goal? get() = profile.goal
}

/**
 * The suggested plan while it is being looked at and changed.
 *
 * [items] starts as [StarterPlan.items] and is whatever the person has left it as. [declined]
 * means they chose to make their own instead, which is a different thing from having removed
 * every line: one is a decision, the other may be an accident, and only the decision skips
 * the plan entirely.
 */
data class StarterPlanState(
    val suggested: StarterPlan = StarterPlan(emptyList(), emptyList()),
    val items: List<PlannedExercise> = emptyList(),
    val declined: Boolean = false,
    /**
     * The answers this plan was built from, so stepping back a page and forward again does
     * not silently throw away numbers the person has just finished adjusting. The plan is
     * rebuilt only when the answers behind it actually changed.
     */
    val builtFrom: PatientProfile? = null,
)

/**
 * Holds what the user typed during onboarding.
 * Because it is a ViewModel, the typed text survives the screen being recreated
 * when the language changes.
 */
class OnboardingViewModel(
    private val settings: SettingsRepository,
    private val plan: PlanRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    fun next() = _state.update { s ->
        val nextStep = OnboardingStep.entries.getOrElse(s.step.ordinal + 1) { s.step }
        // The plan is built on the way in, from the answers as they stand at that moment --
        // not earlier, or it would be built before the questions were answered.
        val plan = if (nextStep == OnboardingStep.PLAN && s.plan.builtFrom != s.profile) {
            buildPlan(s.profile)
        } else {
            s.plan
        }
        s.copy(step = nextStep, plan = plan)
    }

    private fun buildPlan(profile: PatientProfile): StarterPlanState {
        val suggested = Planner.build(profile)
        return StarterPlanState(
            suggested = suggested,
            items = suggested.items,
            declined = false,
            builtFrom = profile,
        )
    }

    fun back() = _state.update { s ->
        s.copy(step = OnboardingStep.entries.getOrElse(s.step.ordinal - 1) { s.step })
    }

    fun setGoal(goal: Goal) = _state.update { it.copy(profile = it.profile.copy(goal = goal)) }

    fun setProfile(profile: PatientProfile) = _state.update { it.copy(profile = profile) }

    // ----- The suggested plan -------------------------------------------------------------

    fun setSets(index: Int, value: Int) = editDose(index) { it.copy(sets = value) }

    fun setReps(index: Int, value: Int) = editDose(index) { it.copy(repsPerSet = value) }

    fun setTimesPerDay(index: Int, value: Int) = editDose(index) { it.copy(timesPerDay = value) }

    private fun editDose(index: Int, change: (Dose) -> Dose) = _state.update { s ->
        val items = s.plan.items.toMutableList()
        val item = items.getOrNull(index) ?: return@update s
        items[index] = item.copy(dose = change(item.dose))
        s.copy(plan = s.plan.copy(items = items))
    }

    fun removeFromPlan(index: Int) = _state.update { s ->
        s.copy(plan = s.plan.copy(items = s.plan.items.filterIndexed { i, _ -> i != index }))
    }

    /** Start with nothing and build it themselves. Not the same as having removed every line. */
    fun declinePlan() = _state.update { s ->
        s.copy(plan = s.plan.copy(items = emptyList(), declined = true))
    }

    /** Put the suggested plan back after removing lines, or after declining it. */
    fun restorePlan() = _state.update { s ->
        s.copy(plan = s.plan.copy(items = s.plan.suggested.items, declined = false))
    }

    fun setPatientName(v: String) = _state.update { it.copy(patientName = v, showNameError = false) }
    fun setDoctorName(v: String) = _state.update { it.copy(doctorName = v) }
    fun setNextVisit(v: LocalDate?) = _state.update { it.copy(nextVisit = v) }

    /**
     * Moves on from the details page, refusing only if the name is empty.
     *
     * The name is the one required answer in the whole of onboarding. The doctor and the next
     * visit are optional for everybody: most people here to lose weight or stay active have
     * neither, and someone recovering can still fill them in.
     */
    fun nextFromDetails() {
        if (_state.value.patientName.isBlank()) {
            _state.update { it.copy(showNameError = true) }
            return
        }
        next()
    }

    /** Saves everything and finishes. Called from the last page, after the permissions. */
    fun finish(onDone: () -> Unit) {
        val s = _state.value
        if (s.patientName.isBlank()) {
            _state.update { it.copy(step = OnboardingStep.DETAILS, showNameError = true) }
            return
        }
        viewModelScope.launch {
            settings.completeOnboarding(s.patientName, s.doctorName, s.nextVisit, s.profile)
            // Written one at a time through the ordinary repository, so a plan made here is
            // indistinguishable from one built by hand in the plan editor.
            val today = LocalDate.now().toEpochDay()
            s.plan.items.forEach { item ->
                plan.addExercise(
                    exerciseId = item.exercise.id,
                    side = item.side,
                    sets = item.dose.sets,
                    repsPerSet = item.dose.repsPerSet,
                    timesPerDay = item.dose.timesPerDay,
                    today = today,
                )
            }
            onDone()
        }
    }

    companion object {
        val Factory = physioViewModelFactory { OnboardingViewModel(it.settingsRepository, it.planRepository) }
    }
}
