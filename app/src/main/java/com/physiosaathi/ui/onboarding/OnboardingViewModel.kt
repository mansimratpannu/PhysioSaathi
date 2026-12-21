package com.physiosaathi.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AuthResult
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.Credentials
import com.physiosaathi.account.SecurityQuestions
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Dose
import com.physiosaathi.domain.PlannedExercise
import com.physiosaathi.domain.StepGoalAdvice
import com.physiosaathi.domain.StepGoalReason
import com.physiosaathi.domain.Walking
import com.physiosaathi.domain.Planner
import com.physiosaathi.domain.StarterPlan
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.sync.BackupPeek
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.sync.GoogleBackup
import com.physiosaathi.sync.GoogleBackupStep
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.ui.account.GoogleProblem
import android.content.Context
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
enum class OnboardingStep { LANGUAGE, ACCOUNT, GOAL, DETAILS, ABOUT_YOU, PLAN, PERMISSIONS }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.LANGUAGE,
    val patientName: String = "",
    val doctorName: String = "",
    val nextVisit: LocalDate? = null,
    val showNameError: Boolean = false,
    /** Everything the questions collect, built up as the pages go by and saved at the end. */
    val profile: PatientProfile = PatientProfile(),
    val plan: StarterPlanState = StarterPlanState(),
    val account: AccountFields = AccountFields(),
) {
    /** The goal decides which later questions and which permissions are worth showing. */
    val goal: Goal? get() = profile.goal
}

/** The account being created, while it is being typed. */
/** Whether the account page is making a new account or fetching one that already exists. */
enum class AccountMode { CREATE, RECOVER }

data class AccountFields(
    val mode: AccountMode = AccountMode.CREATE,
    /** Only used when recovering: where the backup lives. */
    val serverAddress: String = "",
    /** Set once a recovery has actually landed, so [OnboardingViewModel.finish] knows. */
    val recovered: Boolean = false,
    /** Why a recovery failed, in the patient's words rather than the server's. */
    val recoveryError: SyncErrorKind? = null,
    /** Whether the last recovery tried was with Google, which changes how some errors read. */
    val recoveringWithGoogle: Boolean = false,
    /** The Google sheet itself failed, before anything reached the server. */
    val googleProblem: GoogleProblem? = null,
    val email: String = "",
    val password: String = "",
    val repeatPassword: String = "",
    val questionId: String = SecurityQuestions.DEFAULT.id,
    val answer: String = "",
    /** On by default: skipping recovery must be a decision, not the easy path. */
    val recoveryEnabled: Boolean = true,
    /** Sign-up found an account already on this phone; guide to Log in. */
    val accountExists: Boolean = false,
    val problems: List<CredentialProblem> = emptyList(),
    val created: Boolean = false,
    val busy: Boolean = false,
    /**
     * A backup was found on the server, made at this time, and the patient is being
     * asked whether to bring it back. Nothing is downloaded until they say yes.
     */
    val pendingBackupAt: Long? = null,
) {
    /** Everything filled in. Checked here so the Next button can be disabled, not just scolded. */
    /** A Google recovery needs only the address: Google proves who they are. */
    val readyToRecoverWithGoogle: Boolean get() = serverAddress.isNotBlank()

    /** Enough typed to ask the server. The password's strength is the server's business. */
    // No answer required here: the question fields live on the Create tab, and recovery
    // being on by default must not silently block bringing records back.
    val readyToRecover: Boolean
        get() = serverAddress.isNotBlank() && email.isNotBlank() && password.isNotEmpty()

    val complete: Boolean
        get() = email.isNotBlank() && password.isNotBlank() &&
            repeatPassword.isNotBlank() && (!recoveryEnabled || answer.isNotBlank())
}

/**
 * The suggested plan while it is being looked at and changed.
 *
 * [items] starts as [StarterPlan.items] and is whatever the person has left it as. [declined]
 * means they chose to make their own instead, which is a different thing from having removed
 * every line: one is a decision, the other may be an accident, and only the decision skips
 * the plan entirely.
 */
