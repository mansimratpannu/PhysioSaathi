@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRole
import com.physiosaathi.R
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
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
import com.physiosaathi.sync.FoundPatient
import com.physiosaathi.sync.LinkRequest
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.RedeemResult
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.ShareId
import com.physiosaathi.sync.PatientQuery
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
 * against a scripted cloud. Only the network and the Google sheet are faked.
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
    private var now = 1_000L

    @After
    fun tearDown() = made.forEach { it.viewModelScope.cancel() }

    private fun TestScope.viewModel(
        google: FakeGoogleAccounts = FakeGoogleAccounts(context),
        role: LinkRole = LinkRole.CAREGIVER,
    ): CaregiverViewModel = CaregiverViewModel(repo, google, role, clock = { now }).also {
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
        settings.setCaregiverSession("daughter@example.com", "enc:server-token")
    }

    private fun CaregiverViewModel.fillSignIn(code: String = "") {
        setEmail("daughter@example.com")
        setPassword("her-password")
        if (code.isNotEmpty()) setInviteCode(code)
    }

    // ----- arriving ---------------------------------------------------------------------

    @Test
    fun `no session means the sign-in form`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()

            val s = vm.state.value
            assertEquals(CaregiverPhase.SIGN_IN, s.phase)
            assertEquals("", s.email)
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
            vm.fillSignIn(code = "abcd-efgh-jklm-npqr-stuv-wxyz-23")
            vm.signInWithPassword()
            advanceUntilIdle()

            val s = vm.state.value
            assertTrue(server.calls.contains("redeem:ABCDEFGHJKLMNPQRSTUVWXYZ23"))
            assertEquals("mother@example.com", s.selectedEmail)
            assertEquals(R.string.caregiver_linked_ok, s.notice)
            assertEquals("mother@example.com", s.noticeEmail)
            assertEquals("Mother", s.patient?.name)
        }

    @Test
    fun `a malformed invite code is said before the account is made, and stays to be put right`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            vm.fillSignIn(code = "not a code!!")
            vm.setCreateAccount(true)
            vm.setPassword("a-long-enough-password")
            vm.signInWithPassword()
            advanceUntilIdle()

            val s = vm.state.value
            assertEquals(CaregiverPhase.SIGN_IN, s.phase)
            assertTrue(s.codeFormatError)
            assertEquals("not a code!!", s.inviteCode)
            assertFalse(s.busy)
            assertTrue(server.calls.isEmpty())

            vm.setInviteCode("Type this invite code: ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23\nThe code expires soon.")
            vm.signInWithPassword()
            advanceUntilIdle()
            assertTrue(server.calls.contains("redeem:ABCDEFGHJKLMNPQRSTUVWXYZ23"))
            assertEquals("", vm.state.value.linkCode)
        }

    @Test
    fun `a code that could not be used yet is still there on the next page`() =
        runTest(main.dispatcher.scheduler) {
            server.redeemAnswer = ApiResult.Failed(SyncErrorKind.EMAIL_NOT_VERIFIED)
            val vm = viewModel()
            vm.fillSignIn(code = "ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23")
            vm.signInWithPassword()
            advanceUntilIdle()

            assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
            assertEquals(SyncErrorKind.EMAIL_NOT_VERIFIED, vm.state.value.error)
            assertEquals("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23", vm.state.value.linkCode)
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
    fun `coming back to the page tries the cloud again after a load that failed`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null)))
            cache.saveBackup("mother@example.com", snapshotJson().toString())
            // Opened while the phone was locked, with no connection.
            server.patientsAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
            val vm = viewModel()
            assertTrue(vm.state.value.offline)

            server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null)))
            server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
            vm.backOnScreen()
            advanceUntilIdle()
            assertFalse(vm.state.value.offline)
            assertNull("no longer labelled as a saved copy", vm.state.value.patient?.fetchedAtMillis)
        }

    @Test
    fun `coming back clears the failed load's own error and nobody else's`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            server.patientsAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
            val vm = viewModel()
            assertEquals(SyncErrorKind.OFFLINE, vm.state.value.error)
            server.patientsAnswer = ApiResult.Ok(emptyList())
            vm.backOnScreen()
            advanceUntilIdle()
            assertNull(vm.state.value.error)

            vm.setLinkCode("nonsense")
            vm.linkWithCode()
            advanceUntilIdle()
            assertEquals(SyncErrorKind.INVITE_INVALID, vm.state.value.error)
            now += CaregiverViewModel.FRESH_MILLIS
            vm.backOnScreen()
            advanceUntilIdle()
            assertEquals(SyncErrorKind.INVITE_INVALID, vm.state.value.error)
        }

    @Test
    fun `coming back soon after a good load does not ask the cloud again`() = runTest(main.dispatcher.scheduler) {
        signInSession()
        val vm = viewModel()
        fun asked() = server.calls.count { it.startsWith("patients:") }
        assertEquals(1, asked())
        now += CaregiverViewModel.FRESH_MILLIS - 1
        vm.backOnScreen()
        advanceUntilIdle()
        assertEquals(1, asked())
        now += 1
        vm.backOnScreen()
        advanceUntilIdle()
        assertEquals("the patient's phone may have sent something since", 2, asked())
    }

    @Test
    fun `an empty list is not believed until the cloud has been asked`() = runTest(main.dispatcher.scheduler) {
        signInSession()
        val vm = CaregiverViewModel(repo, FakeGoogleAccounts(context), LinkRole.DOCTOR, clock = { now }).also { made += it }
        assertFalse("nothing has been asked yet", vm.state.value.checked)

        advanceUntilIdle()

        assertTrue(vm.state.value.checked)
        assertTrue(vm.state.value.patients.isEmpty())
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
    fun `selecting another patient shows their plan, not the first one's`() =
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
            server.plans["mother@example.com"] = StoredPlan(4, DoctorPlan(note = "keep going"))
            val vm = viewModel(role = LinkRole.DOCTOR)
            assertNull("nobody is picked for the doctor", vm.state.value.selectedEmail)
            assertTrue(server.calls.none { it.startsWith("patientBackup") })

            vm.selectPatient("mother@example.com")
            advanceUntilIdle()
            assertEquals("Mother", vm.state.value.patient?.name)
            assertEquals(4, vm.state.value.plan?.rev)

            vm.selectPatient("father@example.com")
            assertNull("her figures must not stand under his name", vm.state.value.patient)
            advanceUntilIdle()
            val s = vm.state.value
            assertEquals("Father", s.patient?.name)
            assertNull(s.plan)
            assertTrue("known to have none, which is not the same as not known", s.planLoaded)
            assertFalse(s.busy)
        }

    @Test
    fun `going back to the list drops what was still on its way`() = runTest(main.dispatcher.scheduler) {
        signInSession()
        server.patientsAnswer =
            ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null, LinkRole.DOCTOR)))
        server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson("Mother"))
        val vm = viewModel(role = LinkRole.DOCTOR)
        vm.selectPatient("mother@example.com")
        vm.closePatient()
        advanceUntilIdle()
        val s = vm.state.value
        assertNull(s.patient)
        assertNull(s.selectedEmail)
        assertFalse(s.busy)
    }

    @Test
    fun `a doctor without a connection is told so, above the patients saved on the phone`() =
        runTest(main.dispatcher.scheduler) {
            signInSession()
            cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null, LinkRole.DOCTOR)))
            server.patientsAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
            val vm = viewModel(role = LinkRole.DOCTOR)
            assertEquals(1, vm.state.value.patients.size)
            assertEquals(SyncErrorKind.OFFLINE, vm.state.value.error)

            server.patientsAnswer =
                ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000, null, LinkRole.DOCTOR)))
            vm.backOnScreen()
            advanceUntilIdle()
            assertNull(vm.state.value.error)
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
            vm.setLinkCode("abcd-efgh-jklm-npqr-stuv-wxyz-23")
            vm.linkWithCode()
            advanceUntilIdle()
            val s = vm.state.value
            assertEquals("", s.linkCode)
            assertEquals("mother@example.com", s.selectedEmail)
            assertEquals(R.string.caregiver_linked_ok, s.notice)
        }

    @Test
    fun `a session the cloud no longer accepts returns to sign-in on refresh`() =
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
    fun `signing out forgets the session and saved copies and revokes in the cloud`() =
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
            cancelled.signInWithGoogle(context)
            advanceUntilIdle()
            assertFalse(cancelled.state.value.busy)
            assertNull(cancelled.state.value.googleProblem)
            assertEquals(CaregiverPhase.SIGN_IN, cancelled.state.value.phase)

            val noAccount = viewModel(FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.NoAccountOnPhone)))
            noAccount.signInWithGoogle(context)
            advanceUntilIdle()
            assertEquals(GoogleProblem.NO_ACCOUNT, noAccount.state.value.googleProblem)

            val failed = viewModel(
                FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Failed("boom"))),
            )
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
        vm.signInWithGoogle(context)
        advanceUntilIdle()
        assertEquals(1, google.opened)
        assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
        assertEquals("daughter@example.com", vm.state.value.email)
        assertTrue(server.calls.contains("google"))
    }

    // ----- the doctor's plan ------------------------------------------------------------------

    private suspend fun TestScope.doctorVm(): CaregiverViewModel {
        signInSession()
        server.patientsAnswer = ApiResult.Ok(
            listOf(LinkedPatient("mother@example.com", 1_000, null, LinkRole.DOCTOR, "Mother")),
        )
        server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
        return viewModel(role = LinkRole.DOCTOR).also {
            it.selectPatient("mother@example.com")
            advanceUntilIdle()
        }
    }

    @Test
    fun `a sent plan is on the patient's card at once, and said by name`() = runTest(main.dispatcher.scheduler) {
        val vm = doctorVm()
        assertTrue(vm.state.value.planLoaded)
        assertNull(vm.state.value.plan)

        val sent = StoredPlan(1, DoctorPlan(note = "Slowly"))
        vm.planSent(sent, vm.state.value.patients.single())

        assertEquals(sent, vm.state.value.plan)
        assertEquals(R.string.doctor_plan_sent, vm.state.value.notice)
        assertEquals("Mother", vm.state.value.noticeEmail)
    }

    @Test
    fun `a plan sent to somebody else does not land on the card being shown`() = runTest(main.dispatcher.scheduler) {
        val vm = doctorVm()
        vm.planSent(StoredPlan(1, DoctorPlan(note = "x")), LinkedPatient("father@example.com", 1))
        assertNull(vm.state.value.plan)
        assertEquals("father@example.com", vm.state.value.noticeEmail)
    }

    @Test
    fun `a plan that could not be looked up is not shown as no plan`() = runTest(main.dispatcher.scheduler) {
        server.planError = SyncErrorKind.OFFLINE
        assertFalse(doctorVm().state.value.planLoaded)
    }

    @Test
    fun `a family member is never asked about plans`() = runTest(main.dispatcher.scheduler) {
        signInSession()
        server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000)))
        server.backupAnswers["mother@example.com"] = ApiResult.Ok(snapshotJson())
        viewModel()
        assertTrue(server.calls.none { it.startsWith("patientPlan") })
    }

    // ----- deleting the account -------------------------------------------------------------

    private suspend fun TestScope.askedToDelete(
        role: AccountRole = AccountRole.FAMILY,
        google: FakeGoogleAccounts = FakeGoogleAccounts(context),
    ): CaregiverViewModel {
        signInSession()
        server.session = "server-token"
        server.entry = AccountEntry(role, "Somebody")
        val vm = viewModel(google, if (role == AccountRole.DOCTOR) LinkRole.DOCTOR else LinkRole.CAREGIVER)
        vm.askToDeleteAccount()
        advanceUntilIdle()
        return vm
    }

    private fun deletions() = server.calls.count { it.startsWith("deleteAccount") }

    @Test
    fun `the question knows whose account it is, and asking deletes nothing`() = runTest(main.dispatcher.scheduler) {
        val vm = askedToDelete(AccountRole.DOCTOR)
        assertEquals(AccountDeletion(AccountRole.DOCTOR, hasPassword = true), vm.state.value.deletion)
        assertFalse(vm.state.value.busy)

        vm.keepAccount()
        advanceUntilIdle()
        assertNull(vm.state.value.deletion)
        assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
        assertEquals(0, deletions())
    }

    @Test
    fun `an account that is also a patient's cannot be deleted from here`() = runTest(main.dispatcher.scheduler) {
        val vm = askedToDelete(AccountRole.PATIENT)
        assertEquals(AccountDeletion(problem = SyncErrorKind.ACCOUNT_IS_A_PATIENTS), vm.state.value.deletion)

        vm.deleteAccount("her-password")
        advanceUntilIdle()
        assertEquals(0, deletions())
        assertTrue(server.calls.none { it.startsWith("confirm") })
    }

    @Test
    fun `with the password the account goes, and the phone forgets it`() = runTest(main.dispatcher.scheduler) {
        cache.savePatients(listOf(LinkedPatient("mother@example.com", 1)))
        val gate = CompletableDeferred<Unit>()
        val vm = askedToDelete()
        server.gate = gate
        vm.deleteAccount("her-password")
        runCurrent()
        assertTrue("said while it happens", vm.state.value.deletion!!.running)
        assertTrue(vm.state.value.busy)
        vm.deleteAccount("her-password")
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(server.calls.contains("confirm:daughter@example.com:her-password"))
        assertEquals("once, however often it is pressed", 1, deletions())
        assertEquals(CaregiverPhase.SIGN_IN, vm.state.value.phase)
        assertEquals(R.string.caregiver_account_deleted, vm.state.value.notice)
        assertNull(vm.state.value.deletion)
        assertEquals("nothing left to sign in with", "", vm.state.value.email)
        assertNull(settings.caregiverEmail())
        assertTrue(cache.patients().isEmpty())
    }

    @Test
    fun `a wrong password deletes nothing and is said in the question`() = runTest(main.dispatcher.scheduler) {
        server.identityAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val vm = askedToDelete()
        vm.deleteAccount("wrong")
        advanceUntilIdle()

        assertEquals(
            AccountDeletion(AccountRole.FAMILY, hasPassword = true, problem = SyncErrorKind.SIGN_IN_REFUSED),
            vm.state.value.deletion,
        )
        assertFalse(vm.state.value.busy)
        assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
        assertEquals(0, deletions())
        assertEquals("daughter@example.com", settings.caregiverEmail())
    }

    @Test
    fun `one that stops half way shows what is left, and can be asked for again`() = runTest(main.dispatcher.scheduler) {
        server.patientsAnswer = ApiResult.Ok(listOf(LinkedPatient("mother@example.com", 1_000)))
        server.deleteAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        val vm = askedToDelete()
        assertEquals(1, vm.state.value.patients.size)
        // The links went before the connection did.
        server.patientsAnswer = ApiResult.Ok(emptyList())
        vm.deleteAccount("her-password")
        advanceUntilIdle()

        assertEquals(SyncErrorKind.DELETE_UNFINISHED, vm.state.value.deletion?.problem)
        assertFalse(vm.state.value.deletion!!.running)
        assertTrue(vm.state.value.patients.isEmpty())
        assertFalse(vm.state.value.busy)

        server.deleteAnswer = ApiResult.Ok(Unit)
        vm.deleteAccount("her-password")
        advanceUntilIdle()
        assertEquals(CaregiverPhase.SIGN_IN, vm.state.value.phase)
        assertEquals(R.string.caregiver_account_deleted, vm.state.value.notice)
    }

    @Test
    fun `a Google account is deleted by choosing it again, and closing the sheet calls it off`() =
        runTest(main.dispatcher.scheduler) {
            server.passwordAccount = false
            val google = FakeGoogleAccounts(
                context,
                results = listOf(
                    GoogleSignInResult.Cancelled,
                    GoogleSignInResult.Failed("no network"),
                    GoogleSignInResult.Ok(googleIdentity("g-daughter", "daughter@example.com")),
                ),
            )
            val vm = askedToDelete(google = google)
            assertFalse(vm.state.value.deletion!!.hasPassword)

            vm.deleteGoogleAccount(context)
            advanceUntilIdle()
            assertNull("no is no", vm.state.value.deletion)
            assertNull(vm.state.value.error)
            assertFalse(vm.state.value.busy)

            vm.askToDeleteAccount()
            advanceUntilIdle()
            vm.deleteGoogleAccount(context)
            advanceUntilIdle()
            assertEquals(SyncErrorKind.GOOGLE_REFUSED, vm.state.value.deletion?.problem)
            assertFalse(vm.state.value.busy)
            assertEquals(0, deletions())

            vm.deleteGoogleAccount(context)
            advanceUntilIdle()
            assertTrue(server.calls.contains("confirm:id-token-g-daughter"))
            assertEquals(1, deletions())
            assertEquals(CaregiverPhase.SIGN_IN, vm.state.value.phase)
        }

    @Test
    fun `sign-in readiness needs email and password, and not to be busy`() {
        assertFalse(CaregiverUiState().signInReady)
        assertFalse(CaregiverUiState(email = "e").signInReady)
        assertTrue(CaregiverUiState(email = "e", password = "p").signInReady)
        assertFalse(CaregiverUiState(email = "e", password = "p", busy = true).signInReady)
        assertTrue(CaregiverUiState().googleReady)
        assertFalse(CaregiverUiState(busy = true).googleReady)
    }
}

