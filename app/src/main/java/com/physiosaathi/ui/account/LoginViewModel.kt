package com.physiosaathi.ui.account

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.Credentials
import com.physiosaathi.account.EnterResult
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.AutoBackupScheduler
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which form is up. */
enum class LoginMode { LOG_IN, SIGN_UP }

/** What went wrong with the Google sheet, when something did. */
enum class GoogleProblem { NO_ACCOUNT, FAILED, DIFFERENT_ACCOUNT }

/** Where somebody goes once they are in. */
enum class LoginDestination {
    HOME,

    /** A patient who has not answered the setup questions yet. */
    SETUP,
    DOCTOR,
}

data class LoginUiState(
    val role: AccountRole = AccountRole.PATIENT,
    val mode: LoginMode = LoginMode.LOG_IN,
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val repeatPassword: String = "",
    val problems: List<CredentialProblem> = emptyList(),
    @get:StringRes val error: Int? = null,
    val googleProblem: GoogleProblem? = null,
    /** A link to set a new password was sent to this address. */
    val resetSentTo: String? = null,
    /**
     * The email of whoever this phone's records belong to, when that is not who is logging
     * in. They are asked before those records are removed.
     */
    val otherOwner: String? = null,
    /** The phone and the account hold different records, and only one can be kept. */
    val choosingRecords: Boolean = false,
    val busy: Boolean = false,
    val done: LoginDestination? = null,
)

/**
 * The login page: patient or doctor, logging in or signing up.
 *
 * Everybody comes through here. Signing up makes the account in Firebase and its entry in
 * Firestore; logging in finds them. A patient's records are then brought down before the app
 * opens, so nobody is asked to set up a plan they already have.
 */