data class StarterPlanState(
    val suggested: StarterPlan = StarterPlan(emptyList(), emptyList()),
    val items: List<PlannedExercise> = emptyList(),
    val declined: Boolean = false,
    /**
     * The answers this plan was built from, so stepping back a page and forward again does
     * not silently throw away numbers the person has just finished adjusting. The plan is
     * rebuilt only when the answers behind it actually changed.
     */
    val builtFrom: PatientProfile? = null,
    /** The recommended daily step count, 0 when walking is not something to set a target for. */
    val stepGoal: Int = Walking.DEFAULT_STEP_GOAL,
    /** Why the step goal came out as it did, so the patient can argue with the reasoning. */
    val stepGoalReasons: List<StepGoalReason> = emptyList(),
)

/**
 * Holds what the user typed during onboarding.
 * Because it is a ViewModel, the typed text survives the screen being recreated
 * when the language changes.
 */
class OnboardingViewModel(
    private val settings: SettingsRepository,
    private val plan: PlanRepository,
    private val accounts: AccountRepository,
    private val sync: SyncRepository,
    private val google: GoogleAccounts,
) : ViewModel() {

    /** Whether to offer restoring with Google at all: only when this build has a client id. */
    val googleOffered: Boolean get() = google.isConfigured()

    private val googleBackup = GoogleBackup(sync::hasSession)

    /** Who Google said this is, held while the restore prompt is answered. */
    private var pendingGoogleIdentity: com.physiosaathi.account.GoogleIdentity? = null

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    fun setAccountEmail(value: String) = updateAccount { it.copy(email = value, problems = emptyList()) }
    fun setAccountPassword(value: String) = updateAccount { it.copy(password = value, problems = emptyList()) }
    fun setAccountRepeat(value: String) = updateAccount { it.copy(repeatPassword = value, problems = emptyList()) }
    fun setSecurityQuestion(id: String) = updateAccount { it.copy(questionId = id) }
    fun setSecurityAnswer(value: String) = updateAccount { it.copy(answer = value) }
    fun setRecoveryEnabled(enabled: Boolean) = updateAccount {
        it.copy(recoveryEnabled = enabled, answer = if (enabled) it.answer else "")
    }
    fun loginFinished() {
        _state.update { it.copy(step = OnboardingStep.PERMISSIONS, account = it.account.copy(recovered = true)) }
    }

    private fun updateAccount(block: (AccountFields) -> AccountFields) =
        _state.update { it.copy(account = block(it.account)) }

    /**
     * Creates the account, then moves on.
     *
     * Done here rather than at the end of onboarding on purpose: hashing takes a moment, and
     * somebody who finds out on the last page that their password was rejected has to walk
     * back through every question to fix it.
     */
    fun setAccountMode(mode: AccountMode) = updateAccount {
        // Clearing the errors too: a problem reported about the other job is just noise here.
        it.copy(mode = mode, problems = emptyList(), recoveryError = null, googleProblem = null, accountExists = if (mode == AccountMode.CREATE) false else it.accountExists)
    }

    fun setRecoveryServerAddress(value: String) = updateAccount {
        it.copy(serverAddress = value, recoveryError = null)
    }

    /**
     * Fetches an existing account's backup onto this phone, then makes a local account for it.
     *
     * Order matters. The server is asked first, so somebody who mistyped their password is told
     * so instead of ending up with a local account and no records. Only once the backup is
     * actually down does a local account get made, using the same email and password they have
     * just proved against the server -- one password for the person, not one per device.
     *
     * The security question is asked for even here, because it unlocks this phone when there is
     * no internet to ask a server anything.
     */
    fun recoverAccount() {
        val fields = _state.value.account
        if (fields.busy) return

        // Only the shape of what they typed is checked here, not the strength of it. The
        // password is an existing one being proved against a server, so judging it by today's
        // rules would lock out somebody whose account predates them.
        val problems = buildList {
            Credentials.checkEmail(fields.email)?.let { add(it) }
            if (fields.password.isEmpty()) add(CredentialProblem.PASSWORD_TOO_SHORT)
        }
        if (problems.isNotEmpty() || fields.serverAddress.isBlank()) {
            updateAccount { it.copy(problems = problems) }
            return
        }

        updateAccount {
            it.copy(busy = true, problems = emptyList(), recoveryError = null, googleProblem = null, recoveringWithGoogle = false)
        }
        googleBackup.cancel()
        pendingGoogleIdentity = null
        viewModelScope.launch {
            // Ask first, download second: they are told a backup exists and when it
            // was made, and choose. Nothing on this phone is replaced by asking.
            when (val peek = sync.peekBackup(
                fields.serverAddress,
                com.physiosaathi.sync.ServerCredential.Password(fields.email, fields.password),
            )) {
                is BackupPeek.Found -> {
                    updateAccount { it.copy(busy = false, pendingBackupAt = peek.updatedAtMillis) }
                    return@launch
                }
                BackupPeek.None -> {
                    updateAccount { it.copy(busy = false, recoveryError = SyncErrorKind.NO_BACKUP_THERE) }
                    return@launch
                }
                is BackupPeek.Failed -> {
                    updateAccount { it.copy(busy = false, recoveryError = peek.kind) }
                    return@launch
                }
            }
        }
    }

    /** The patient said yes to the found backup: bring it down and make the local account. */
    fun confirmRecover() {
        val fields = _state.value.account
        if (fields.busy || fields.pendingBackupAt == null) return
        updateAccount { it.copy(busy = true, pendingBackupAt = null, recoveryError = null) }
        val identity = pendingGoogleIdentity
        if (identity != null) {
            viewModelScope.launch {
                val outcome = sync.recoverOnThisDevice(
                    fields.serverAddress,
                    com.physiosaathi.sync.ServerCredential.Google(identity.idToken),
                )
                if (outcome is SyncOutcome.Failed) {
                    updateAccount { it.copy(busy = false, recoveryError = outcome.kind) }
                    return@launch
                }
                accounts.signInWithGoogle(identity)
                pendingGoogleIdentity = null
                updateAccount { it.copy(busy = false, recovered = true, password = "") }
                _state.update { it.copy(step = OnboardingStep.PERMISSIONS) }
            }
            return
        }
        viewModelScope.launch {
            val outcome = sync.recoverOnThisDevice(
                address = fields.serverAddress,
                email = fields.email,
                password = fields.password,
            )
            if (outcome is SyncOutcome.Failed) {
                updateAccount { it.copy(busy = false, recoveryError = outcome.kind) }
                return@launch
            }

            // The backup is down. Give this phone a local account so they can get back in
            // without a server next time.
            val result = accounts.signUp(
                // The restored name, which is the one on their records, not the box on a page
                // they skipped past.
                name = settings.settings.first().patientName.ifBlank { _state.value.patientName },
                email = fields.email,
                password = fields.password,
                repeatPassword = fields.password,
                securityQuestion = if (fields.recoveryEnabled && fields.answer.isNotBlank()) fields.questionId else "",
                securityAnswer = if (fields.recoveryEnabled && fields.answer.isNotBlank()) fields.answer else "",
            )
            if (result is AuthResult.Invalid) {
                updateAccount { it.copy(busy = false, problems = result.problems) }
                return@launch
            }
            updateAccount { it.copy(busy = false, recovered = true) }
            // Their details, plan and history are already here, so the questions those pages ask
            // have been answered. Straight to permissions.
            _state.update { it.copy(step = OnboardingStep.PERMISSIONS) }
        }
    }

    /**
     * Brings a Google account's backup down onto this phone, then makes the local account for it.
     *
     * No password and no security question: Google proves who they are, and a Google account
     * on the phone is unlocked by Google too. The same order as [recoverAccount] -- the server
     * first, the local account only once the records are actually here.
     *
     * If the server says this email has an older account made with a password, the patient is
     * told to type that password in the box above and press again, which joins the two and
     * keeps that backup. Starting fresh is not offered here: it deletes the very backup they
     * came to get back.
     */
    fun recoverWithGoogle(activityContext: Context) {
        val fields = _state.value.account
        if (fields.busy || !fields.readyToRecoverWithGoogle) return
        updateAccount {
            it.copy(busy = true, problems = emptyList(), recoveryError = null, googleProblem = null, recoveringWithGoogle = true)
        }
        viewModelScope.launch {
            // Peek, do not download yet: the prompt comes first.
            var peek: BackupPeek? = null
            val restore: suspend (com.physiosaathi.sync.ServerCredential) -> SyncOutcome = { credential ->
                when (val found = sync.peekBackup(fields.serverAddress, credential)) {
                    is BackupPeek.Found -> { peek = found; SyncOutcome.AlreadyUpToDate }
                    BackupPeek.None -> { peek = found; SyncOutcome.Failed(SyncErrorKind.NO_BACKUP_THERE) }
                    is BackupPeek.Failed -> SyncOutcome.Failed(found.kind)
                }
            }
            val step = if (googleBackup.waitingForChoice && fields.password.isNotEmpty()) {
                googleBackup.joinWithPassword(fields.password)
            } else {
                // A token left from an earlier try that found nothing would skip the sheet, and the
                // sheet is what says who this person is. Without it there is no local account to make.
                sync.forgetToken(keepStored = true)
                googleBackup.start(expectedSubject = null, signIn = { google.signIn(activityContext) }, action = restore)
            }
            when (step) {
                GoogleBackupStep.Cancelled -> updateAccount { it.copy(busy = false) }
                is GoogleBackupStep.SheetFailed -> updateAccount {
                    it.copy(busy = false, googleProblem = if (step.noAccountOnPhone) GoogleProblem.NO_ACCOUNT else GoogleProblem.FAILED)
                }
                is GoogleBackupStep.NeedsAccountPassword -> updateAccount {
                    it.copy(busy = false, recoveryError = step.error ?: SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
                }
                is GoogleBackupStep.Done -> {
                    val outcome = step.outcome
                    val identity = step.identity
                    if (outcome is SyncOutcome.Failed || identity == null) {
                        val kind = (outcome as? SyncOutcome.Failed)?.kind ?: SyncErrorKind.GOOGLE_REFUSED
                        updateAccount { it.copy(busy = false, recoveryError = kind) }
                        return@launch
                    }
                    // Found, not downloaded: ask before anything is replaced.
                    pendingGoogleIdentity = identity
                    updateAccount {
                        it.copy(
                            busy = false,
                            pendingBackupAt = (peek as? BackupPeek.Found)?.updatedAtMillis,
                        )
                    }
                }
            }
        }
    }

    fun dismissGoogleProblem() = updateAccount { it.copy(googleProblem = null) }

    /** "Not now" on the found-backup prompt. Nothing was downloaded or replaced. */
    fun dismissRecoverPrompt() {
        pendingGoogleIdentity = null
        googleBackup.cancel()
        updateAccount { it.copy(pendingBackupAt = null, busy = false) }
        viewModelScope.launch { sync.forgetToken() }
    }

    fun createAccount() {
        val fields = _state.value.account
        if (fields.busy) return
        val problems = Credentials.checkSignUp(
            name = _state.value.patientName,
            email = fields.email,
            password = fields.password,
            repeat = fields.repeatPassword,
        )
        if (problems.isNotEmpty()) {
            updateAccount { it.copy(problems = problems) }
            return
        }
        updateAccount { it.copy(busy = true) }
        viewModelScope.launch {
            val result = accounts.signUp(
                name = _state.value.patientName,
                email = fields.email,
                password = fields.password,
                repeatPassword = fields.repeatPassword,
                securityQuestion = if (fields.recoveryEnabled) fields.questionId else "",
                securityAnswer = if (fields.recoveryEnabled) fields.answer else "",
            )
            when (result) {
                AuthResult.Ok -> {
                    updateAccount { it.copy(busy = false, created = true, password = "", repeatPassword = "") }
                    next()
                }
                is AuthResult.Invalid -> updateAccount { it.copy(busy = false, problems = result.problems) }
                // An account already here: nothing is overwritten, and marching on as if
                // sign-up worked strands them. Send them to Log in and say why.
                AuthResult.AccountExists -> updateAccount {
                    it.copy(busy = false, accountExists = true, mode = AccountMode.RECOVER, password = "", repeatPassword = "")
                }
                else -> updateAccount { it.copy(busy = false) }
            }
        }
    }

    /**
     * Make the account from a Google sign-in instead of an email and a password.
     *
     * The same button as signing in, because to Google they are the same act: it hands back who
     * this is, and [AccountRepository.signInWithGoogle] makes the account if there is not one
     * already. A patient should not have to know in advance whether they are new here.
     *
     * No backup is looked for. That is the other button, on the other half of the toggle, and
     * somebody creating an account has said they are starting fresh -- quietly pulling down a
     * backup they did not ask for is how data gets overwritten.
     */
    fun signUpWithGoogle(activityContext: Context) {
        if (_state.value.account.busy) return
        updateAccount { it.copy(busy = true, problems = emptyList(), googleProblem = null, recoveringWithGoogle = false) }
        viewModelScope.launch {
            when (val outcome = google.signIn(activityContext)) {
                // Closing the sheet is a decision, not a failure, so it says nothing.
                GoogleSignInResult.Cancelled -> updateAccount { it.copy(busy = false) }
                GoogleSignInResult.NoAccountOnPhone -> updateAccount {
                    it.copy(busy = false, googleProblem = GoogleProblem.NO_ACCOUNT)
                }
                is GoogleSignInResult.Failed -> updateAccount {
                    it.copy(busy = false, googleProblem = GoogleProblem.FAILED)
                }
                is GoogleSignInResult.Ok -> {
                    val identity = outcome.identity
                    when (accounts.signInWithGoogle(identity)) {
                        // AccountExists is NOT success here: it means this phone already has
                        // an account belonging to somebody else, and the repository refused
                        // rather than replace their plan and history. Advancing onboarding
                        // would march on as if sign-up had worked when it had not.
                        AuthResult.AccountExists -> updateAccount {
                            it.copy(busy = false, googleProblem = GoogleProblem.DIFFERENT_ACCOUNT)
                        }
                        AuthResult.Ok -> {
                            // The name box is the greeting on every screen after this. If it was
                            // left empty, Google's own name for them beats an empty greeting.
                            val fromGoogle = identity.displayName.trim()
                                .ifBlank { identity.email.substringBefore('@') }
                            if (_state.value.patientName.isBlank()) setPatientName(fromGoogle)
                            updateAccount { it.copy(busy = false, created = true, password = "", repeatPassword = "") }
                            next()
                        }
                        else -> updateAccount { it.copy(busy = false, googleProblem = GoogleProblem.FAILED) }
                    }
                }
            }
        }
    }

    fun next() = _state.update { s ->
        val nextStep = OnboardingStep.entries.getOrElse(s.step.ordinal + 1) { s.step }
        // The plan is built on the way in, from the answers as they stand at that moment --
        // not earlier, or it would be built before the questions were answered.
        val plan = if (nextStep == OnboardingStep.PLAN && s.plan.builtFrom != s.profile) {
            buildPlan(s.profile)
        } else {
            s.plan
        }
        s.copy(step = nextStep, plan = plan)
    }

    private fun buildPlan(profile: PatientProfile): StarterPlanState {
        val suggested = Planner.build(profile)
        return StarterPlanState(
            suggested = suggested,
            items = suggested.items,
            declined = false,
            builtFrom = profile,
            stepGoal = StepGoalAdvice.recommend(profile),
            stepGoalReasons = StepGoalAdvice.reasons(profile),
        )
    }

    fun setStepGoal(steps: Int) = _state.update { s ->
        s.copy(plan = s.plan.copy(stepGoal = steps.coerceAtLeast(0)))
    }

    fun back() = _state.update { s ->
        val previous = OnboardingStep.entries.getOrElse(s.step.ordinal - 1) { s.step }
        // Step back over the account page once there is an account. The page would come up
        // filled in and still offering to make one, and pressing the button again would be
        // refused for an email already in use -- their own. Nothing on it can be changed by
        // then either: the account is made, and changing the password lives in Settings.
        val settled = s.account.created || s.account.recovered
        val step = if (previous == OnboardingStep.ACCOUNT && settled) {
            OnboardingStep.entries.getOrElse(previous.ordinal - 1) { previous }
        } else {
            previous
        }
        s.copy(step = step)
    }

    fun setGoal(goal: Goal) = _state.update { it.copy(profile = it.profile.copy(goal = goal)) }

    fun setProfile(profile: PatientProfile) = _state.update { it.copy(profile = profile) }

    // ----- The suggested plan -------------------------------------------------------------

    fun setSets(index: Int, value: Int) = editDose(index) { it.copy(sets = value) }

    fun setReps(index: Int, value: Int) = editDose(index) { it.copy(repsPerSet = value) }

    fun setTimesPerDay(index: Int, value: Int) = editDose(index) { it.copy(timesPerDay = value) }

    private fun editDose(index: Int, change: (Dose) -> Dose) = _state.update { s ->
        val items = s.plan.items.toMutableList()
        val item = items.getOrNull(index) ?: return@update s
        items[index] = item.copy(dose = change(item.dose))
        s.copy(plan = s.plan.copy(items = items))
    }

    fun removeFromPlan(index: Int) = _state.update { s ->
        s.copy(plan = s.plan.copy(items = s.plan.items.filterIndexed { i, _ -> i != index }))
    }

    /** Start with nothing and build it themselves. Not the same as having removed every line. */
    fun declinePlan() = _state.update { s ->
        s.copy(plan = s.plan.copy(items = emptyList(), declined = true))
    }

    /** Put the suggested plan back after removing lines, or after declining it. */
    fun restorePlan() = _state.update { s ->
        s.copy(plan = s.plan.copy(items = s.plan.suggested.items, declined = false))
    }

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

    /**
     * Look around first: finish with defaults and no plan.
     *
     * Eight pages before seeing the app is a lot to ask of somebody who was handed a
     * phone in a clinic. Everything onboarding collects can be filled in later --
     * name and details in My details, a plan in My plan -- and Home already prompts
     * for a plan when there is none. The disclaimer and language still come first:
     * those two are not setup, they are consent and comprehension.
     */
    fun skipSetup(onDone: () -> Unit) {
        viewModelScope.launch {
            settings.markOnboardingDone()
            onDone()
        }
    }

    /** Saves everything and finishes. Called from the last page, after the permissions. */
    fun finish(onDone: () -> Unit) {
        val s = _state.value

        // A recovered phone already holds the real name, profile, plan and history. Running the
        // ordinary finish would write the empty profile these pages collected straight over the
        // restored one and staple a starter plan onto a plan that is already there.
        if (s.account.recovered) {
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
            // Saved even when the plan is declined or deferred: a step goal is about walking,
            // and refusing a set of exercises says nothing about how far somebody wants to walk.
            if (s.plan.stepGoal > 0) settings.setStepGoal(s.plan.stepGoal)
            // Written one at a time through the ordinary repository, so a plan made here is
            // indistinguishable from one built by hand in the plan editor.
            val today = LocalDate.now().toEpochDay()
            s.plan.items.forEach { item ->
                plan.addExercise(
                    exerciseId = item.exercise.id,
                    side = item.side,
                    sets = item.dose.sets,
                    repsPerSet = item.dose.repsPerSet,
                    timesPerDay = item.dose.timesPerDay,
                    today = today,
                )
            }
            onDone()
        }
    }

    companion object {
        val Factory = physioViewModelFactory {
            OnboardingViewModel(it.settingsRepository, it.planRepository, it.accountRepository, it.syncRepository, it.googleAccounts)
        }
    }
}
