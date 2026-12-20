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
import kotlinx.coroutines.launch

/** Signing in, or recovering a forgotten password. */
enum class LoginMode { SIGN_IN, FORGOTTEN }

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
    val wrongCredentials: Boolean = false,
    val lockedOutSeconds: Long = 0,
    /** The stored id of the question to ask, where we recognise it. */
    val securityQuestionId: String? = null,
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
        _state.update { it.copy(busy = true, wrongCredentials = false, problems = emptyList()) }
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
                )
            }
            // Pre-filled, because there is one account on this phone and making its owner
            // type their own address to get into their own app is pointless friction.
            accounts.account.collect { a ->
                if (a != null && _state.value.email.isEmpty()) {
                    _state.update { it.copy(email = a.email) }
                }
            }
        }
    }

    fun setEmail(value: String) = _state.update { it.copy(email = value, wrongCredentials = false) }
    fun setPassword(value: String) = _state.update { it.copy(password = value, wrongCredentials = false) }
    fun setAnswer(value: String) = _state.update { it.copy(answer = value, wrongCredentials = false) }
    fun setNewPassword(value: String) = _state.update { it.copy(newPassword = value, problems = emptyList()) }
    fun setRepeatPassword(value: String) = _state.update { it.copy(repeatPassword = value, problems = emptyList()) }

    fun forgotten() = _state.update { it.copy(mode = LoginMode.FORGOTTEN, wrongCredentials = false) }

    fun backToSignIn() = _state.update {
        it.copy(mode = LoginMode.SIGN_IN, wrongCredentials = false, problems = emptyList())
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

    private suspend fun apply(result: AuthResult) {
        val locked = accounts.lockoutSecondsLeft()
        _state.update { s ->
            when (result) {
                AuthResult.Ok -> s.copy(busy = false, signedIn = true, password = "")
                is AuthResult.Invalid -> s.copy(busy = false, problems = result.problems)
                AuthResult.WrongCredentials ->
                    s.copy(busy = false, wrongCredentials = true, password = "", lockedOutSeconds = locked)
                is AuthResult.LockedOut -> s.copy(busy = false, lockedOutSeconds = result.secondsLeft)
                // No account on a sign-in screen should be impossible: the screen is only
                // reached when one exists. Treated as a wrong password rather than a crash.
                AuthResult.NoAccount ->
                    s.copy(busy = false, wrongCredentials = true)
                // A Google sign-in for somebody else than the account on this phone. Refused
                // by the repository so their plan and history are never replaced; say so
                // plainly instead of calling it a wrong password.
                AuthResult.AccountExists ->
                    s.copy(busy = false, googleProblem = GoogleProblem.DIFFERENT_ACCOUNT)
            }
        }
    }

    companion object {
        val Factory = physioViewModelFactory { LoginViewModel(it.accountRepository, it.googleAccounts) }
    }
}