class LoginViewModel(
    private val accounts: AccountRepository,
    private val sync: SyncRepository,
    private val caregiver: CaregiverRepository,
    private val google: GoogleAccounts,
    private val settings: SettingsRepository,
    /** Deletes everything on this phone. Wired in the factory. */
    private val clearPhone: suspend () -> Unit = {},
    private val onPatientIn: suspend () -> Unit = {},
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    /** Whether to draw the Google button: only when this build has a client id. */
    val googleOffered: Boolean get() = google.isConfigured()

    /** Accepted by Firebase, and waiting on an answer about the records on this phone. */
    private var waiting: EnterResult.Entered? = null

    init {
        viewModelScope.launch {
            val here = accounts.account.first() ?: return@launch
            _state.update { if (it.email.isEmpty()) it.copy(email = here.email) else it }
        }
    }

    fun setRole(role: AccountRole) = edit { it.copy(role = role) }
    fun setMode(mode: LoginMode) = edit { it.copy(mode = mode, password = "", repeatPassword = "") }
    fun setName(value: String) = edit { it.copy(name = value) }
    fun setEmail(value: String) = edit { it.copy(email = value) }
    fun setPassword(value: String) = edit { it.copy(password = value) }
    fun setRepeatPassword(value: String) = edit { it.copy(repeatPassword = value) }

    /** Any change to the form clears what was said about the last attempt. */
    private fun edit(change: (LoginUiState) -> LoginUiState) = _state.update {
        if (it.busy) it
        else change(it).copy(problems = emptyList(), error = null, googleProblem = null, resetSentTo = null)
    }

    /** Logs in or signs up with what is typed, whichever form is up. */
    fun submit() {
        val s = _state.value
        val problems = if (s.mode == LoginMode.SIGN_UP) {
            Credentials.checkSignUp(s.name, s.email, s.password, s.repeatPassword)
        } else {
            // An existing password is only proved here, never judged by today's rules.
            listOfNotNull(
                Credentials.checkEmail(s.email),
                CredentialProblem.PASSWORD_TOO_SHORT.takeIf { s.password.isEmpty() },
            )
        }
        if (problems.isNotEmpty()) {
            _state.update { it.copy(problems = problems) }
            return
        }
        val email = Credentials.normalise(s.email)
        work {
            enter(
                accounts.enter(
                    role = s.role,
                    credential = ServerCredential.Password(email, s.password),
                    email = email,
                    name = s.name,
                    createAccount = s.mode == LoginMode.SIGN_UP,
                ),
            )
        }
    }

    /** Google logs in and signs up with the same button: the account is made the first time. */
    fun continueWithGoogle(activityContext: Context) = work {
        when (val result = google.signIn(activityContext)) {
            is GoogleSignInResult.Ok -> enter(
                accounts.enter(
                    role = _state.value.role,
                    credential = ServerCredential.Google(result.identity.idToken),
                    email = result.identity.email,
                    name = result.identity.displayName,
                    googleSubject = result.identity.subject,
                ),
            )
            // Closing the sheet is a decision, not a failure. Nothing is said about it.
            GoogleSignInResult.Cancelled -> Unit
            GoogleSignInResult.NoAccountOnPhone ->
                _state.update { it.copy(googleProblem = GoogleProblem.NO_ACCOUNT) }
            is GoogleSignInResult.Failed ->
                _state.update { it.copy(googleProblem = GoogleProblem.FAILED) }
        }
    }

    fun forgotPassword() {
        val email = _state.value.email
        Credentials.checkEmail(email)?.let { problem ->
            _state.update { it.copy(problems = listOf(problem)) }
            return
        }
        work {
            when (val sent = accounts.sendPasswordReset(email)) {
                is ApiResult.Ok -> _state.update { it.copy(resetSentTo = email.trim()) }
                is ApiResult.Failed -> fail(sent.kind)
            }
        }
    }

    private suspend fun enter(result: EnterResult) {
        when (result) {
            is EnterResult.Failed -> fail(result.kind)
            is EnterResult.WrongRole -> _state.update {
                it.copy(
                    error = if (result.actual == AccountRole.DOCTOR) R.string.auth_is_doctor_account
                    else R.string.auth_is_patient_account,
                )
            }
            is EnterResult.Entered ->
                if (result.role == AccountRole.DOCTOR) {
                    caregiver.adoptSession(result.email, result.uid)
                    accounts.open(AccountRole.DOCTOR)
                    finish(LoginDestination.DOCTOR)
                } else {
                    val other = accounts.otherOwner(result)
                    if (other != null && sync.phoneHasRecords()) {
                        waiting = result
                        _state.update { it.copy(otherOwner = other) }
                    } else {
                        if (other != null) clearPhone()
                        openRecords(result)
                    }
                }
        }
    }

    /** Yes: remove the other person's records from this phone and carry on. */
    fun replaceOtherOwner() {
        val entered = waiting ?: return
        _state.update { it.copy(otherOwner = null) }
        work {
            clearPhone()
            openRecords(entered)
        }
    }

    fun keepThisPhone() = chooseRecords { sync.forceUpload() }

    fun useTheCloud() = chooseRecords { sync.forceRestore() }

    private fun chooseRecords(action: suspend () -> SyncOutcome) {
        val entered = waiting ?: return
        _state.update { it.copy(choosingRecords = false) }
        work {
            val outcome = action()
            if (outcome is SyncOutcome.Failed) {
                accounts.abandon(entered)
                fail(outcome.kind)
            } else {
                openAsPatient()
            }
        }
    }

    /** No to either question: nothing on the phone has changed, and nobody is logged in. */
    fun cancelWaiting() {
        val entered = waiting ?: return
        waiting = null
        _state.update { it.copy(otherOwner = null, choosingRecords = false) }
        work { accounts.abandon(entered) }
    }

    private suspend fun openRecords(entered: EnterResult.Entered) {
        accounts.claimPhone(entered)
        when (val outcome = sync.openRecords()) {
            is SyncOutcome.BothChanged -> {
                waiting = entered
                _state.update { it.copy(choosingRecords = true) }
            }
            // With their records already on the phone the app can open, and saving is tried
            // again by itself. Without them, opening would show an empty app to somebody whose
            // history is one retry away.
            is SyncOutcome.Failed ->
                if (sync.phoneHasRecords()) {
                    openAsPatient()
                } else {
                    accounts.abandon(entered)
                    fail(outcome.kind)
                }
            else -> openAsPatient()
        }
    }

    private suspend fun openAsPatient() {
        accounts.open(AccountRole.PATIENT)
        onPatientIn()
        finish(if (settings.settings.first().onboardingDone) LoginDestination.HOME else LoginDestination.SETUP)
    }

    private fun finish(destination: LoginDestination) {
        waiting = null
        _state.update { it.copy(done = destination, password = "", repeatPassword = "") }
    }

    private fun fail(kind: SyncErrorKind) = _state.update { it.copy(error = loginErrorText(kind)) }

    /** Runs one thing at a time, with the form locked while it does. */
    private fun work(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update {
            it.copy(busy = true, problems = emptyList(), error = null, googleProblem = null, resetSentTo = null)
        }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    companion object {
        val Factory = physioViewModelFactory { container ->
            LoginViewModel(
                accounts = container.accountRepository,
                sync = container.syncRepository,
                caregiver = container.caregiverRepository,
                google = container.googleAccounts,
                settings = container.settingsRepository,
                clearPhone = {
                    withContext(Dispatchers.IO) {
                        container.database.clearAllTables()
                        ReportFiles.deleteAll(container.appContext)
                    }
                    container.caregiverRepository.clearLocal()
                    container.settingsRepository.clear()
                },
                onPatientIn = {
                    AutoBackupScheduler.reschedule(container.appContext)
                },
            )
        }
    }
}

/** Why a login did not work, in words for the person logging in. */
@StringRes
private fun loginErrorText(kind: SyncErrorKind): Int = when (kind) {
    SyncErrorKind.SIGN_IN_REFUSED, SyncErrorKind.SIGNED_OUT -> R.string.auth_login_refused
    SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER -> R.string.err_account_exists_server
    SyncErrorKind.PASSWORD_ACCOUNT_EXISTS -> R.string.auth_google_password_account
    SyncErrorKind.GOOGLE_REFUSED -> R.string.backup_err_google_refused
    SyncErrorKind.TOO_MANY_TRIES -> R.string.backup_err_too_many_tries
    SyncErrorKind.OFFLINE -> R.string.auth_err_offline
    SyncErrorKind.CANNOT_REACH_SERVER -> R.string.auth_err_offline
    SyncErrorKind.CLOUD_NOT_SET_UP -> R.string.auth_err_not_set_up
    SyncErrorKind.BACKUP_TOO_NEW -> R.string.backup_err_too_new
    else -> R.string.auth_err_problem
}
