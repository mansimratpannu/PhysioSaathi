package com.physiosaathi.ui.caregiver

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.Credentials
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.TrendData
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.CaregiverSummary
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Progress
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.domain.Trends
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.sync.FoundPatient
import com.physiosaathi.sync.InviteCode
import com.physiosaathi.sync.LinkRequest
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.PatientQuery
import com.physiosaathi.sync.PatientSnapshot
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.physioViewModelFactory
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The family member's side: sign in with their own account, redeem an invite code,
 * and follow the patient's progress read-only.
 *
 * A family member may have no patient account on this phone at all, so nothing here
 * reads or writes the local account, plan or history. The patient's snapshot is parsed
 * in memory (and cached apart, for offline viewing) and never imported -- see
 * [PatientSnapshot].
 */
class CaregiverViewModel(
    private val caregiver: CaregiverRepository,
    private val google: GoogleAccounts,
    /**
     * Which door they came through. Framing only: the role that matters is the one on
     * each link, decided by the invite code, so one account can follow a parent as
     * family and patients as their doctor.
     */
    val entryRole: LinkRole = LinkRole.CAREGIVER,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : ViewModel() {

    /** When everything on the page last came from the cloud. Null after a load that failed. */
    private var loadedAt: Long? = null

    /** The error the last load left behind, so that a later one can take it away again. */
    private var loadError: SyncErrorKind? = null

    private val _state = MutableStateFlow(CaregiverUiState())
    val state: StateFlow<CaregiverUiState> = _state.asStateFlow()

    val googleOffered: Boolean get() = google.isConfigured()

    init {
        viewModelScope.launch {
            val session = caregiver.caregiverSession()
            if (session == null) {
                _state.update { it.copy(phase = CaregiverPhase.SIGN_IN) }
            } else {
                _state.update {
                    it.copy(
                        phase = CaregiverPhase.DASHBOARD,
                        email = session.email,
                    )
                }
                loadDashboard()
            }
        }
    }

    fun setEmail(value: String) = _state.update { it.copy(email = value, error = null, emailMalformed = false) }
    fun setPassword(value: String) = _state.update { it.copy(password = value, error = null) }
    fun setInviteCode(value: String) = _state.update { it.copy(inviteCode = value, error = null, codeFormatError = false) }
    fun setLinkCode(value: String) = _state.update { it.copy(linkCode = value, error = null, codeFormatError = false) }
    fun setCreateAccount(create: Boolean) = _state.update { it.copy(createAccount = create, error = null) }

    /**
     * Signs in (or creates the account), then redeems the invite code if one was typed.
     * The code is optional here because somebody already linked should not need it again.
     */
    fun signInWithPassword() {
        val current = _state.value
        if (current.busy) return
        val email = current.email.trim()
        if (Credentials.checkEmail(email) != null) {
            _state.update { it.copy(emailMalformed = true) }
            return
        }
        if (current.createAccount && current.password.length < Credentials.MIN_PASSWORD) {
            _state.update { it.copy(passwordTooShort = true) }
            return
        }
        if (inviteCodeIsMalformed()) return
        _state.update { it.copy(busy = true, error = null, passwordTooShort = false) }
        viewModelScope.launch {
            val result = caregiver.signInCaregiver(
                email = email,
                credential = ServerCredential.Password(email, current.password),
                createAccount = current.createAccount,
            )
            afterSignIn(result)
        }
    }

    fun signInWithGoogle(context: Context) {
        val current = _state.value
        if (current.busy) return
        if (inviteCodeIsMalformed()) return
        _state.update { it.copy(busy = true, error = null, googleProblem = null) }
        viewModelScope.launch {
            when (val result = google.signIn(context)) {
                is GoogleSignInResult.Ok -> afterSignIn(
                    caregiver.signInCaregiver(
                        email = result.identity.email,
                        credential = ServerCredential.Google(result.identity.idToken),
                    ),
                )
                GoogleSignInResult.Cancelled -> _state.update { it.copy(busy = false) }
                GoogleSignInResult.NoAccountOnPhone -> _state.update {
                    it.copy(busy = false, googleProblem = GoogleProblem.NO_ACCOUNT)
                }
                is GoogleSignInResult.Failed -> _state.update {
                    it.copy(busy = false, googleProblem = GoogleProblem.FAILED)
                }
            }
        }
    }

    /** Said before signing in, while the code is still in front of them to be put right. */
    private fun inviteCodeIsMalformed(): Boolean {
        val code = _state.value.inviteCode
        val malformed = code.isNotBlank() && !InviteCode.isValid(code)
        if (malformed) _state.update { it.copy(error = SyncErrorKind.INVITE_INVALID, codeFormatError = true) }
        return malformed
    }

    private suspend fun afterSignIn(result: CaregiverResult<String>) {
        when (result) {
            is CaregiverResult.Ok -> {
                val code = _state.value.inviteCode
                _state.update {
                    it.copy(
                        phase = CaregiverPhase.DASHBOARD,
                        email = result.value,
                        password = "",
                        inviteCode = "",
                        // Kept in the box on the next page until it has worked: a new account may
                        // have to confirm its email address first.
                        linkCode = code,
                    )
                }
                if (code.isNotBlank()) redeem(code)
                loadDashboard()
            }
            is CaregiverResult.Failed -> _state.update { it.copy(busy = false, error = result.kind) }
            CaregiverResult.NeedsSignIn, CaregiverResult.NotConnected ->
                _state.update { it.copy(busy = false, error = SyncErrorKind.SIGN_IN_REFUSED) }
        }
    }

    fun setPatientQuery(value: String) = _state.update {
        // Whoever was found belongs to what was typed before.
        it.copy(patientQuery = value, patientQueryInvalid = false, found = null, error = null, notice = null)
    }

    /** Doctor: looks up the typed email address or ID. Nobody is asked anything yet. */
    fun findPatient() {
        val typed = _state.value.patientQuery
        if (_state.value.busy || typed.isBlank()) return
        val query = PatientQuery.parse(typed)
        if (query == null) {
            _state.update { it.copy(patientQueryInvalid = true, found = null, error = null, notice = null) }
            return
        }
        _state.update { it.copy(busy = true, found = null, error = null, notice = null) }
        viewModelScope.launch {
            val result = caregiver.findPatient(query)
            // Typed on while it was looking: that answer is to another question.
            if (_state.value.patientQuery == typed) {
                when (result) {
                    is CaregiverResult.Ok -> _state.update { it.copy(found = result.value) }
                    is CaregiverResult.Failed -> _state.update { it.copy(error = result.kind) }
                    CaregiverResult.NeedsSignIn -> _state.update { it.copy(phase = CaregiverPhase.SIGN_IN) }
                    CaregiverResult.NotConnected -> Unit
                }
            }
            _state.update { it.copy(busy = false) }
        }
    }

    /** Doctor: asks the patient who was found to be linked. They decide, on their own phone. */
    fun sendRequest() {
        val patient = _state.value.found ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            val result = caregiver.sendRequest(patient)
            if (result is CaregiverResult.Ok) {
                _state.update {
                    it.copy(
                        patientQuery = "",
                        found = null,
                        notice = R.string.doctor_request_sent,
                        noticeEmail = patient.email ?: patient.shareId,
                    )
                }
            }
            afterRequest(result)
        }
    }

    /** Doctor: takes back a request the patient has not answered. */
    fun withdrawRequest(request: LinkRequest) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            val result = caregiver.withdrawRequest(request)
            if (result == CaregiverResult.Failed(SyncErrorKind.REQUEST_GONE)) {
                // The patient answered first. Loading again shows which way.
                loadDashboard()
                return@launch
            }
            if (result is CaregiverResult.Ok) {
                _state.update { it.copy(notice = R.string.doctor_request_withdrawn) }
            }
            afterRequest(result)
        }
    }

    private suspend fun afterRequest(result: CaregiverResult<*>) {
        when (result) {
            is CaregiverResult.Ok -> loadRequests()
            is CaregiverResult.Failed -> _state.update { it.copy(error = result.kind) }
            CaregiverResult.NeedsSignIn -> _state.update { it.copy(phase = CaregiverPhase.SIGN_IN) }
            CaregiverResult.NotConnected -> Unit
        }
        _state.update { it.copy(busy = false) }
    }

    /**
     * The doctor's own ID and what they have asked. Quiet when it fails: the patients above
     * have already said whether the cloud can be reached, and the page for adding one says
     * when it has no ID to show.
     */
    private suspend fun loadRequests() {
        if (entryRole != LinkRole.DOCTOR) return
        val id = caregiver.doctorShareId()
        if (id is CaregiverResult.Ok) _state.update { it.copy(shareId = id.value) }
        val sent = caregiver.sentRequests()
        if (sent is CaregiverResult.Ok) {
            val now = System.currentTimeMillis()
            _state.update { state ->
                state.copy(
                    requests = sent.value.filter { it.isPending || now - it.declinedAtMillis!! < DECLINED_SHOWN_MILLIS },
                )
            }
        }
    }

    /** Links another patient from the dashboard, with a fresh code from them. */
    fun linkWithCode() {
        val code = _state.value.linkCode
        if (_state.value.busy || code.isBlank()) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            redeem(code)
            loadDashboard()
        }
    }

    private suspend fun redeem(code: String) {
        if (!InviteCode.isValid(code)) {
            _state.update { it.copy(error = SyncErrorKind.INVITE_INVALID, codeFormatError = true) }
            return
        }
        when (val result = caregiver.redeem(code)) {
            is CaregiverResult.Ok -> _state.update {
                it.copy(
                    linkCode = "",
                    selectedEmail = result.value.patientEmail,
                    notice = R.string.caregiver_linked_ok,
                    noticeEmail = result.value.patientEmail,
                )
            }
            is CaregiverResult.Failed -> _state.update { it.copy(error = result.kind) }
            CaregiverResult.NeedsSignIn -> _state.update { it.copy(phase = CaregiverPhase.SIGN_IN) }
            CaregiverResult.NotConnected -> Unit
        }
    }

    fun selectPatient(email: String) {
        if (_state.value.busy) return
        _state.update {
            it.copy(
                selectedEmail = email,
                busy = true,
                error = null,
                notice = null,
                // Nobody's figures may stand under somebody else's name while theirs load.
                patient = it.patient?.takeIf { shown -> shown.patient.email == email },
                plan = null,
                planLoaded = false,
            )
        }
        viewModelScope.launch {
            showPatient(email)
            _state.update { it.copy(busy = false) }
        }
    }

    /** Back to the doctor's list. What is still on its way for this patient is then not shown. */
    fun closePatient() = _state.update {
        it.copy(selectedEmail = null, patient = null, plan = null, planLoaded = false, error = null, notice = null)
    }

    fun refresh() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch { loadDashboard() }
    }

    /**
     * The page is on screen again. The app may have been opened while the phone was locked, with
     * no connection to be had, and what that left behind must not stand once there is one. The
     * patient's phone may also have sent something since.
     */
    fun backOnScreen() {
        if (_state.value.phase != CaregiverPhase.DASHBOARD || _state.value.busy) return
        val fresh = loadedAt?.let { clock() - it < FRESH_MILLIS } == true && !_state.value.offline
        if (!fresh) viewModelScope.launch { loadDashboard() }
    }

    fun signOut() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            caregiver.signOutCaregiver()
            _state.update {
                CaregiverUiState(phase = CaregiverPhase.SIGN_IN)
            }
        }
    }

    // ----- deleting the account ---------------------------------------------------------------

    /**
     * Puts the question, once it is known whose account this is: what would be lost, and whether
     * there is a password to ask for, are not the same for everybody.
     */
    fun askToDeleteAccount() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            when (val result = caregiver.accountToDelete()) {
                is CaregiverResult.Ok -> _state.update {
                    it.copy(deletion = AccountDeletion(result.value.role, result.value.hasPassword))
                }
                is CaregiverResult.Failed ->
                    _state.update { it.copy(deletion = AccountDeletion(problem = result.kind)) }
                CaregiverResult.NeedsSignIn, CaregiverResult.NotConnected ->
                    _state.update { it.copy(phase = CaregiverPhase.SIGN_IN) }
            }
            _state.update { it.copy(busy = false) }
        }
    }

    fun keepAccount() = _state.update { it.copy(deletion = null) }

    /** Deletes the account of somebody who has typed their password for it. */
    fun deleteAccount(password: String) = delete { email -> ServerCredential.Password(email, password) }

    /** The same for somebody who logs in with Google, who chooses their account again instead. */
    fun deleteGoogleAccount(activityContext: Context) = delete {
        when (val result = google.signIn(activityContext)) {
            is GoogleSignInResult.Ok -> ServerCredential.Google(result.identity.idToken)
            GoogleSignInResult.Cancelled -> null
            GoogleSignInResult.NoAccountOnPhone, is GoogleSignInResult.Failed -> {
                deletionFailed(SyncErrorKind.GOOGLE_REFUSED)
                null
            }
        }
    }

    /** [proof] answers null when it was called off, or has already said what went wrong. */
    private fun delete(proof: suspend (email: String) -> ServerCredential?) {
        val asked = _state.value.deletion
        if (_state.value.busy || asked?.role == null) return
        _state.update { it.copy(busy = true, deletion = asked.copy(running = true, problem = null)) }
        viewModelScope.launch {
            val email = caregiver.caregiverSession()?.email.orEmpty()
            val credential = proof(email)
            if (credential == null) {
                // Closing Google's sheet is a no to the question as well.
                _state.update { state ->
                    state.copy(busy = false, deletion = state.deletion?.takeIf { it.problem != null })
                }
                return@launch
            }
            when (val result = caregiver.deleteAccount(credential)) {
                is CaregiverResult.Ok -> _state.update {
                    CaregiverUiState(phase = CaregiverPhase.SIGN_IN, notice = R.string.caregiver_account_deleted)
                }
                is CaregiverResult.Failed -> {
                    // Some of the links may be gone. The page must not go on showing them.
                    if (result.kind == SyncErrorKind.DELETE_UNFINISHED) loadDashboard()
                    deletionFailed(result.kind)
                    _state.update { it.copy(busy = false) }
                }
                CaregiverResult.NeedsSignIn, CaregiverResult.NotConnected ->
                    _state.update { it.copy(busy = false, deletion = null, phase = CaregiverPhase.SIGN_IN) }
            }
        }
    }

    /** Back to the question, with what went wrong in it. */
    private fun deletionFailed(kind: SyncErrorKind) = _state.update { state ->
        // Unless the login has ended meanwhile: then logging in comes first.
        val question = state.deletion?.takeIf { state.phase == CaregiverPhase.DASHBOARD }
        state.copy(deletion = question?.copy(running = false, problem = kind))
    }

    /**
     * Loads the patient list and the selected patient's progress.
     *
     * Offline is not an error state here: the copies saved on this phone are shown,
     * labelled with when they were fetched. Only with nothing saved and no connection
     * does the dashboard have to say it cannot show anything.
     */
    private suspend fun loadDashboard() {
        _state.update { it.copy(busy = true) }
        loadedAt = null
        val before = loadError
        loadError = null
        when (val result = caregiver.patients()) {
            is CaregiverResult.Ok -> {
                val patients = result.value
                // Somebody who was being waited for and is now here has said yes.
                val asked = _state.value.requests.filter { it.isPending }.map { it.patientShareId }
                val accepted = patients.firstOrNull { it.shareId != null && it.shareId in asked }
                val selected = choose(patients, accepted?.email)
                _state.update {
                    it.copy(patients = patients, selectedEmail = selected, offline = false)
                }
                if (accepted != null) {
                    _state.update {
                        it.copy(
                            notice = R.string.doctor_request_accepted,
                            noticeEmail = accepted.name ?: accepted.email,
                        )
                    }
                }
                loadRequests()
                if (selected != null) showPatient(selected)
                else _state.update { it.copy(patient = null) }
                if (loadError == null) {
                    if (!_state.value.offline) loadedAt = clock()
                    // Only its own: an error about something they did stays to be read.
                    if (before != null) _state.update { if (it.error == before) it.copy(error = null) else it }
                }
            }
            is CaregiverResult.Failed -> {
                val cached = caregiver.cachedPatients()
                if (cached.isEmpty()) {
                    loadError = result.kind
                    _state.update { it.copy(error = result.kind, patients = emptyList(), patient = null) }
                } else {
                    val selected = choose(cached)
                    _state.update {
                        it.copy(patients = cached, selectedEmail = selected, offline = true)
                    }
                    // Without figures to carry the label, the page has to say it in words.
                    if (selected == null || !showCachedPatient(selected)) {
                        loadError = result.kind
                        _state.update { it.copy(error = result.kind, patient = null) }
                    }
                }
                // Their own ID is on the phone, and can be read out without a connection.
                loadRequests()
            }
            CaregiverResult.NeedsSignIn -> _state.update {
                it.copy(phase = CaregiverPhase.SIGN_IN, password = "")
            }
            CaregiverResult.NotConnected -> Unit
        }
        _state.update { it.copy(busy = false, checked = true) }
    }

    /**
     * Whose figures to load. A doctor opens a patient from the list, so nobody is chosen for them;
     * a family member, who mostly has one, sees that one straight away.
     */
    private fun choose(patients: List<LinkedPatient>, accepted: String? = null): String? {
        val current = _state.value.selectedEmail?.takeIf { email -> patients.any { it.email == email } }
        return if (entryRole == LinkRole.DOCTOR) current else accepted ?: current ?: patients.firstOrNull()?.email
    }

    /** Changes the page only while it is still about [email]: they may have gone back meanwhile. */
    private fun updateFor(email: String, change: (CaregiverUiState) -> CaregiverUiState) =
        _state.update { if (it.selectedEmail == email) change(it) else it }

    /** Fetches one patient's progress, falling back to the saved copy if that fails. */
    private suspend fun showPatient(email: String) {
        val patient = _state.value.patients.firstOrNull { it.email == email } ?: return
        updateFor(email) { it.copy(plan = null, planLoaded = false) }
        if (patient.role == LinkRole.DOCTOR) loadPlan(patient)
        when (val result = caregiver.patientSnapshot(patient)) {
            is CaregiverResult.Ok -> {
                updateFor(email) {
                    it.copy(
                        patient = dashboardPatient(patient, result.value, fetchedAtMillis = null),
                        offline = false,
                    )
                }
            }
            is CaregiverResult.Failed -> {
                if (result.kind == SyncErrorKind.NO_BACKUP_THERE) {
                    // Linked, but nothing backed up yet (or the link was removed and
                    // the list has not caught up). Either way there is nothing to show,
                    // and a stale saved copy must not pretend otherwise after a revoke
                    // the server has just confirmed... but NO_BACKUP_THERE cannot tell
                    // "never backed up" from "revoked", so the saved copy is dropped
                    // from the screen rather than shown as current.
                    updateFor(email) {
                        it.copy(
                            patient = DashboardPatient(patient = patient, name = patient.name, noBackupYet = true),
                        )
                    }
                } else if (!showCachedPatient(email)) {
                    loadError = result.kind
                    updateFor(email) { it.copy(error = result.kind, patient = null) }
                }
            }
            CaregiverResult.NeedsSignIn -> _state.update { it.copy(phase = CaregiverPhase.SIGN_IN) }
            CaregiverResult.NotConnected -> Unit
        }
    }

    /** Shows the saved copy, if there is one. True when something is now on screen. */
    private suspend fun showCachedPatient(email: String): Boolean {
        val patient = _state.value.patients.firstOrNull { it.email == email } ?: return false
        val cached = caregiver.cachedSnapshot(patient) ?: return false
        updateFor(email) {
            it.copy(
                patient = dashboardPatient(patient, cached.first, fetchedAtMillis = cached.second),
                offline = true,
            )
        }
        return true
    }

    private fun dashboardPatient(
        patient: LinkedPatient,
        snapshot: PatientSnapshot,
        fetchedAtMillis: Long?,
    ): DashboardPatient {
        val today = LocalDate.now().toEpochDay()
        // The same charts the patient sees on Progress, over the same 90 days, built
        // from the snapshot with the same Trends rules -- so family/doctor and patient
        // are never shown two different lines for the same joint. The patient's own
        // week-start setting does not travel in the backup, so weeks start on Monday
        // (the Trends default); the figures are the same either way, only the bars'
        // edges move.
        val fromDay = today - CHART_DAYS
        val sessions = snapshot.snapshot.sessions.filter { it.day in fromDay..today }
        val walks = snapshot.snapshot.walks.filter { it.day in fromDay..today }
        return DashboardPatient(
            patient = patient,
            name = snapshot.profile?.patientName?.takeIf { it.isNotBlank() } ?: patient.name,
            summary = CaregiverSummary.from(snapshot.snapshot, LocalDate.now()),
            backupUpdatedAtMillis = snapshot.backupUpdatedAtMillis ?: patient.backupUpdatedAtMillis,
            nextVisitEpochDay = snapshot.profile?.nextVisitEpochDay,
            fetchedAtMillis = fetchedAtMillis,
            planItems = snapshot.snapshot.planExercises.filter { it.activeOn(today) },
            medicines = snapshot.snapshot.medicines.filter { it.activeOn(today) },
            exercisesToday = Progress.exerciseProgress(today, snapshot.snapshot.planExercises, snapshot.snapshot.sessions),
            dosesToday = Progress.doseSlots(today, snapshot.snapshot.medicines, snapshot.snapshot.doseLogs),
            trends = TrendData(
                rom = Trends.rom(sessions),
                weeks = Trends.weeks(fromDay, today, snapshot.snapshot.planExercises, sessions),
                stepWeeks = Trends.stepWeeks(fromDay, today, walks),
            ),
        )
    }

    // ----- the doctor's plan ----------------------------------------------------------------

    /** The plan page has just sent [plan] to [to]. */
    fun planSent(plan: StoredPlan, to: LinkedPatient) = _state.update {
        // Somebody else may have been selected meanwhile; their card must not show this plan.
        val shown = it.patient?.patient?.email == to.email
        it.copy(
            plan = if (shown) plan else it.plan,
            planLoaded = shown || it.planLoaded,
            error = null,
            notice = R.string.doctor_plan_sent,
            noticeEmail = to.name ?: to.email,
        )
    }

    /** Quiet when it fails: the card then says nothing about a plan, and writing one asks again. */
    private suspend fun loadPlan(patient: LinkedPatient) {
        val result = caregiver.patientPlan(patient.email)
        if (result is CaregiverResult.Ok && _state.value.selectedEmail == patient.email) {
            _state.update { it.copy(plan = result.value, planLoaded = true) }
        }
    }

    companion object {
        /** Chart window, matching the patient Progress screen (HistoryViewModel.CHART_DAYS). */
        const val CHART_DAYS = 90L

        /** Coming back sooner than this shows what is there, without asking the cloud again. */
        const val FRESH_MILLIS = 60_000L

        /** After a week a "no" is old news, and the list is for what is going on now. */
        private const val DECLINED_SHOWN_MILLIS = 7L * 24 * 60 * 60 * 1000

        val Factory = physioViewModelFactory {
            CaregiverViewModel(it.caregiverRepository, it.googleAccounts)
        }

        fun factory(role: LinkRole) = physioViewModelFactory {
            CaregiverViewModel(it.caregiverRepository, it.googleAccounts, role)
        }
    }
}

