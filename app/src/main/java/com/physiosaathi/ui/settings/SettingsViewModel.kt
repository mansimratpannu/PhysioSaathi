package com.physiosaathi.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AuthResult
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.data.db.AccountEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.ui.theme.ThemeChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class SettingsViewModel(
    private val appContext: Context,
    private val repo: SettingsRepository,
    private val database: PhysioDatabase,
    private val accounts: AccountRepository,
    private val sync: SyncRepository,
) : ViewModel() {

    /** The signed-in account, or null where the app was set up before accounts existed. */
    val account: StateFlow<AccountEntity?> = accounts.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _backup = MutableStateFlow(BackupUiState())
    val backup: StateFlow<BackupUiState> = _backup.asStateFlow()

    init {
        viewModelScope.launch {
            _backup.value = _backup.value.copy(
                serverAddress = sync.serverAddress(),
                lastSyncedAt = repo.lastSyncedAt(),
            )
        }
    }

    fun setServerAddress(url: String) {
        _backup.value = _backup.value.copy(serverAddress = url, outcome = null)
    }

    fun setBackupPassword(value: String) {
        // Held in this ViewModel for as long as the screen is open and nowhere else. It is
        // needed to get a token from the server and is not worth storing to save a patient
        // one piece of typing a month.
        _backup.value = _backup.value.copy(password = value, outcome = null)
    }

    fun saveServerAddress() = viewModelScope.launch { sync.setServerAddress(_backup.value.serverAddress) }

    /** Works out whether to send or fetch, and says so if the patient has to decide. */
    fun backUpNow(email: String) = runSync(email) { sync.sync(email, _backup.value.password) }

    fun keepThisPhone(email: String) = runSync(email) { sync.forceUpload(email, _backup.value.password) }

    fun useTheBackup(email: String) = runSync(email) { sync.forceRestore(email, _backup.value.password) }

    fun deleteBackup(email: String) = runSync(email) { sync.deleteBackup(email, _backup.value.password) }

    fun deleteAccount(email: String) = runSync(email) { sync.deleteAccount(email, _backup.value.password) }

    private fun runSync(email: String, block: suspend () -> SyncOutcome) {
        if (_backup.value.busy || email.isBlank()) return
        _backup.value = _backup.value.copy(busy = true, outcome = null)
        viewModelScope.launch {
            sync.setServerAddress(_backup.value.serverAddress)
            val outcome = block()
            _backup.value = _backup.value.copy(
                busy = false,
                outcome = outcome,
                lastSyncedAt = repo.lastSyncedAt(),
            )
        }
    }

    private val _passwordChange = MutableStateFlow<PasswordChangeState>(PasswordChangeState.Idle)
    val passwordChange: StateFlow<PasswordChangeState> = _passwordChange.asStateFlow()

    fun signOut(onDone: () -> Unit) = viewModelScope.launch {
        // The token goes with the sign-out. The backup on the server stays where it is.
        sync.forgetToken()
        accounts.signOut()
        onDone()
    }

    fun changePassword(current: String, new: String, repeat: String) {
        if (_passwordChange.value == PasswordChangeState.Busy) return
        _passwordChange.value = PasswordChangeState.Busy
        viewModelScope.launch {
            _passwordChange.value = when (val result = accounts.changePassword(current, new, repeat)) {
                AuthResult.Ok -> PasswordChangeState.Changed
                is AuthResult.Invalid -> PasswordChangeState.Problems(result.problems)
                else -> PasswordChangeState.WrongPassword
            }
        }
    }

    fun dismissPasswordChange() {
        _passwordChange.value = PasswordChangeState.Idle
    }

    /** null until the settings have been loaded from disk. */
    val settings: StateFlow<UserSettings?> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun saveDetails(name: String, doctor: String, visit: LocalDate?) = viewModelScope.launch {
        repo.updatePatientDetails(name, doctor, visit)
    }

    fun setTheme(choice: ThemeChoice) = viewModelScope.launch { repo.setTheme(choice) }

    fun setBackupAllowed(allowed: Boolean) = viewModelScope.launch { repo.setBackupAllowed(allowed) }

    fun setUseFrontCamera(front: Boolean) = viewModelScope.launch { repo.setUseFrontCamera(front) }

    fun setSoundOn(on: Boolean) = viewModelScope.launch { repo.setSoundOn(on) }

    fun setVoiceOn(on: Boolean) = viewModelScope.launch { repo.setVoiceOn(on) }

    fun setBreathingCues(on: Boolean) = viewModelScope.launch { repo.setBreathingCues(on) }

    fun setProfile(profile: PatientProfile) = viewModelScope.launch { repo.setProfile(profile) }

    fun setStepGoal(steps: Int) = viewModelScope.launch { repo.setStepGoal(steps) }

    fun setStrideCm(stride: Float?) = viewModelScope.launch { repo.setStrideCm(stride) }

    fun setReportInEnglish(english: Boolean) = viewModelScope.launch { repo.setReportInEnglish(english) }

    fun setExerciseRemindersOn(on: Boolean) = viewModelScope.launch { repo.setExerciseRemindersOn(on) }

    fun setMedicineRemindersOn(on: Boolean) = viewModelScope.launch { repo.setMedicineRemindersOn(on) }

    fun setExerciseReminderTimes(times: List<Int>) = viewModelScope.launch { repo.setExerciseReminderTimes(times) }

    /** Deletes all data on this phone: the database (plan, history), the settings and any saved report. */
    fun clearAll(onDone: () -> Unit) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            database.clearAllTables()
            ReportFiles.deleteAll(appContext)
        }
        repo.clear()
        // The backup token too. clearAllTables() takes the account and repo.clear() takes the
        // settings, but a token already in memory would outlive both, and the privacy policy
        // says clearing removes everything the app holds. It should be true, not nearly true.
        sync.forgetToken()
        onDone()
    }

    companion object {
        val Factory = physioViewModelFactory { SettingsViewModel(it.appContext, it.settingsRepository, it.database, it.accountRepository, it.syncRepository) }
    }
}

/** How the change-password form is doing. */
sealed interface PasswordChangeState {
    data object Idle : PasswordChangeState
    data object Busy : PasswordChangeState
    data object Changed : PasswordChangeState
    data object WrongPassword : PasswordChangeState
    data class Problems(val problems: List<CredentialProblem>) : PasswordChangeState
}

/** The backup section of Settings, while somebody is using it. */
data class BackupUiState(
    val serverAddress: String = "",
    /** Never saved anywhere. See [SettingsViewModel.setBackupPassword]. */
    val password: String = "",
    val busy: Boolean = false,
    val outcome: SyncOutcome? = null,
    val lastSyncedAt: Long? = null,
) {
    val ready: Boolean get() = serverAddress.isNotBlank() && password.isNotBlank() && !busy
}
