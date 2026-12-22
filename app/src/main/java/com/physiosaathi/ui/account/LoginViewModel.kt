package com.physiosaathi.ui.account

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AuthResult
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Signing in, or recovering a forgotten password. */
enum class LoginMode { SIGN_IN, FORGOTTEN }

/** Which field was wrong, said plainly: see AuthResult.WrongEmail for why. */
enum class WrongField { EMAIL, PASSWORD, ANSWER }

/** What went wrong with the Google sheet, when something did. */
enum class GoogleProblem { NO_ACCOUNT, FAILED, DIFFERENT_ACCOUNT }

data class LoginUiState(
    val mode: LoginMode = LoginMode.SIGN_IN,
    val googleProblem: GoogleProblem? = null,
    val email: String = "",
    val password: String = "",
    val answer: String = "",
    val newPassword: String = "",
    val repeatPassword: String = "",
    val problems: List<CredentialProblem> = emptyList(),
    val wrongField: WrongField? = null,
    /** Start-fresh finished: the screen should send the patient to setup. */
    val dataCleared: Boolean = false,
    val lockedOutSeconds: Long = 0,
    /** The stored id of the question to ask, where we recognise it. */
    val securityQuestionId: String? = null,
    /**
     * The account on this phone was made with Google, so it has no password and no
     * security question. Offering either is offering a door with no key behind it:
     * the password check runs against a random UUID and can only ever fail, and the
     * forgotten-password flow can only ever report that no question was set up.
     */
    val googleAccount: Boolean = false,
    /**
     * There is no account on this phone. Said plainly rather than blamed on the
     * password, which is what this screen used to do.
     */
    val noAccount: Boolean = false,
    /** True while the password is being hashed, which is slow on purpose. */
    val busy: Boolean = false,
    val signedIn: Boolean = false,
)

/**
 * The sign-in screen.
 *
 * Nothing here talks to a network, because there is none: see [AccountRepository].
 */