enum class CaregiverPhase { LOADING, SIGN_IN, DASHBOARD }

/** One patient on the dashboard: who, the summary, and how old the figures are. */
data class DashboardPatient(
    val patient: LinkedPatient,
    val name: String? = null,
    val summary: CaregiverSummary? = null,
    val backupUpdatedAtMillis: Long? = null,
    val nextVisitEpochDay: Long? = null,
    /** Set when this is the copy saved on this phone, fetched at this time. */
    val fetchedAtMillis: Long? = null,
    /** Linked, but the server holds no backup for them yet. */
    val noBackupYet: Boolean = false,
    /** The plan as the patient's phone had it at the time of the backup. */
    val planItems: List<PlanExerciseEntity> = emptyList(),
    val medicines: List<MedicineEntity> = emptyList(),
    /** Today's exercises and doses, one by one, as far as the backup knows. */
    val exercisesToday: List<ExerciseProgress> = emptyList(),
    val dosesToday: List<DoseSlot> = emptyList(),
    /**
     * The Progress charts (range of motion, weekly adherence, steps) over the last
     * 90 days of the backup, for the dashboard to draw with the patient's own chart
     * components. Null when there is no backup to draw from.
     */
    val trends: TrendData? = null,
)

/** The question about deleting the account, while it is open. */
data class AccountDeletion(
    /** Whose account it is. Null when it cannot be deleted here, and [problem] says why. */
    val role: AccountRole? = null,
    val hasPassword: Boolean = false,
    /** They said yes, and it is happening. */
    val running: Boolean = false,
    val problem: SyncErrorKind? = null,
)

