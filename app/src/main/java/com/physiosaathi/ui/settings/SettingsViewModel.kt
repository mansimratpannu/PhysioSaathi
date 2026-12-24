package com.physiosaathi.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.sync.storedDoctorPlan
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.data.db.AccountEntity
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.account.PasswordResult
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
            _backup.update { it.copy(lastSyncedAt = repo.lastSyncedAt()) }
        }
        viewModelScope.launch {
            // An automatic save moves this on while the screen is open.
            repo.settings.map { it.lastAutoBackupAt }.distinctUntilChanged().collect {
                _backup.update { it.copy(lastSyncedAt = repo.lastSyncedAt()) }
            }
        }
    }

    /** Works out whether to send or fetch, and says so if the patient has to decide. */
    fun backUpNow() = runSync { sync.sync() }

    fun keepThisPhone() = runSync { sync.forceUpload() }

    fun useTheBackup() = runSync { sync.forceRestore() }

    fun deleteBackup() = runSync { sync.deleteBackup() }

    /** Deletes the account of somebody who logs in with a password, once they have typed it. */
    fun deleteAccount(password: String) = runSync {
        val me = accounts.account.first() ?: return@runSync SyncOutcome.Failed(SyncErrorKind.SIGNED_OUT)
        deleteAccount(ServerCredential.Password(me.email, password))
    }

    /** The same for somebody who logs in with Google, who chooses their account again instead. */
    fun deleteGoogleAccount(activityContext: Context) = runSync {
        when (val result = google.signIn(activityContext)) {
            is GoogleSignInResult.Ok -> deleteAccount(ServerCredential.Google(result.identity.idToken))
            GoogleSignInResult.Cancelled -> null
            GoogleSignInResult.NoAccountOnPhone, is GoogleSignInResult.Failed ->
                SyncOutcome.Failed(SyncErrorKind.GOOGLE_REFUSED)
        }
    }

    private suspend fun deleteAccount(credential: ServerCredential): SyncOutcome {
        _backup.update { it.copy(deletingAccount = true) }
        // Closing the app must not stop it between the account going there and the login going
        // here: the phone would believe in an account that no longer exists.
        return withContext(NonCancellable) {
            val outcome = sync.deleteAccount(credential)
            if (outcome == SyncOutcome.AccountDeleted) {
                com.physiosaathi.sync.AutoBackupScheduler.cancel(appContext)
                caregiver?.clearLocal()
                accounts.forgetOwner()
            }
            outcome
        }
    }

    /** One at a time. An [action] that answers null was called off, and nothing is said. */
    private fun runSync(action: suspend () -> SyncOutcome?) {
        if (_backup.value.busy) return
        _backup.update { it.copy(busy = true, outcome = null) }
        viewModelScope.launch {
            val outcome = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncOutcome.Failed(SyncErrorKind.SERVER_PROBLEM)
            }
            // Scheduling must never wedge the screen in its busy state.
            runCatching { com.physiosaathi.sync.AutoBackupScheduler.reschedule(appContext) }
            val last = repo.lastSyncedAt()
            // Once the account is gone there is nothing to come back to on this page.
            val deleted = outcome == SyncOutcome.AccountDeleted
            _backup.update {
                it.copy(busy = false, deletingAccount = deleted, outcome = outcome, lastSyncedAt = last)
            }
        }
    }

    private val _passwordChange = MutableStateFlow<PasswordChangeState>(PasswordChangeState.Idle)
    val passwordChange: StateFlow<PasswordChangeState> = _passwordChange.asStateFlow()

    private val _logOut = MutableStateFlow(LogOutState.IDLE)
    val logOut: StateFlow<LogOutState> = _logOut.asStateFlow()

    fun signOut() {
        if (_logOut.value != LogOutState.IDLE) return
        _logOut.value = LogOutState.BUSY
        viewModelScope.launch {
            // Anything not sent yet is worth a few seconds, because the next place they log in
            // may be another phone. Without a connection it stays here, still marked as theirs.
            withContext(Dispatchers.IO) { withTimeoutOrNull(LAST_SAVE_MILLIS) { sync.autoBackup() } }
            endSession()
            _logOut.value = LogOutState.DONE
        }
    }

    /** Nobody is signed in on this phone after this. No records are deleted by it. */
    private suspend fun endSession() {
        com.physiosaathi.sync.AutoBackupScheduler.cancel(appContext)
        accounts.signOut()
        sync.signOut()
        // The family-member session and its saved copies go too: signing out is this
        // phone changing hands, and it must not keep following somebody's recovery.
        caregiver?.clearLocal()
    }

    fun changePassword(current: String, new: String, repeat: String) {
        if (_passwordChange.value == PasswordChangeState.Busy) return
        _passwordChange.value = PasswordChangeState.Busy
        viewModelScope.launch {
            _passwordChange.value = when (val result = accounts.changePassword(current, new, repeat)) {
                PasswordResult.Changed -> PasswordChangeState.Changed
                is PasswordResult.Invalid -> PasswordChangeState.Problems(result.problems)
                is PasswordResult.Failed ->
                    if (result.kind == SyncErrorKind.SIGN_IN_REFUSED) PasswordChangeState.WrongPassword
                    else PasswordChangeState.Failed(result.kind)
            }
        }
    }

    fun dismissPasswordChange() {
        _passwordChange.value = PasswordChangeState.Idle
    }

    /** null until the settings have been loaded from disk. */
    val settings: StateFlow<UserSettings?> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The patient's own ID, or null until Home has fetched it for the first time. */
    val shareId: StateFlow<String?> = repo.shareId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Who sent the plan the patient follows, or null while no doctor has sent one. */
    val planDoctor: StateFlow<String?> = repo.storedDoctorPlan.map { it?.doctorName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun saveDetails(name: String, doctor: String, visit: LocalDate?) = viewModelScope.launch {
        repo.updatePatientDetails(name, doctor, visit)
    }

    fun setTheme(choice: ThemeChoice) = viewModelScope.launch { repo.setTheme(choice) }

    fun setBackupAllowed(allowed: Boolean) = viewModelScope.launch {
        repo.setBackupAllowed(allowed)
        // Off means nothing may leave the phone, and SyncRepository checks it every time.
        com.physiosaathi.sync.AutoBackupScheduler.reschedule(appContext)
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


    fun setReportInEnglish(english: Boolean) = viewModelScope.launch { repo.setReportInEnglish(english) }

    fun setExerciseRemindersOn(on: Boolean) = viewModelScope.launch { repo.setExerciseRemindersOn(on) }

    fun setMedicineRemindersOn(on: Boolean) = viewModelScope.launch { repo.setMedicineRemindersOn(on) }

    fun setExerciseReminderTimes(times: List<Int>) = viewModelScope.launch { repo.setExerciseReminderTimes(times) }

    /**
     * Deletes all data on this phone: the database (plan, history), the settings and any saved
     * report. What is saved online stays, and comes back when they log in again.
     */
    fun clearAll(onDone: () -> Unit) = viewModelScope.launch {
        // Signed out first. Emptying the tables looks like a change like any other, and must
        // not be sent as one.
        endSession()
        withContext(Dispatchers.IO) {
            database.clearAllTables()
            ReportFiles.deleteAll(appContext)
        }
        repo.clear()
        onDone()
    }

    companion object {
        private const val LAST_SAVE_MILLIS = 5_000L

        val Factory = physioViewModelFactory { SettingsViewModel(it.appContext, it.settingsRepository, it.database, it.accountRepository, it.syncRepository, it.googleAccounts, it.caregiverRepository) }
    }
}

/**
 * How far logging out has got.
 *
 * Kept here and not handed to a callback: turning the phone round during the last save replaces
 * the page that asked, and only the page on screen can open the login page.
 */
enum class LogOutState { IDLE, BUSY, DONE }

/** How the change-password form is doing. */
sealed interface PasswordChangeState {
    data object Idle : PasswordChangeState
    data object Busy : PasswordChangeState
    data object Changed : PasswordChangeState
    data object WrongPassword : PasswordChangeState
    data class Failed(val kind: SyncErrorKind) : PasswordChangeState
    data class Problems(val problems: List<CredentialProblem>) : PasswordChangeState
}

/** The backup section of Settings, while somebody is using it. */
data class BackupUiState(
    val busy: Boolean = false,
    /** While the account is being deleted, and still once it is gone. */
    val deletingAccount: Boolean = false,
    val outcome: SyncOutcome? = null,
    val lastSyncedAt: Long? = null,
)
