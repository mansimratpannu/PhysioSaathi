@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.ProposalProblem
import com.physiosaathi.domain.StoredProposal
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupJson
import com.physiosaathi.sync.BackupProfile
import com.physiosaathi.sync.CachedBackup
import com.physiosaathi.sync.CaregiverCache
import com.physiosaathi.sync.CaregiverInvite
import com.physiosaathi.sync.CaregiverLinks
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverServer
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.RedeemResult
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.googleIdentity
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The family member's / doctor's screens, driven through the real [CaregiverRepository]
 * against a scripted server. Only the network and the Google sheet are faked.
 *
 * Robolectric because a fetched snapshot is parsed with a real org.json.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CaregiverViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = ScriptedCaregiverServer()
    private val settings = SettingsRepository(MemoryPreferences())
    private val cache = ScriptedCaregiverCache()
    private val repo = CaregiverRepository(
        settings = settings,
        cache = cache,
        apiFactory = { server },
        encryptToken = { "enc:$it" },
        decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
    )
    private val made = mutableListOf<CaregiverViewModel>()
    private val today = todayEpochDay()

    @After
    fun tearDown() = made.forEach { it.viewModelScope.cancel() }

    private fun TestScope.viewModel(
        google: FakeGoogleAccounts = FakeGoogleAccounts(context),
        role: LinkRole = LinkRole.CAREGIVER,
    ): CaregiverViewModel = CaregiverViewModel(repo, google, role).also {
        made += it
        advanceUntilIdle()
    }

    /** A backup JSON for a patient with one current exercise/medicine and one ended pair. */
    private fun snapshotJson(name: String = "Mother"): JSONObject = BackupJson.write(
        BackupSnapshot(
            planExercises = listOf(
                PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2, startDay = today - 10),
                PlanExerciseEntity(id = 2, exerciseId = "ankle_pump", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 30, endDay = today - 1),
            ),
            medicines = listOf(
                MedicineEntity(id = 3, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today - 10),
                MedicineEntity(id = 4, name = "Old", dose = "x", timesOfDay = listOf(480), startDay = today - 30, endDay = today - 1),
            ),
        ),
        BackupProfile(patientName = name, nextVisitEpochDay = today + 14),
        updatedAtMillis = 1_800_000_000_000,
    )

    private suspend fun signInSession() {
        settings.setCaregiverSession("https://backup.example.com", "daughter@example.com", "enc:server-token")
    }

    private fun CaregiverViewModel.fillSignIn(code: String = "") {
        setAddress("https://backup.example.com")
        setEmail("daughter@example.com")
        setPassword("her-password")
        if (code.isNotEmpty()) setInviteCode(code)
    }

    // ----- arriving ---------------------------------------------------------------------

    @Test
    fun `no session means the sign-in form, with this phone's backup address suggested`() =
        runTest(main.dispatcher.scheduler) {
            settings.setServerAddress("https://backup.example.com")
            val vm = viewModel()

            val s = vm.state.value
            assertEquals(CaregiverPhase.SIGN_IN, s.phase)
            assertEquals("https://backup.example.com", s.address)
            assertFalse(s.busy)
            assertFalse("nothing typed yet", s.signInReady)
            assertTrue(s.googleReady)

            vm.fillSignIn()
            assertTrue(vm.state.value.signInReady)
        }

    @Test
    fun `typing clears the error that was about the old text`() = runTest(main.dispatcher.scheduler) {
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val vm = viewModel()
        vm.fillSignIn()
        vm.signInWithPassword()
        advanceUntilIdle()
        assertEquals(SyncErrorKind.SIGN_IN_REFUSED, vm.state.value.error)

        vm.setEmail("other@example.com")
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.emailMalformed)
    }

    @Test
    fun `a malformed email is stopped on the phone and never sent`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.setAddress("https://backup.example.com")
        vm.setEmail("not-an-email")
        vm.setPassword("her-password")
        vm.signInWithPassword()
        advanceUntilIdle()

        assertTrue(vm.state.value.emailMalformed)
        assertEquals(CaregiverPhase.SIGN_IN, vm.state.value.phase)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `creating an account with a short password is stopped, a proper one registers`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            vm.fillSignIn()
            vm.setCreateAccount(true)
            vm.setPassword("short")
            vm.signInWithPassword()
            advanceUntilIdle()
            assertTrue(vm.state.value.passwordTooShort)
            assertTrue(server.calls.isEmpty())

            vm.setPassword("a-long-enough-password")
            vm.signInWithPassword()
            advanceUntilIdle()
            assertEquals(listOf("register:daughter@example.com"), server.calls.filter { it.startsWith("register") })
            assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
            assertFalse(vm.state.value.passwordTooShort)
        }

    @Test
    fun `a refused sign-in stays on the form and says why`() = runTest(main.dispatcher.scheduler) {
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.TOO_MANY_TRIES)
        val vm = viewModel()
        vm.fillSignIn()
        vm.signInWithPassword()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(CaregiverPhase.SIGN_IN, s.phase)
        assertEquals(SyncErrorKind.TOO_MANY_TRIES, s.error)
        assertFalse(s.busy)
    }

    @Test
    fun `signing in with nobody linked yet is an empty dashboard, secrets cleared`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            vm.fillSignIn()
            vm.signInWithPassword()
            advanceUntilIdle()

            val s = vm.state.value
            assertEquals(CaregiverPhase.DASHBOARD, s.phase)
            assertEquals("daughter@example.com", s.email)
            assertEquals("", s.password)
            assertEquals("", s.inviteCode)
            assertTrue(s.patients.isEmpty())
            assertNull(s.patient)
            assertNull(s.selectedEmail)
            assertFalse(s.busy)
        }

    @Test
    fun `an invite code typed with sign-in is redeemed and that patient is shown`() =
        runTest(main.dispatcher.scheduler) {
            server.patientsAnswer = ApiResult.Ok(
                listOf(LinkedPatient("mother@example.com", linkedAtMillis = 1_000, backupUpdatedAtMillis = 2_000)),
            )
            server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
            val vm = viewModel()
            vm.fillSignIn(code = "k7qx-4m2p")
            vm.signInWithPassword()
            advanceUntilIdle()

            val s = vm.state.value
            assertTrue(server.calls.contains("redeem:K7QX-4M2P"))
            assertEquals("mother@example.com", s.selectedEmail)
            assertEquals(R.string.caregiver_linked_ok, s.notice)
            assertEquals("mother@example.com", s.noticeEmail)
            assertEquals("Mother", s.patient?.name)
        }

    @Test
    fun `a malformed invite code is a format error, not a server call, and sign-in still stands`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            vm.fillSignIn(code = "not a code!!")
            vm.signInWithPassword()
            advanceUntilIdle()

            val s = vm.state.value
            assertEquals(CaregiverPhase.DASHBOARD, s.phase)
            assertTrue(s.codeFormatError)
            assertEquals(SyncErrorKind.INVITE_INVALID, s.error)
            assertTrue(server.calls.none { it.startsWith("redeem") })
        }

    @Test
    fun `double-tapping sign-in sends it once`() = runTest(main.dispatcher.scheduler) {
        server.gate = CompletableDeferred()
        val vm = viewModel()
        vm.fillSignIn()
        vm.signInWithPassword()
        runCurrent()
        assertTrue(vm.state.value.busy)
        vm.signInWithPassword()
        runCurrent()
        server.gate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, server.calls.count { it.startsWith("signin") })
    }

    // ----- the dashboard ------------------------------------------------------------------

    @Test
    fun `an existing session opens straight on the dashboard with only current plan items`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            server.patientsAnswer = ApiResult.Ok(
                listOf(LinkedPatient("mother@example.com", 1_000, backupUpdatedAtMillis = 2_000)),
            )
            server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
            val vm = viewModel()

            val s = vm.state.value
            assertEquals(CaregiverPhase.DASHBOARD, s.phase)
            assertEquals("daughter@example.com", s.email)
            assertFalse(s.offline)
            val patient = s.patient!!
            assertEquals("Mother", patient.name)
            assertEquals(today + 14, patient.nextVisitEpochDay)
            assertEquals(1_800_000_000_000, patient.backupUpdatedAtMillis)
            assertNull(patient.fetchedAtMillis)
            assertEquals(listOf("mini_squat"), patient.planItems.map { it.exerciseId })
            assertEquals(listOf("Calcium"), patient.medicines.map { it.name })
            assertEquals(2, patient.summary?.exercisesTodayPlanned)
            assertEquals(1, patient.summary?.medicinesTodayPlanned)
            // The Progress charts travel with the patient: weekly bars over the
            // 90-day window, steps lined up with them, no measured angles yet.
            val trends = patient.trends!!
            assertTrue(trends.weeks.isNotEmpty())
            assertTrue(trends.weeks.last().planned > 0)
            assertEquals(trends.weeks.size, trends.stepWeeks.size)
            assertTrue(trends.rom.isEmpty())
        }

    @Test
    fun `offline with saved copies shows them, labelled as saved`() = runTest(main.dispatcher.scheduler) {
        signInSession()
        cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null)))
        cache.saveBackup("mother@example.com", snapshotJson().toString())
        server.patientsAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        val vm = viewModel()

        val s = vm.state.value
        assertTrue(s.offline)
        assertEquals("Mother", s.patient?.name)
        assertEquals(ScriptedCaregiverCache.FETCHED_AT, s.patient?.fetchedAtMillis)
        assertNull(s.error)
    }

    @Test
    fun `offline with nothing saved says so instead of showing an empty family`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            server.patientsAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
            val vm = viewModel()

            val s = vm.state.value
            assertEquals(SyncErrorKind.OFFLINE, s.error)
            assertTrue(s.patients.isEmpty())
            assertNull(s.patient)
            assertFalse(s.busy)
        }

    @Test
    fun `linked but never backed up is its own state, not an error`() = runTest(main.dispatcher.scheduler) {
        signInSession()
        server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null)))
        server.backupAnswers["mother@example.com"] = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
        val vm = viewModel()

        val s = vm.state.value
        assertTrue(s.patient!!.noBackupYet)
        assertNull(s.patient?.summary)
        assertNull(s.patient?.trends)
        assertNull(s.error)
    }

    @Test
    fun `a snapshot that cannot be fetched falls back to the saved copy, else the error`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null)))
            server.backupAnswers["mother@example.com"] = ApiResult.Failed(SyncErrorKind.SERVER_PROBLEM)
            cache.saveBackup("mother@example.com", snapshotJson().toString())
            val vm = viewModel()
            assertTrue(vm.state.value.offline)
            assertEquals("Mother", vm.state.value.patient?.name)

            // Same failure with nothing saved: the error is shown and no stale patient remains.
            val cache2 = ScriptedCaregiverCache()
            val repo2 = CaregiverRepository(settings, cache2, apiFactory = { server },
                encryptToken = { "enc:$it" }, decryptToken = { it.removePrefix("enc:") })
            val vm2 = CaregiverViewModel(repo2, FakeGoogleAccounts(context)).also { made += it }
            advanceUntilIdle()
            assertEquals(SyncErrorKind.SERVER_PROBLEM, vm2.state.value.error)
            assertNull(vm2.state.value.patient)
        }

    @Test
    fun `selecting another patient clears the draft written for the first`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            server.patientsAnswer = ApiResult.Ok(
                listOf(
                    LinkedPatient("mother@example.com", 1_000, null, LinkRole.DOCTOR),
                    LinkedPatient("father@example.com", 1_000, null, LinkRole.DOCTOR),
                ),
            )
            server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson("Mother"))
            server.backupAnswers["father@example.com"] = ApiResult.Ok(snapshotJson("Father"))
            server.sentAnswer = ApiResult.Ok(
                listOf(StoredProposal("p1", proposal = DoctorProposal(note = "keep going"))),
            )
            val vm = viewModel(role = LinkRole.DOCTOR)
            assertEquals("Mother", vm.state.value.patient?.name)
            assertEquals(1, vm.state.value.sentProposals.size)

            vm.setProposalNote("for mother only")
            vm.addDraftExercise("ankle_pump")
            assertEquals(1, vm.state.value.draftExercises.size)

            vm.selectPatient("father@example.com")
            advanceUntilIdle()
            val s = vm.state.value
            assertEquals("Father", s.patient?.name)
            assertEquals("", s.proposalNote)
            assertTrue(s.draftExercises.isEmpty())
            assertFalse(s.busy)
        }

    @Test
    fun `linking another patient from the dashboard, and a blank code does nothing`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            val vm = viewModel()
            vm.linkWithCode()
            advanceUntilIdle()
            assertTrue(server.calls.none { it.startsWith("redeem") })

            server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null)))
            server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
            vm.setLinkCode("k7qx-4m2p")
            vm.linkWithCode()
            advanceUntilIdle()
            val s = vm.state.value
            assertEquals("", s.linkCode)
            assertEquals("mother@example.com", s.selectedEmail)
            assertEquals(R.string.caregiver_linked_ok, s.notice)
        }

    @Test
    fun `a session the server no longer accepts returns to sign-in on refresh`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            server.patientsAnswer = ApiResult.Ok(emptyList())
            val vm = viewModel()
            assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)

            server.patientsAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
            server.refreshAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
            vm.refresh()
            advanceUntilIdle()
            assertEquals(CaregiverPhase.SIGN_IN, vm.state.value.phase)
            assertEquals("", vm.state.value.password)
            assertFalse(vm.state.value.busy)
        }

    @Test
    fun `signing out forgets the session and saved copies and revokes on the server`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null)))
            server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null)))
            server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
            val vm = viewModel()

            vm.signOut()
            advanceUntilIdle()
            val s = vm.state.value
            assertEquals(CaregiverPhase.SIGN_IN, s.phase)
            assertEquals("", s.email)
            assertTrue(s.patients.isEmpty())
            assertTrue(server.calls.contains("logout:server-token"))
            assertNull(settings.caregiverEmail())
            assertTrue(cache.patients().isEmpty())
        }

    // ----- Google ---------------------------------------------------------------------------

    @Test
    fun `closing the Google sheet is not an error, no account and failure are said plainly`() =
        runTest(main.dispatcher.scheduler) {
            val cancelled = viewModel(FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Cancelled)))
            cancelled.setAddress("https://backup.example.com")
            cancelled.signInWithGoogle(context)
            advanceUntilIdle()
            assertFalse(cancelled.state.value.busy)
            assertNull(cancelled.state.value.googleProblem)
            assertEquals(CaregiverPhase.SIGN_IN, cancelled.state.value.phase)

            val noAccount = viewModel(FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.NoAccountOnPhone)))
            noAccount.setAddress("https://backup.example.com")
            noAccount.signInWithGoogle(context)
            advanceUntilIdle()
            assertEquals(GoogleProblem.NO_ACCOUNT, noAccount.state.value.googleProblem)

            val failed = viewModel(
                FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Failed("boom"))),
            )
            failed.setAddress("https://backup.example.com")
            failed.signInWithGoogle(context)
            advanceUntilIdle()
            assertEquals(GoogleProblem.FAILED, failed.state.value.googleProblem)
            assertTrue(server.calls.none { it.startsWith("google") })
        }

    @Test
    fun `Google sign-in lands on the dashboard under the Google email`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(
            context,
            results = listOf(GoogleSignInResult.Ok(googleIdentity(email = "daughter@example.com"))),
        )
        val vm = viewModel(google)
        assertTrue(vm.googleOffered)
        vm.setAddress("https://backup.example.com")
        vm.signInWithGoogle(context)
        advanceUntilIdle()
        assertEquals(1, google.opened)
        assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
        assertEquals("daughter@example.com", vm.state.value.email)
        assertTrue(server.calls.contains("google"))
    }

    // ----- doctor proposals -------------------------------------------------------------------

    private suspend fun TestScope.doctorVm(): CaregiverViewModel {
        signInSession()
        server.patientsAnswer = ApiResult.Ok(
            listOf(LinkedPatient("mother@example.com", 1_000, null, LinkRole.DOCTOR)),
        )
        server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
        return viewModel(role = LinkRole.DOCTOR)
    }

    @Test
    fun `a draft exercise starts from the plan when present and from gentle defaults when new`() =
        runTest(main.dispatcher.scheduler) {
            val vm = doctorVm()
            vm.addDraftExercise("mini_squat")
            vm.addDraftExercise("ankle_pump")
            vm.addDraftExercise("mini_squat") // already drafted: not twice

            val draft = vm.state.value.draftExercises
            assertEquals(2, draft.size)
            val change = draft.first { it.exerciseId == "mini_squat" }
            assertEquals(ProposalAction.CHANGE, change.action)
            assertEquals(3, change.sets)
            assertEquals(12, change.reps)
            assertEquals(2, change.timesPerDay)
            assertEquals(Side.LEFT, change.side)
            val add = draft.first { it.exerciseId == "ankle_pump" }
            assertEquals(ProposalAction.ADD, add.action)

            vm.updateDraftExercise(1, add.copy(sets = 2, reps = 15))
            assertEquals(15, vm.state.value.draftExercises[1].reps)
            vm.removeDraftExercise(0)
            assertEquals(listOf("ankle_pump"), vm.state.value.draftExercises.map { it.exerciseId })
        }

    @Test
    fun `an empty proposal is refused on the phone with the reason`() = runTest(main.dispatcher.scheduler) {
        val vm = doctorVm()
        vm.sendProposal()
        advanceUntilIdle()
        assertEquals(ProposalProblem.EMPTY, vm.state.value.proposalProblem)
        assertTrue(server.calls.none { it.startsWith("sendProposal") })

        vm.setProposalNote("  ")
        vm.addDraftExercise("not_a_real_exercise")
        vm.sendProposal()
        advanceUntilIdle()
        assertEquals(ProposalProblem.UNKNOWN_EXERCISE, vm.state.value.proposalProblem)
        assertTrue(server.calls.none { it.startsWith("sendProposal") })
    }

    @Test
    fun `sending a proposal clears the draft and reloads what was sent`() = runTest(main.dispatcher.scheduler) {
        val vm = doctorVm()
        server.sentAnswer = ApiResult.Ok(
            listOf(StoredProposal("p9", proposal = DoctorProposal(note = "more reps"))),
        )
        vm.setProposalNote("  more reps  ")
        vm.addDraftExercise("mini_squat")
        vm.sendProposal()
        advanceUntilIdle()

        val s = vm.state.value
        assertTrue(server.calls.contains("sendProposal:mother@example.com:1"))
        assertEquals(R.string.doctor_proposal_sent, s.notice)
        assertEquals("", s.proposalNote)
        assertTrue(s.draftExercises.isEmpty())
        assertEquals(listOf("p9"), s.sentProposals.map { it.id })
        assertFalse(s.busy)
    }

    @Test
    fun `a proposal the server refuses keeps the draft for another try`() = runTest(main.dispatcher.scheduler) {
        val vm = doctorVm()
        server.proposalAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        vm.setProposalNote("more reps")
        vm.sendProposal()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(SyncErrorKind.OFFLINE, s.error)
        assertEquals("more reps", s.proposalNote)
        assertFalse(s.busy)
    }

    @Test
    fun `sign-in readiness needs address, email and password, and not to be busy`() {
        assertFalse(CaregiverUiState().signInReady)
        assertFalse(CaregiverUiState(address = "a", email = "e").signInReady)
        assertTrue(CaregiverUiState(address = "a", email = "e", password = "p").signInReady)
        assertFalse(CaregiverUiState(address = "a", email = "e", password = "p", busy = true).signInReady)
        assertTrue(CaregiverUiState(address = "a").googleReady)
        assertFalse(CaregiverUiState(address = "a", busy = true).googleReady)
    }
}