/** The family member screens while somebody is using them. */
data class CaregiverUiState(
    val phase: CaregiverPhase = CaregiverPhase.LOADING,
    val busy: Boolean = false,
    /** Asked at least once who they are linked to. Until then an empty list means nothing. */
    val checked: Boolean = false,
    val email: String = "",
    /** Never saved anywhere. */
    val password: String = "",
    val createAccount: Boolean = false,
    val passwordTooShort: Boolean = false,
    val emailMalformed: Boolean = false,
    /** The invite code typed alongside sign-in. */
    val inviteCode: String = "",
    /** The invite code typed on the dashboard, to link somebody else. */
    val linkCode: String = "",
    val codeFormatError: Boolean = false,
    /** The doctor's own ID, which the patient sees on the request. Null until it is known. */
    val shareId: String? = null,
    /** The patient's email address or ID, as the doctor is typing it. */
    val patientQuery: String = "",
    val patientQueryInvalid: Boolean = false,
    /** The patient that found, who has not been asked yet. */
    val found: FoundPatient? = null,
    /** Requests that have not been accepted: waiting, or declined in the last week. */
    val requests: List<LinkRequest> = emptyList(),
    val patients: List<LinkedPatient> = emptyList(),
    val selectedEmail: String? = null,
    val patient: DashboardPatient? = null,
    /** Showing saved copies because the cloud could not be reached. */
    val offline: Boolean = false,
    val error: SyncErrorKind? = null,
    val googleProblem: GoogleProblem? = null,
    val notice: Int? = null,
    val noticeEmail: String? = null,
    /** The plan the selected patient has from a doctor, and whether that is known yet. */
    val plan: StoredPlan? = null,
    val planLoaded: Boolean = false,
    /** Being asked whether to delete the account, or having it deleted. */
    val deletion: AccountDeletion? = null,
) {
    /** What to call [patient]. Somebody linked by a code is known by name only from their records. */
    fun nameOf(patient: LinkedPatient): String =
        patient.name ?: this.patient?.takeIf { it.patient.email == patient.email }?.name ?: patient.email

    /** Whose figures a family member is looking at. */
    val followedName: String? get() = patients.firstOrNull { it.email == selectedEmail }?.let(::nameOf)

    val requestsWaiting: Int get() = requests.count { it.isPending }

    val signInReady: Boolean
        get() = !busy && email.isNotBlank() && password.isNotBlank()

    val googleReady: Boolean
        get() = !busy
}
