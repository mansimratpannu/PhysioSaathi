package com.physiosaathi.ui.caregiver

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.R
import com.physiosaathi.account.Credentials
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.TrendData
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.CaregiverSummary
import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.ProposalExercise
import com.physiosaathi.domain.ProposalProblem
import com.physiosaathi.domain.StoredProposal
import com.physiosaathi.domain.Trends
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.sync.InviteCode
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.PatientSnapshot
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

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
) : ViewModel() {

    private val _state = MutableStateFlow(CaregiverUiState())
    val state: StateFlow<CaregiverUiState> = _state.asStateFlow()

    val googleOffered: Boolean get() = google.isConfigured()

    init {
        viewModelScope.launch {
            val session = caregiver.caregiverSession()
            if (session == null) {
                _state.update {
                    it.copy(
                        phase = CaregiverPhase.SIGN_IN,
                        address = caregiver.suggestedCaregiverAddress(),
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        phase = CaregiverPhase.DASHBOARD,
                        address = session.address,
                        email = session.email,
                    )
                }
                loadDashboard()
            }
        }
    }

    fun setAddress(value: String) = _state.update { it.copy(address = value, error = null) }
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
        _state.update { it.copy(busy = true, error = null, passwordTooShort = false) }
        viewModelScope.launch {
            val result = caregiver.signInCaregiver(
                address = current.address,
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
        _state.update { it.copy(busy = true, error = null, googleProblem = null) }
        viewModelScope.launch {
            when (val result = google.signIn(context)) {
                is GoogleSignInResult.Ok -> afterSignIn(
                    caregiver.signInCaregiver(
                        address = current.address,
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
        // A draft written for one patient must never be sendable to another.
        _state.update {
            it.copy(
                selectedEmail = email,
                busy = true,
                error = null,
                notice = null,
                proposalNote = "",
                draftExercises = emptyList(),
                sentProposals = emptyList(),
            )
        }
        viewModelScope.launch {
            showPatient(email)
            _state.update { it.copy(busy = false) }
        }
    }

    fun refresh() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch { loadDashboard() }
    }

    fun signOut() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            caregiver.signOutCaregiver()
            _state.update {
                CaregiverUiState(
                    phase = CaregiverPhase.SIGN_IN,
                    address = caregiver.suggestedCaregiverAddress(),
                )
            }
        }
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
        when (val result = caregiver.patients()) {
            is CaregiverResult.Ok -> {
                val patients = result.value
                val selected = _state.value.selectedEmail
                    ?.takeIf { email -> patients.any { it.email == email } }
                    ?: patients.firstOrNull()?.email
                _state.update {
                    it.copy(patients = patients, selectedEmail = selected, offline = false)
                }
                if (selected != null) showPatient(selected)
                else _state.update { it.copy(patient = null) }
            }
            is CaregiverResult.Failed -> {
                val cached = caregiver.cachedPatients()
                if (cached.isEmpty()) {
                    _state.update { it.copy(error = result.kind, patients = emptyList(), patient = null) }
                } else {
                    val selected = _state.value.selectedEmail
                        ?.takeIf { email -> cached.any { it.email == email } }
                        ?: cached.first().email
                    _state.update {
                        it.copy(patients = cached, selectedEmail = selected, offline = true)
                    }
                    showCachedPatient(selected)
                }
            }
            CaregiverResult.NeedsSignIn -> _state.update {
                it.copy(phase = CaregiverPhase.SIGN_IN, password = "")
            }
            CaregiverResult.NotConnected -> Unit
        }
        _state.update { it.copy(busy = false) }
    }

    /** Fetches one patient's progress, falling back to the saved copy if that fails. */
    private suspend fun showPatient(email: String) {
        val patient = _state.value.patients.firstOrNull { it.email == email } ?: return
        when (val result = caregiver.patientSnapshot(patient)) {
            is CaregiverResult.Ok -> {
                _state.update {
                    it.copy(
                        patient = dashboardPatient(patient, result.value, fetchedAtMillis = null),
                        offline = false,
                        draftExercises = emptyList(),
                        proposalNote = "",
                        sentProposals = emptyList(),
                    )
                }
                if (patient.role == LinkRole.DOCTOR) loadSentProposals(patient.email)
            }
            is CaregiverResult.Failed -> {
                if (result.kind == SyncErrorKind.NO_BACKUP_THERE) {
                    // Linked, but nothing backed up yet (or the link was removed and
                    // the list has not caught up). Either way there is nothing to show,
                    // and a stale saved copy must not pretend otherwise after a revoke
                    // the server has just confirmed... but NO_BACKUP_THERE cannot tell
                    // "never backed up" from "revoked", so the saved copy is dropped
                    // from the screen rather than shown as current.
                    _state.update {
                        it.copy(
                            patient = DashboardPatient(patient = patient, noBackupYet = true),
                        )
                    }
                } else if (!showCachedPatient(email)) {
                    _state.update { it.copy(error = result.kind, patient = null) }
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
        _state.update {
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
            name = snapshot.profile?.patientName?.takeIf { it.isNotBlank() },
            summary = CaregiverSummary.from(snapshot.snapshot, LocalDate.now()),
            backupUpdatedAtMillis = snapshot.backupUpdatedAtMillis ?: patient.backupUpdatedAtMillis,
            nextVisitEpochDay = snapshot.profile?.nextVisitEpochDay,
            fetchedAtMillis = fetchedAtMillis,
            planItems = snapshot.snapshot.planExercises.filter { it.activeOn(today) },
            medicines = snapshot.snapshot.medicines.filter { it.activeOn(today) },
            trends = TrendData(
                rom = Trends.rom(sessions),
                weeks = Trends.weeks(fromDay, today, snapshot.snapshot.planExercises, sessions),
                stepWeeks = Trends.stepWeeks(fromDay, today, walks),
            ),
        )
    }

    // ----- doctor proposals -----------------------------------------------------------------

    fun setProposalNote(value: String) =
        _state.update { it.copy(proposalNote = value, proposalProblem = null, error = null) }

    /**
     * Adds an exercise to the draft proposal, pre-filled from the patient's current
     * plan when it is already there (so "change" starts from the truth), or with
     * gentle defaults when it is new.
     */
    fun addDraftExercise(exerciseId: String) {
        val current = _state.value
        if (current.draftExercises.any { it.exerciseId == exerciseId }) return
        val inPlan = current.patient?.planItems?.firstOrNull { it.exerciseId == exerciseId }
        val item = if (inPlan != null) {
            ProposalExercise(
                exerciseId = exerciseId,
                action = ProposalAction.CHANGE,
                sets = inPlan.sets,
                reps = inPlan.repsPerSet,
                timesPerDay = inPlan.timesPerDay,
                side = inPlan.side,
            )
        } else {
            ProposalExercise(exerciseId = exerciseId, action = ProposalAction.ADD)
        }
        _state.update {
            it.copy(draftExercises = it.draftExercises + item, proposalProblem = null)
        }
    }

    fun updateDraftExercise(index: Int, item: ProposalExercise) {
        _state.update { state ->
            state.copy(
                draftExercises = state.draftExercises.mapIndexed { i, old ->
                    if (i == index) item else old
                },
                proposalProblem = null,
            )
        }
    }

    fun removeDraftExercise(index: Int) {
        _state.update { state ->
            state.copy(draftExercises = state.draftExercises.filterIndexed { i, _ -> i != index })
        }
    }

    /** Validates and sends the draft proposal to the selected patient. */
    fun sendProposal() {
        val current = _state.value
        val patient = current.patient?.patient ?: return
        if (current.busy) return
        val proposal = DoctorProposal(
            note = current.proposalNote.trim(),
            exercises = current.draftExercises,
        )
        val problem = proposal.problem(Exercises.ALL.map { it.id }.toSet())
        if (problem != null) {
            _state.update { it.copy(proposalProblem = problem) }
            return
        }
        _state.update { it.copy(busy = true, error = null, notice = null, proposalProblem = null) }
        viewModelScope.launch {
            when (val result = caregiver.sendProposal(patient.email, proposal)) {
                is CaregiverResult.Ok -> {
                    _state.update {
                        it.copy(
                            busy = false,
                            proposalNote = "",
                            draftExercises = emptyList(),
                            notice = R.string.doctor_proposal_sent,
                        )
                    }
                    loadSentProposals(patient.email)
                }
                is CaregiverResult.Failed -> _state.update {
                    it.copy(busy = false, error = result.kind)
                }
                CaregiverResult.NeedsSignIn -> _state.update {
                    it.copy(busy = false, phase = CaregiverPhase.SIGN_IN)
                }
                CaregiverResult.NotConnected -> _state.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun loadSentProposals(patientEmail: String) {
        val result = caregiver.sentProposals(patientEmail)
        if (result is CaregiverResult.Ok) {
            _state.update { it.copy(sentProposals = result.value) }
        }
    }

    companion object {
        /** Chart window, matching the patient Progress screen (HistoryViewModel.CHART_DAYS). */
        const val CHART_DAYS = 90L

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
    /** The plan as of the backup, for the doctor's clinical view and proposal prefill. */
    val planItems: List<PlanExerciseEntity> = emptyList(),
    val medicines: List<MedicineEntity> = emptyList(),
    /**
     * The Progress charts (range of motion, weekly adherence, steps) over the last
     * 90 days of the backup, for the dashboard to draw with the patient's own chart
     * components. Null when there is no backup to draw from.
     */
    val trends: TrendData? = null,
)

/** The family member screens while somebody is using them. */
data class CaregiverUiState(
    val phase: CaregiverPhase = CaregiverPhase.LOADING,
    val busy: Boolean = false,
    val address: String = "",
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
    val patients: List<LinkedPatient> = emptyList(),
    val selectedEmail: String? = null,
    val patient: DashboardPatient? = null,
    /** Showing saved copies because the server could not be reached. */
    val offline: Boolean = false,
    val error: SyncErrorKind? = null,
    val googleProblem: GoogleProblem? = null,
    val notice: Int? = null,
    val noticeEmail: String? = null,
    /** The doctor's draft proposal for the selected patient. */
    val proposalNote: String = "",
    val draftExercises: List<ProposalExercise> = emptyList(),
    val proposalProblem: ProposalProblem? = null,
    /** Proposals already sent to the selected patient, with their status. */
    val sentProposals: List<StoredProposal> = emptyList(),
) {
    val signInReady: Boolean
        get() = !busy && address.isNotBlank() && email.isNotBlank() && password.isNotBlank()

    val googleReady: Boolean
        get() = !busy && address.isNotBlank()
}