/** The backup server, answering from a script. Unscripted answers default to "it worked". */
class ScriptedCaregiverServer : CaregiverServer {
    val calls = mutableListOf<String>()
    var gate: CompletableDeferred<Unit>? = null
    var signInAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var registerAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var refreshAnswer: ApiResult<String> = ApiResult.Ok("refreshed-token")
    var patientsAnswer: ApiResult<List<LinkedPatient>> = ApiResult.Ok(emptyList())
    val backupAnswers = mutableMapOf<String, ApiResult<JSONObject>>()
    var redeemAnswer: ApiResult<RedeemResult> = ApiResult.Ok(RedeemResult("mother@example.com", 1_000))
    var linksAnswer: ApiResult<CaregiverLinks> = ApiResult.Ok(CaregiverLinks())
    var inviteAnswer: ApiResult<CaregiverInvite>? = null
    var cancelAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var revokeAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var proposalAnswer: ApiResult<String> = ApiResult.Ok("proposal-1")
    var sentAnswer: ApiResult<List<StoredProposal>> = ApiResult.Ok(emptyList())
    var pendingAnswer: ApiResult<List<StoredProposal>> = ApiResult.Ok(emptyList())
    var acceptAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var declineAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun register(email: String, password: String): ApiResult<String> {
        calls += "register:$email"; return registerAnswer
    }