/** The cloud, answering from a script. Unscripted answers default to "it worked". */
class ScriptedCaregiverServer : CaregiverServer {
    val calls = mutableListOf<String>()

    /** The Firebase sign-in being held, which is what the patient side goes by. */
    var session: String? = null
    override fun liveSession(): String? = session

    var entry: AccountEntry? = null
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

    /** Each patient's plan, by email; the patient's own phone reads [ownPlanAnswer]. */
    val plans = mutableMapOf<String, StoredPlan>()
    var planError: SyncErrorKind? = null
    var sendPlanError: SyncErrorKind? = null
    var ownPlanAnswer: ApiResult<StoredPlan?> = ApiResult.Ok(null)
    var confirmAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun register(email: String, password: String): ApiResult<String> {
        calls += "register:$email"; return registerAnswer
    }

    override suspend fun signIn(email: String, password: String): ApiResult<String> {
        calls += "signin:$email:$password"; gate?.await(); return signInAnswer.also { if (it is ApiResult.Ok) session = it.value }
    }

    override suspend fun accountEntry(token: String): ApiResult<AccountEntry?> = ApiResult.Ok(entry)
    override suspend fun saveAccountEntry(token: String, role: AccountRole, name: String): ApiResult<Unit> {
        entry = AccountEntry(role, name)
        return ApiResult.Ok(Unit)
    }
    override suspend fun sendPasswordReset(email: String): ApiResult<Unit> = ApiResult.Ok(Unit)
    override suspend fun changePassword(token: String, current: String, new: String): ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun signInWithGoogle(idToken: String): ApiResult<String> {
        calls += "google"; session = "server-token"; return ApiResult.Ok("server-token")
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

    var passwordAccount = true
    var identityAnswer: ApiResult<Boolean> = ApiResult.Ok(true)
    var deleteAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    override fun hasPassword(token: String): Boolean = passwordAccount
    override suspend fun confirmIdentity(token: String, credential: ServerCredential): ApiResult<Boolean> {
        calls += "confirm:" + when (credential) {
            is ServerCredential.Password -> "${credential.email}:${credential.password}"
            is ServerCredential.Google -> credential.idToken
        }
        return identityAnswer
    }
    override suspend fun deleteAccount(token: String): ApiResult<Unit> {
        calls += "deleteAccount:$token"; gate?.await()
        return deleteAnswer.also { if (it is ApiResult.Ok) session = null }
    }

    override suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite> {
        calls += "invite:$token:$role"
        return inviteAnswer ?: ApiResult.Ok(CaregiverInvite("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23", 1_800_000_000_000, role))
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

    override suspend fun patientPlan(token: String, patientEmail: String): ApiResult<StoredPlan?> {
        calls += "patientPlan:$patientEmail"
        return planError?.let { ApiResult.Failed(it) } ?: ApiResult.Ok(plans[patientEmail])
    }

    override suspend fun sendPlan(
        token: String, patientEmail: String, plan: DoctorPlan, afterRev: Int,
    ): ApiResult<StoredPlan> {
        calls += "sendPlan:$patientEmail:$afterRev"
        sendPlanError?.let { return ApiResult.Failed(it) }
        return ApiResult.Ok(StoredPlan(afterRev + 1, plan).also { plans[patientEmail] = it })
    }

    override suspend fun ownPlan(token: String): ApiResult<StoredPlan?> {
        calls += "ownPlan"; return ownPlanAnswer
    }

    override suspend fun confirmPlan(token: String, rev: Int): ApiResult<Unit> {
        calls += "confirmPlan:$rev"; return confirmAnswer
    }

    var shareIdAnswer: ApiResult<String?> = ApiResult.Ok(null)
    var sendAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var sentRequestsAnswer: ApiResult<List<LinkRequest>> = ApiResult.Ok(emptyList())
    var withdrawAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var waitingAnswer: ApiResult<List<LinkRequest>> = ApiResult.Ok(emptyList())
    var acceptRequestAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var declineRequestAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun shareId(token: String): ApiResult<String?> {
        calls += "shareId:$token"; return shareIdAnswer
    }

    var listEmailAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    /** What a search finds, or null for the one patient there is, found by whatever was typed. */
    var findAnswer: ApiResult<FoundPatient>? = null

    override suspend fun listEmail(token: String): ApiResult<Unit> {
        calls += "listEmail:$token"; return listEmailAnswer
    }

    override suspend fun findPatient(token: String, query: PatientQuery): ApiResult<FoundPatient> {
        calls += "findPatient:$query"
        return findAnswer
            ?: ApiResult.Ok(FoundPatient(ShareId.EXAMPLE, (query as? PatientQuery.ByEmail)?.email))
    }

    override suspend fun sendRequest(token: String, patient: FoundPatient): ApiResult<Unit> {
        calls += "sendRequest:${patient.shareId}:${patient.email}"; return sendAnswer
    }

    override suspend fun sentRequests(token: String): ApiResult<List<LinkRequest>> {
        calls += "sentRequests:$token"; return sentRequestsAnswer
    }

    override suspend fun withdrawRequest(token: String, patientUid: String): ApiResult<Unit> {
        calls += "withdraw:$patientUid"; return withdrawAnswer
    }

    override suspend fun waitingRequests(token: String): ApiResult<List<LinkRequest>> {
        calls += "waitingRequests:$token"; return waitingAnswer
    }

    override suspend fun acceptRequest(token: String, doctorUid: String): ApiResult<Unit> {
        calls += "acceptRequest:$doctorUid"; return acceptRequestAnswer
    }

    override suspend fun declineRequest(token: String, doctorUid: String): ApiResult<Unit> {
        calls += "declineRequest:$doctorUid"; return declineRequestAnswer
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