class LoginViewModel(
    private val accounts: AccountRepository,
    private val google: GoogleAccounts,
    /** Deletes everything on this phone (start fresh). Wired in the factory. */
    private val clearData: suspend () -> Unit = {},
) : ViewModel() {

    /** Whether to draw the Google button: only when this build has a client id. */
    val googleOffered: Boolean get() = google.isConfigured()

    /**
     * Opens the Google sheet and signs in with what comes back.
     *
     * Takes the Activity context from the screen, because the sheet needs something to show
     * itself over and the application context will not do.
     */
    fun signInWithGoogle(activityContext: Context) {
        _state.update { it.copy(busy = true, wrongField = null, problems = emptyList()) }
        viewModelScope.launch {
            when (val result = google.signIn(activityContext)) {
                is GoogleSignInResult.Ok -> apply(accounts.signInWithGoogle(result.identity))
                // Closing the sheet is a decision, not a failure. Nothing is said about it.
                GoogleSignInResult.Cancelled -> _state.update { it.copy(busy = false) }
                GoogleSignInResult.NoAccountOnPhone ->
                    _state.update { it.copy(busy = false, googleProblem = GoogleProblem.NO_ACCOUNT) }
                is GoogleSignInResult.Failed ->
                    _state.update { it.copy(busy = false, googleProblem = GoogleProblem.FAILED) }
            }
        }
    }

    fun dismissGoogleProblem() = _state.update { it.copy(googleProblem = null) }


    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    lockedOutSeconds = accounts.lockoutSecondsLeft(),
                    securityQuestionId = accounts.securityQuestion(),
                    googleAccount = accounts.isGoogleAccount(),
                )
            }
            // Pre-filled, because there is one account on this phone and making its owner
            // type their own address to get into their own app is pointless friction.
            tickLockoutDown()
            accounts.account.collect { a ->
                if (a != null && _state.value.email.isEmpty()) {
                    _state.update { it.copy(email = a.email) }
                }
            }
        }
    }

    /**
     * Counts the lockout down on screen; a frozen "wait 60 seconds" with a dead button
     * reads as the app being broken. Stops at zero rather than polling forever.
     */
    private fun tickLockoutDown() {
        viewModelScope.launch {
            // Count down locally from the starting value: bounded, and immune to a
            // clock that does not move. The repository is re-read on the next attempt.
            while (_state.value.lockedOutSeconds > 0) {
                delay(1_000)
                _state.update { it.copy(lockedOutSeconds = (it.lockedOutSeconds - 1).coerceAtLeast(0)) }
            }
        }
    }

    fun setEmail(value: String) = _state.update { it.copy(email = value, wrongField = null) }
    fun setPassword(value: String) = _state.update { it.copy(password = value, wrongField = null) }
    fun setAnswer(value: String) = _state.update { it.copy(answer = value, wrongField = null) }
    fun setNewPassword(value: String) = _state.update { it.copy(newPassword = value, problems = emptyList()) }
    fun setRepeatPassword(value: String) = _state.update { it.copy(repeatPassword = value, problems = emptyList()) }

    fun forgotten() = _state.update { it.copy(mode = LoginMode.FORGOTTEN, wrongField = null) }

    fun backToSignIn() = _state.update {
        it.copy(mode = LoginMode.SIGN_IN, wrongField = null, problems = emptyList())
    }

    fun signIn() {
        val s = _state.value
        if (s.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch { apply(accounts.signIn(s.email, s.password)) }
    }

    fun reset() {
        val s = _state.value
        if (s.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            apply(accounts.resetWithSecurityAnswer(s.answer, s.newPassword, s.repeatPassword))
        }
    }

    /** Last resort when there is no recovery question and no other way in. */
    fun startFresh() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            clearData()
            _state.update { it.copy(busy = false, dataCleared = true) }
        }
    }

    private suspend fun apply(result: AuthResult) {
        val locked = accounts.lockoutSecondsLeft()
        _state.update { s ->
            when (result) {
                AuthResult.Ok -> s.copy(busy = false, signedIn = true, password = "")
                is AuthResult.Invalid -> s.copy(busy = false, problems = result.problems)
                AuthResult.WrongEmail ->
                    s.copy(busy = false, wrongField = WrongField.EMAIL, lockedOutSeconds = locked)
                AuthResult.WrongPassword ->
                    s.copy(busy = false, wrongField = WrongField.PASSWORD, password = "", lockedOutSeconds = locked)
                AuthResult.WrongCredentials ->
                    s.copy(busy = false, wrongField = WrongField.ANSWER, lockedOutSeconds = locked)
                is AuthResult.LockedOut -> s.copy(busy = false, lockedOutSeconds = result.secondsLeft)
                // The navigation gate only sends people here when an account exists, so this
                // should not happen -- but when it does, blaming the password sends somebody
                // hunting for a typo in a password that was never going to match anything.
                // Say what is actually true and point at setting the phone up again.
                AuthResult.NoAccount ->
                    s.copy(busy = false, noAccount = true, password = "")
                // A Google sign-in for somebody else than the account on this phone. Refused
                // by the repository so their plan and history are never replaced; say so
                // plainly instead of calling it a wrong password.
                AuthResult.AccountExists ->
                    s.copy(busy = false, googleProblem = GoogleProblem.DIFFERENT_ACCOUNT)
            }
        }
        if (_state.value.lockedOutSeconds > 0) tickLockoutDown()
    }

    companion object {
        val Factory = physioViewModelFactory { container ->
            LoginViewModel(container.accountRepository, container.googleAccounts) {
                // Same wipe as Settings -> Clear all data, so "start fresh" means the
                // same thing in both places.
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    container.database.clearAllTables()
                    com.physiosaathi.report.ReportFiles.deleteAll(container.appContext)
                }
                container.settingsRepository.clear()
                container.syncRepository.forgetToken()
            }
        }
    }
}