    override suspend fun signIn(email: String, password: String): ApiResult<String> {
        calls += "signin:$email:$password"; gate?.await(); return signInAnswer
    }

    override suspend fun signInWithGoogle(
        idToken: String, accountPassword: String?, replaceExisting: Boolean,
    ): ApiResult<String> {
        calls += "google"; return ApiResult.Ok("server-token")
    }

    override suspend fun refreshToken(token: String): ApiResult<String> {
        calls += "refresh:$token"; return refreshAnswer
    }

    override suspend fun logout(token: String): ApiResult<Unit> {
        calls += "logout:$token"; return ApiResult.Ok(Unit)
    }

    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> = ApiResult.Ok(null)
    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> = ApiResult.Ok(0)
    override suspend fun download(token: String): ApiResult<JSONObject> =
        ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
    override suspend fun deleteBackup(token: String): ApiResult<Unit> = ApiResult.Ok(Unit)
    override suspend fun deleteAccount(token: String): ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite> {
        calls += "invite:$token:$role"
        return inviteAnswer ?: ApiResult.Ok(CaregiverInvite("K7QX-4M2P", 1_800_000_000_000, role))
    }

    override suspend fun cancelInvite(token: String, role: LinkRole): ApiResult<Unit> {
        calls += "cancelInvite:$role"; return cancelAnswer
    }

