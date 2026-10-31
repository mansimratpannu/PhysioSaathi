package com.physiosaathi.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The three onboarding pages, in order. */
enum class OnboardingStep { DISCLAIMER, LANGUAGE, DETAILS }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.DISCLAIMER,
    val patientName: String = "",
    val doctorName: String = "",
    val nextVisit: LocalDate? = null,
    val showNameError: Boolean = false,
)

/**
 * Holds what the user typed during onboarding.
 * Because it is a ViewModel, the typed text survives the screen being recreated
 * when the language changes.
 */
class OnboardingViewModel(private val settings: SettingsRepository) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    fun next() = _state.update { s ->
        val nextStep = OnboardingStep.entries.getOrElse(s.step.ordinal + 1) { s.step }
        s.copy(step = nextStep)
    }

    fun back() = _state.update { s ->
        s.copy(step = OnboardingStep.entries.getOrElse(s.step.ordinal - 1) { s.step })
    }

    fun setPatientName(v: String) = _state.update { it.copy(patientName = v, showNameError = false) }
    fun setDoctorName(v: String) = _state.update { it.copy(doctorName = v) }
    fun setNextVisit(v: LocalDate?) = _state.update { it.copy(nextVisit = v) }

    /** Saves everything. Calls [onDone] only if the patient's name was filled in. */
    fun finish(onDone: () -> Unit) {
        val s = _state.value
        if (s.patientName.isBlank()) {
            _state.update { it.copy(showNameError = true) }
            return
        }
        viewModelScope.launch {
            settings.completeOnboarding(s.patientName, s.doctorName, s.nextVisit)
            onDone()
        }
    }

    companion object {
        val Factory = physioViewModelFactory { OnboardingViewModel(it.settingsRepository) }
    }
}
