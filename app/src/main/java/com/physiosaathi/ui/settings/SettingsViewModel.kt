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
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.sync.GoogleBackup
import com.physiosaathi.sync.GoogleBackupStep
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.account.GoogleProblem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.sync.CaregiverRepository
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
    private val google: GoogleAccounts,
    // Nullable only so tests that build this ViewModel without the family feature
    // still compile; the factory always passes the real one. It is used to forget
    // the family-member session when this phone signs out or is cleared.
    private val caregiver: CaregiverRepository? = null,
) : ViewModel() {

    /** Holds a Google id token only while the patient decides about an older password account. */
    private val googleBackup = GoogleBackup(sync::hasSession)

    /** The signed-in account, or null where the app was set up before accounts existed. */
    val account: StateFlow<AccountEntity?> = accounts.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _backup = MutableStateFlow(BackupUiState())
    val backup: StateFlow<BackupUiState> = _backup.asStateFlow()

    /** Result of the last export/import file action, as a string resource. */
    private val _exportMessage = MutableStateFlow<Int?>(null)
    val exportMessage: StateFlow<Int?> = _exportMessage.asStateFlow()

    fun exportToFile(context: Context, uri: android.net.Uri, password: String) {
        viewModelScope.launch {
            _exportMessage.value = try {
                val text = sync.exportEncrypted(password.toCharArray())
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("no output stream")
                }
                com.physiosaathi.R.string.export_done
            } catch (e: Exception) {
                com.physiosaathi.R.string.export_failed
            }
        }
    }

    fun importFromFile(context: Context, uri: android.net.Uri, password: String) {
        viewModelScope.launch {
            _exportMessage.value = try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    } ?: error("no input stream")
                }
                if (sync.importEncrypted(text, password.toCharArray())) {
                    com.physiosaathi.R.string.import_done
                } else {
                    com.physiosaathi.R.string.import_failed
                }
            } catch (e: Exception) {
                com.physiosaathi.R.string.import_failed
            }
        }
    }

    init {
        viewModelScope.launch {
            _backup.value = _backup.value.copy(
                serverAddress = sync.serverAddress(),
                lastSyncedAt = repo.lastSyncedAt(),
            )
        }
        viewModelScope.launch {
            // A Google account has no password to type here: Google proves the backup is theirs.
            accounts.account.collect { a ->
                _backup.update { it.copy(googleAccount = a?.googleSubject != null) }
            }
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

    fun setAccountPassword(value: String) {
        // The older password account's password, typed to join it to Google. Held like the
        // backup password above: in this ViewModel, for as long as the screen is open.
        _backup.update { it.copy(accountPassword = value, accountPasswordError = null) }
    }

    /**
     * Works out whether to send or fetch, and says so if the patient has to decide.
     *
     * Each of these takes the Activity, not because a password account needs it but because a
     * Google one may have to open the Google sheet for a fresh id token, and the sheet has to be
     * shown over something.
     */
    fun backUpNow(activityContext: Context) = runSync(activityContext) { sync.sync(it) }

    fun keepThisPhone(activityContext: Context) = runSync(activityContext) { sync.forceUpload(it) }

    fun useTheBackup(activityContext: Context) = runSync(activityContext) { sync.forceRestore(it) }

    fun deleteBackup(activityContext: Context) = runSync(activityContext) { sync.deleteBackup(it) }

    fun deleteAccount(activityContext: Context) = runSync(activityContext) { sync.deleteAccount(it) }

    /** Joins the older password account to Google with the password just typed, keeping its backup. */
    fun joinWithPassword() = runGoogleChoice { googleBackup.joinWithPassword(_backup.value.accountPassword) }

    /** Deletes the older password account and its backup, then carries on. Asked about first. */
    fun startFresh() = runGoogleChoice { googleBackup.startFresh() }

    /** Leaves the older account alone. Nothing was sent; the held Google token is dropped. */
    fun cancelGoogleChoice() {
        googleBackup.cancel()
        _backup.update { it.copy(choosingAccount = false, accountPassword = "", accountPasswordError = null) }
    }

    fun dismissGoogleProblem() = _backup.update { it.copy(googleProblem = null) }

    private fun runSync(activityContext: Context, action: suspend (ServerCredential) -> SyncOutcome) {
        if (_backup.value.busy) return
        _backup.update {
            it.copy(
                busy = true,
                outcome = null,
                googleProblem = null,
                choosingAccount = false,
                accountPasswordError = null,
            )
        }
        viewModelScope.launch {
            sync.setServerAddress(_backup.value.serverAddress)
            val me = accounts.account.first()
            if (me == null) {
                _backup.update { it.copy(busy = false) }
                return@launch
            }
            val subject = me.googleSubject
            if (subject == null) {
                finish(action(ServerCredential.Password(me.email, _backup.value.password)))
            } else {
                apply(googleBackup.start(subject, { google.signIn(activityContext) }, action))
            }
        }
    }

    private fun runGoogleChoice(block: suspend () -> GoogleBackupStep) {
        if (_backup.value.busy) return
        _backup.update { it.copy(busy = true, accountPasswordError = null) }
        viewModelScope.launch { apply(block()) }
    }

    private suspend fun apply(step: GoogleBackupStep) = when (step) {
        is GoogleBackupStep.Done -> finish(step.outcome)
        GoogleBackupStep.Cancelled -> _backup.update { it.copy(busy = false) }
        is GoogleBackupStep.SheetFailed -> _backup.update {
            it.copy(
                busy = false,
                googleProblem = if (step.noAccountOnPhone) GoogleProblem.NO_ACCOUNT else GoogleProblem.FAILED,
            )
        }
        is GoogleBackupStep.NeedsAccountPassword -> _backup.update {
            it.copy(busy = false, choosingAccount = true, accountPasswordError = step.error)
        }
    }

    private suspend fun finish(outcome: SyncOutcome) {
        // A successful manual backup is also the moment automatic backup gets its
        // sign-in and its alarm, if it is on.
        if (outcome is SyncOutcome.UploadedAt || outcome == SyncOutcome.AlreadyUpToDate ||
            outcome == SyncOutcome.Restored
        ) {
            // Scheduling must never wedge the screen in its busy state.
            runCatching { com.physiosaathi.sync.AutoBackupScheduler.reschedule(appContext) }
        }
        val last = repo.lastSyncedAt()
        _backup.update {
            it.copy(
                busy = false,
                outcome = outcome,
                lastSyncedAt = last,
                choosingAccount = false,
                accountPassword = "",
            )
        }
    }

    private val _passwordChange = MutableStateFlow<PasswordChangeState>(PasswordChangeState.Idle)
    val passwordChange: StateFlow<PasswordChangeState> = _passwordChange.asStateFlow()

    fun signOut(onDone: () -> Unit) = viewModelScope.launch {
        // The token goes with the sign-out. The backup on the server stays where it is.
        sync.forgetToken()
        googleBackup.cancel()
        // The family-member session and its saved copies go too: signing out is this
        // phone changing hands, and it must not keep following somebody's recovery.
        caregiver?.clearLocal()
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

    fun setBackupAllowed(allowed: Boolean) = viewModelScope.launch {
        repo.setBackupAllowed(allowed)
        if (!allowed) {
            // Nothing may leave the phone: the stored token goes and the alarm is cancelled.
            sync.setAutoBackupOn(false)
            com.physiosaathi.sync.AutoBackupScheduler.cancel(appContext)
        }
    }

    fun setAutoBackupOn(on: Boolean) = viewModelScope.launch {
        sync.setAutoBackupOn(on)
        if (on) com.physiosaathi.sync.AutoBackupScheduler.reschedule(appContext)
        else com.physiosaathi.sync.AutoBackupScheduler.cancel(appContext)
    }

    fun setUseFrontCamera(front: Boolean) = viewModelScope.launch { repo.setUseFrontCamera(front) }

    fun setSoundOn(on: Boolean) = viewModelScope.launch { repo.setSoundOn(on) }

    fun setVoiceOn(on: Boolean) = viewModelScope.launch { repo.setVoiceOn(on) }

    fun setBreathingCues(on: Boolean) = viewModelScope.launch { repo.setBreathingCues(on) }

    fun setAnimationsOn(on: Boolean) = viewModelScope.launch { repo.setAnimationsOn(on) }

    fun setTextSize(size: com.physiosaathi.ui.theme.TextSize) =
        viewModelScope.launch { repo.setTextSize(size) }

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
        googleBackup.cancel()
        // The caregiver cache is files, not tables or settings, so neither clear above
        // touches it. Without this, "clear all data" would leave a patient's saved
        // progress on a phone that claims to hold nothing.
        caregiver?.clearLocal()
        onDone()
    }

    companion object {
        val Factory = physioViewModelFactory { SettingsViewModel(it.appContext, it.settingsRepository, it.database, it.accountRepository, it.syncRepository, it.googleAccounts, it.caregiverRepository) }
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
    /** Signed in with Google: no password box, the Google sheet proves who they are instead. */
    val googleAccount: Boolean = false,
    /** The Google sheet itself failed, before anything reached the server. */
    val googleProblem: GoogleProblem? = null,
    /**
     * The server has an older account made with a password under this Google email, and the
     * patient is choosing: type its password to join it, or start fresh.
     */
    val choosingAccount: Boolean = false,
    /** That older account's password. Never saved anywhere. */
    val accountPassword: String = "",
    /** Why the last try at that password did not work: wrong, or too many tries. */
    val accountPasswordError: SyncErrorKind? = null,
) {
    val ready: Boolean
        get() = serverAddress.isNotBlank() && (googleAccount || password.isNotBlank()) && !busy
}