    override suspend fun redeemInvite(token: String, code: String): ApiResult<RedeemResult> {
        calls += "redeem:$code"; return redeemAnswer
    }

    override suspend fun linkedPatients(token: String): ApiResult<List<LinkedPatient>> {
        calls += "patients:$token"; return patientsAnswer
    }

    override suspend fun patientBackup(token: String, patientEmail: String): ApiResult<JSONObject> {
        calls += "patientBackup:$patientEmail"
        return backupAnswers[patientEmail] ?: ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
    }

    override suspend fun caregiverLinks(token: String): ApiResult<CaregiverLinks> {
        calls += "links:$token"; return linksAnswer
    }

    override suspend fun revokeCaregiver(token: String, email: String): ApiResult<Unit> {
        calls += "revoke:$email"; return revokeAnswer
    }

    override suspend fun sendProposal(
        token: String, patientEmail: String, proposal: DoctorProposal,
    ): ApiResult<String> {
        calls += "sendProposal:$patientEmail:${proposal.exercises.size}"; return proposalAnswer
    }

    override suspend fun sentProposals(token: String, patientEmail: String): ApiResult<List<StoredProposal>> {
        calls += "sentProposals:$patientEmail"; return sentAnswer
    }

    override suspend fun pendingProposals(token: String): ApiResult<List<StoredProposal>> {
        calls += "pendingProposals:$token"; return pendingAnswer
    }

    override suspend fun acceptProposal(token: String, proposalId: String): ApiResult<Unit> {
        calls += "accept:$proposalId"; return acceptAnswer
    }

    override suspend fun declineProposal(token: String, proposalId: String): ApiResult<Unit> {
        calls += "decline:$proposalId"; return declineAnswer
    }
}

class ScriptedCaregiverCache : CaregiverCache {
    private var patients: List<LinkedPatient> = emptyList()
    private val backups = mutableMapOf<String, CachedBackup>()

    override suspend fun savePatients(patients: List<LinkedPatient>) { this.patients = patients }
    override suspend fun patients(): List<LinkedPatient> = patients
    override suspend fun saveBackup(patientEmail: String, rawJson: String) {
        backups[patientEmail] = CachedBackup(rawJson, FETCHED_AT)
    }
    override suspend fun backup(patientEmail: String): CachedBackup? = backups[patientEmail]
    override suspend fun clear() { patients = emptyList(); backups.clear() }

    companion object { const val FETCHED_AT = 1_700_000_000_000L }
}
