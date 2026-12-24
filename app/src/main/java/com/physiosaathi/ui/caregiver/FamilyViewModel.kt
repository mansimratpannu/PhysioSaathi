package com.physiosaathi.ui.caregiver

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.sync.LinkRequest
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.CaregiverInvite
import com.physiosaathi.sync.CaregiverLinks
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The patient's Family screen: who can see their progress, inviting, and removing.
 *
 * Signing in here is the same proof the Backup section asks for -- the account password,
 * or Google -- because it is the same server account. Once a token is held (from
 * automatic backup, or from proving it here) the screen stops asking.
 */
class FamilyViewModel(
    private val caregiver: CaregiverRepository,
    private val accounts: AccountRepository,
    private val google: GoogleAccounts,
) : ViewModel() {

    private val _state = MutableStateFlow(FamilyUiState())
    val state: StateFlow<FamilyUiState> = _state.asStateFlow()

    val googleOffered: Boolean get() = google.isConfigured()

    init {
        viewModelScope.launch {
            val account = accounts.account.first()
            val connection = caregiver.patientConnection()
            _state.update {
                it.copy(
                    loading = false,
                    hasAccount = account != null,
                    googleAccount = account?.googleSubject != null,
                    connection = connection,
                    needsSignIn = !connection.hasToken,
                )
            }
            // With a token already held, show the links straight away. Without one,
            // wait for the password/Google proof rather than opening a sheet unasked.
            if (account != null && connection.connected && connection.hasToken) {
                apply(caregiver.links()) { state, links -> state.copy(links = links) }
                loadRequestsQuietly()
            }
        }
    }

    fun setPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    /** Loads (or reloads) the links, proving who the patient is first if needed. */
    fun showLinks(context: Context) = launchAction(context) { credential ->
        apply(caregiver.links(credential)) { state, links -> state.copy(links = links) }
        loadRequestsQuietly()
    }

    /** Lets the doctor who asked see this patient's progress, as an invite code would. */
    fun acceptRequest(context: Context, request: LinkRequest) = launchAction(context) { credential ->
        answered(request, caregiver.acceptRequest(request, credential), R.string.request_accepted)
        reloadLinksQuietly()
    }

    fun declineRequest(context: Context, request: LinkRequest) = launchAction(context) { credential ->
        answered(request, caregiver.declineRequest(request, credential), R.string.request_declined)
    }

    /** An answered request leaves the screen, and so does one that is no longer there to answer. */
    private fun answered(request: LinkRequest, result: CaregiverResult<Unit>, notice: Int) {
        val gone = result == CaregiverResult.Failed(SyncErrorKind.REQUEST_GONE)
        if (result is CaregiverResult.Ok || gone) {
            _state.update {
                it.copy(
                    requests = it.requests.filterNot { r -> r.doctorUid == request.doctorUid },
                    notice = if (gone) R.string.err_request_gone else notice,
                )
            }
        } else {
            apply(result) { state, _ -> state }
        }
    }

    fun createInvite(context: Context, role: LinkRole = LinkRole.CAREGIVER) =
        launchAction(context) { credential ->
        when (val result = caregiver.createInvite(role, credential)) {
            is CaregiverResult.Ok -> {
                // The code is shown from here, once. The links reload says an invite
                // is pending without ever handing the code back.
                _state.update { it.copy(invite = result.value, notice = null) }
                reloadLinksQuietly()
            }
            else -> apply(result) { state, _ -> state }
        }
    }

    fun cancelInvite(context: Context, role: LinkRole = LinkRole.CAREGIVER) =
        launchAction(context) { credential ->
        when (val result = caregiver.cancelInvite(role, credential)) {
            is CaregiverResult.Ok -> {
                _state.update { it.copy(invite = null, notice = R.string.family_invite_cancelled) }
                reloadLinksQuietly()
            }
            else -> apply(result) { state, _ -> state }
        }
    }

    fun revoke(context: Context, email: String) = launchAction(context) { credential ->
        when (val result = caregiver.revoke(email, credential)) {
            is CaregiverResult.Ok -> {
                _state.update { it.copy(notice = R.string.family_revoked) }
                reloadLinksQuietly()
            }
            else -> apply(result) { state, _ -> state }
        }
    }

    private suspend fun loadRequestsQuietly() {
        val id = caregiver.patientShareId()
        if (id is CaregiverResult.Ok) _state.update { it.copy(shareId = id.value) }
        val waiting = caregiver.waitingRequests()
        if (waiting is CaregiverResult.Ok) _state.update { it.copy(requests = waiting.value) }
    }

    private suspend fun reloadLinksQuietly() {
        val result = caregiver.links()
        if (result is CaregiverResult.Ok) _state.update { it.copy(links = result.value) }
    }

    // ----- proving who the patient is -------------------------------------------------------

    /**
     * Runs [action] with a credential if one is needed.
     *
     * A held token needs no proof, so no password is asked for and no Google sheet
     * opens. A Google account proves itself through the sheet, and the identity must be
     * the one this phone's account belongs to -- inviting family to somebody else's
     * backup is never what was meant.
     */
    private fun launchAction(
        context: Context,
        action: suspend (ServerCredential?) -> Unit,
    ) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, googleProblem = null, notice = null) }
        viewModelScope.launch {
            try {
                val credential = credential(context)
                if (credential is CredentialOutcome.Failed) {
                    _state.update {
                        it.copy(busy = false, error = credential.kind, googleProblem = credential.googleProblem)
                    }
                    return@launch
                }
                action((credential as CredentialOutcome.Ready).credential)
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private sealed interface CredentialOutcome {
        /** Null credential: a token is already held, nothing to prove. */
        data class Ready(val credential: ServerCredential?) : CredentialOutcome
        data class Failed(val kind: SyncErrorKind? = null, val googleProblem: GoogleProblem? = null) :
            CredentialOutcome
    }

    private suspend fun credential(context: Context): CredentialOutcome {
        if (!_state.value.needsSignIn) return CredentialOutcome.Ready(null)
        val account = accounts.account.first() ?: return CredentialOutcome.Ready(null)
        val subject = account.googleSubject
        if (subject == null) {
            return CredentialOutcome.Ready(
                ServerCredential.Password(account.email, _state.value.password),
            )
        }
        return when (val result = google.signIn(context)) {
            is GoogleSignInResult.Ok ->
                if (result.identity.subject != subject) {
                    CredentialOutcome.Failed(kind = SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT)
                } else {
                    CredentialOutcome.Ready(ServerCredential.Google(result.identity.idToken))
                }
            GoogleSignInResult.Cancelled -> CredentialOutcome.Failed()
            GoogleSignInResult.NoAccountOnPhone ->
                CredentialOutcome.Failed(googleProblem = GoogleProblem.NO_ACCOUNT)
            is GoogleSignInResult.Failed ->
                CredentialOutcome.Failed(googleProblem = GoogleProblem.FAILED)
        }
    }

    /** Folds a result into the state: success clears the sign-in prompt, refusal brings it back. */
    private fun <T> apply(result: CaregiverResult<T>, onOk: (FamilyUiState, T) -> FamilyUiState) {
        _state.update { current ->
            when (result) {
                is CaregiverResult.Ok -> onOk(current, result.value).copy(
                    needsSignIn = false,
                    password = "",
                    error = null,
                )
                is CaregiverResult.Failed -> current.copy(
                    error = result.kind,
                    // A refused sign-in means the proof is needed again; other failures
                    // (offline, server) say nothing about who the patient is.
                    needsSignIn = current.needsSignIn ||
                        result.kind == SyncErrorKind.SIGN_IN_REFUSED,
                )
                CaregiverResult.NeedsSignIn -> current.copy(needsSignIn = true)
                CaregiverResult.NotConnected -> current.copy(error = null)
            }
        }
    }

    companion object {
        val Factory = physioViewModelFactory {
            FamilyViewModel(it.caregiverRepository, it.accountRepository, it.googleAccounts)
        }
    }
}

/** The Family screen while somebody is using it. */
data class FamilyUiState(
    val loading: Boolean = true,
    val busy: Boolean = false,
    val hasAccount: Boolean = false,
    val googleAccount: Boolean = false,
    val connection: CaregiverRepository.PatientConnection? = null,
    /** The password (or Google sheet) still has to prove who the patient is. */
    val needsSignIn: Boolean = true,
    /** Never saved anywhere, like the backup password. */
    val password: String = "",
    val links: CaregiverLinks? = null,
    /** A code just created, shown until the screen is left. The server will not repeat it. */
    val invite: CaregiverInvite? = null,
    val error: SyncErrorKind? = null,
    val googleProblem: GoogleProblem? = null,
    /** A success worth saying out loud, as a string resource. */
    val notice: Int? = null,
    /** This patient's own ID, for a doctor to add them by. Null until it is known. */
    val shareId: String? = null,
    /** Doctors asking to be linked, waiting for this patient's answer. */
    val requests: List<LinkRequest> = emptyList(),
) {
    /** Whether the buttons can act: signed in already, or a password typed / Google to ask. */
    val ready: Boolean
        get() = !busy && hasAccount && (connection?.connected == true) &&
            (!needsSignIn || googleAccount || password.isNotBlank())
}
