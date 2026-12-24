package com.physiosaathi.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.sync.SyncRepository
import kotlinx.coroutines.flow.first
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
/**
 * The order of these entries IS the order of the pages: [next] and [back] walk the ordinals.
 *
 * ACCOUNT follows LANGUAGE. Somebody replacing a
 * lost phone should not answer a page of questions about their injury and only then be told
 * their old answers could have come back -- recovery overwrites everything they just typed.
 * LANGUAGE comes first so the account page uses the selected language.
 */
enum class OnboardingStep { LANGUAGE, ACCOUNT, GOAL, DETAILS, ABOUT_YOU, DOCTOR, PERMISSIONS }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.LANGUAGE,
    val patientName: String = "",
    val doctorName: String = "",
    val nextVisit: LocalDate? = null,
    val showNameError: Boolean = false,
    /** Everything the questions collect, built up as the pages go by and saved at the end. */
    val profile: PatientProfile = PatientProfile(),
    /** For the doctor to add them by. Null until it has been fetched. */
    val shareId: String? = null,
    /** Logged in, so the login page is behind them and is not shown again. */
    val signedIn: Boolean = false,
    /**
     * Their records came with the account, so every question here is already answered:
     * [OnboardingViewModel.finish] must not write empty answers over them.
     */
    val recovered: Boolean = false,
) {
    /** The goal decides which later questions and which permissions are worth showing. */
    val goal: Goal? get() = profile.goal
}

/**
 * Holds what the user typed during onboarding.
 * Because it is a ViewModel, the typed text survives the screen being recreated
 * when the language changes.
 */
class OnboardingViewModel(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val sync: SyncRepository,
    private val caregiver: CaregiverRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    init {
        // Setup left half done, or started from the login page: carry on past the login.
        viewModelScope.launch { if (accounts.session() == AccountRole.PATIENT) continueSignedIn() }
    }

    /** They are logged in: on to the questions, or past them if the account had the answers. */
    fun loginFinished() {
        viewModelScope.launch { continueSignedIn() }
    }

    private suspend fun continueSignedIn() {
        val name = accounts.displayName.first().orEmpty()
        val recovered = sync.phoneHasRecords()
        _state.update {
            it.copy(
                step = if (recovered) OnboardingStep.PERMISSIONS else OnboardingStep.GOAL,
                signedIn = true,
                recovered = recovered,
                patientName = it.patientName.ifBlank { name },
            )
        }
        loadShareId()
    }

    /** Again when the page that shows it opens, in case there was no connection the first time. */
    fun loadShareId() {
        if (_state.value.shareId != null) return
        viewModelScope.launch {
            val id = caregiver.patientShareId()
            if (id is CaregiverResult.Ok) _state.update { it.copy(shareId = id.value) }
        }
    }

    fun next() = _state.update { s ->
        val nextStep = when {
            s.step == OnboardingStep.LANGUAGE && s.recovered -> OnboardingStep.PERMISSIONS
            s.step == OnboardingStep.LANGUAGE && s.signedIn -> OnboardingStep.GOAL
            else -> OnboardingStep.entries.getOrElse(s.step.ordinal + 1) { s.step }
        }
        s.copy(step = nextStep)
    }

    fun back() = _state.update { s ->
        val previous = OnboardingStep.entries.getOrElse(s.step.ordinal - 1) { s.step }
        // The login page is not gone back to once somebody is logged in, and recovered records
        // leave no questions in between either.
        val step = if (s.recovered || (previous == OnboardingStep.ACCOUNT && s.signedIn)) {
            OnboardingStep.LANGUAGE
        } else {
            previous
        }
        s.copy(step = step)
    }

    fun setGoal(goal: Goal) = _state.update { it.copy(profile = it.profile.copy(goal = goal)) }

    fun setProfile(profile: PatientProfile) = _state.update { it.copy(profile = profile) }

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

        // A recovered phone already holds the real name, profile, plan and history. Running the
        // ordinary finish would write the empty profile these pages collected straight over the
        // restored one.
        if (s.recovered) {
            viewModelScope.launch {
                settings.markOnboardingDone()
                onDone()
            }
            return
        }

        if (s.patientName.isBlank()) {
            _state.update { it.copy(step = OnboardingStep.DETAILS, showNameError = true) }
            return
        }
        viewModelScope.launch {
            settings.completeOnboarding(s.patientName, s.doctorName, s.nextVisit, s.profile)
            onDone()
        }
    }

    companion object {
        val Factory = physioViewModelFactory {
            OnboardingViewModel(it.settingsRepository, it.accountRepository, it.syncRepository, it.caregiverRepository)
        }
    }
}
