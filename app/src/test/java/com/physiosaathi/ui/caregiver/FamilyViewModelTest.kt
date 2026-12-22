@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.ProposalExercise
import com.physiosaathi.domain.StoredProposal
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.CaregiverInvite
import com.physiosaathi.sync.CaregiverLinks
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedViewer
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.googleIdentity
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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
 * The patient's Family screen: proving who they are, inviting, removing, and deciding
 * on a doctor's proposal. Real database, real plan repository, scripted cloud.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class FamilyViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private val accounts = AccountRepository(dao, settings)
    private val server = ScriptedCaregiverServer()
    private val caregiver = CaregiverRepository(
        settings = settings,
        cache = ScriptedCaregiverCache(),
        apiFactory = { server },
        encryptToken = { "enc:$it" },
        decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
    )
    private val plan = PlanRepository(database)
    private val made = mutableListOf<FamilyViewModel>()
    private val today = todayEpochDay()

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private fun TestScope.viewModel(
        google: FakeGoogleAccounts = FakeGoogleAccounts(context),
    ): FamilyViewModel = FamilyViewModel(caregiver, accounts, google, plan).also {
        made += it
        advanceUntilIdle()
    }

    /** A patient with a password account, backup connected, and a token already held. */
    private suspend fun connectedPatient(googleSubject: String? = null, withToken: Boolean = true) {
        dao.put(accountRow(googleSubject = googleSubject))
        settings.setCloudConnected(true)
        if (withToken) settings.setStoredBackupToken("enc:stored-token")
    }

    private fun proposal(id: String = "p1", vararg exercises: ProposalExercise) = StoredProposal(
        id = id,
        doctorEmail = "doctor@example.com",
        proposal = DoctorProposal(note = "from your doctor", exercises = exercises.toList()),
    )

    // ----- arriving ---------------------------------------------------------------------

    @Test
    fun `no account on this phone means nothing to offer and nothing sent`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            val s = vm.state.value
            assertFalse(s.loading)
            assertFalse(s.hasAccount)
            assertFalse(s.ready)
            assertNull(s.links)
            assertTrue(server.calls.isEmpty())
        }

    @Test
    fun `an account without a cloud connection cannot invite yet`() = runTest(main.dispatcher.scheduler) {
        dao.put(accountRow())
        val vm = viewModel()
        val s = vm.state.value
        assertTrue(s.hasAccount)
        assertFalse(s.googleAccount)
        assertTrue(s.needsSignIn)
        assertFalse("not connected, so not ready even with a password", s.ready)
        vm.setPassword("her-password")
        assertFalse(vm.state.value.ready)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a held token shows links and pending proposals straight away, no password asked`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            server.linksAnswer = ApiResult.Ok(
                CaregiverLinks(links = listOf(LinkedViewer("daughter@example.com", 1_000))),
            )
            server.pendingAnswer = ApiResult.Ok(
                listOf(
                    proposal("pending"),
                    proposal("done").copy(status = StoredProposal.STATUS_ACCEPTED),
                ),
            )
            val vm = viewModel()
            val s = vm.state.value
            assertFalse(s.needsSignIn)
            assertTrue(s.ready)
            assertEquals(listOf("daughter@example.com"), s.links?.links?.map { it.email })
            assertEquals(listOf("pending"), s.proposals.map { it.id })
            assertTrue(server.calls.none { it.startsWith("signin") })
        }

    @Test
    fun `without a token the password proves who the patient is, then is forgotten`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient(withToken = false)
            val vm = viewModel()
            assertTrue(vm.state.value.needsSignIn)
            assertFalse(vm.state.value.ready)

            vm.setPassword("her-password")
            assertTrue(vm.state.value.ready)
            vm.showLinks(context)
            advanceUntilIdle()

            assertTrue(server.calls.contains("signin:mansi@example.com:her-password"))
            val s = vm.state.value
            assertFalse(s.needsSignIn)
            assertEquals("", s.password)
            assertTrue(s.links != null)
            assertFalse(s.busy)
        }

    @Test
    fun `a refused password keeps the sign-in prompt and says why`() = runTest(main.dispatcher.scheduler) {
        connectedPatient(withToken = false)
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        // Registering (the patient-side fallback) is refused too: the email is taken.
        server.registerAnswer = ApiResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER)
        val vm = viewModel()
        vm.setPassword("wrong-password")
        vm.showLinks(context)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER, s.error)
        assertTrue(s.needsSignIn)
        assertNull(s.links)
        assertFalse(s.busy)
    }

    @Test
    fun `an offline failure does not demand the password again`() = runTest(main.dispatcher.scheduler) {
        connectedPatient()
        val vm = viewModel()
        assertFalse(vm.state.value.needsSignIn)

        server.linksAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        vm.showLinks(context)
        advanceUntilIdle()
        assertEquals(SyncErrorKind.OFFLINE, vm.state.value.error)
        assertFalse(vm.state.value.needsSignIn)
    }

    // ----- Google proof -------------------------------------------------------------------

    @Test
    fun `a different Google account from the patient's sends nothing`() = runTest(main.dispatcher.scheduler) {
        connectedPatient(googleSubject = "g-mansi", withToken = false)
        val google = FakeGoogleAccounts(
            context,
            results = listOf(GoogleSignInResult.Ok(googleIdentity(subject = "g-someone-else"))),
        )
        val vm = viewModel(google)
        assertTrue(vm.state.value.googleAccount)
        assertTrue("Google accounts need no password box", vm.state.value.ready)

        vm.createInvite(context)
        advanceUntilIdle()
        assertEquals(1, google.opened)
        assertEquals(SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT, vm.state.value.error)
        assertNull(vm.state.value.invite)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `the patient's own Google account proves them without a password`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient(googleSubject = "g-mansi", withToken = false)
            val google = FakeGoogleAccounts(
                context,
                results = listOf(GoogleSignInResult.Ok(googleIdentity(subject = "g-mansi"))),
            )
            val vm = viewModel(google)
            vm.createInvite(context)
            vm.state.first { it.invite != null }
            assertTrue("calls=" + server.calls + " state=" + vm.state.value, server.calls.contains("google"))
            assertEquals("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23", vm.state.value.invite?.code)
        }

    @Test
    fun `closing the Google sheet is silent, having no account is said`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient(googleSubject = "g-mansi", withToken = false)
            val cancelled = viewModel(
                FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Cancelled)),
            )
            cancelled.showLinks(context)
            advanceUntilIdle()
            assertNull(cancelled.state.value.error)
            assertNull(cancelled.state.value.googleProblem)
            assertFalse(cancelled.state.value.busy)

            val noAccount = viewModel(
                FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.NoAccountOnPhone)),
            )
            noAccount.showLinks(context)
            advanceUntilIdle()
            assertEquals(GoogleProblem.NO_ACCOUNT, noAccount.state.value.googleProblem)
            assertTrue(server.calls.isEmpty())
        }

    // ----- inviting and removing -------------------------------------------------------------

    @Test
    fun `inviting shows the code once and reloads who is linked`() = runTest(main.dispatcher.scheduler) {
        connectedPatient()
        val vm = viewModel()
        server.linksAnswer = ApiResult.Ok(
            CaregiverLinks(pendingInvites = listOf(com.physiosaathi.sync.PendingInvite(LinkRole.DOCTOR, 9_999))),
        )
        vm.createInvite(context, LinkRole.DOCTOR)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23", s.invite?.code)
        assertEquals(LinkRole.DOCTOR, s.invite?.role)
        assertEquals(LinkRole.DOCTOR, s.links?.pendingInvites?.single()?.role)
        assertTrue(server.calls.contains("invite:stored-token:DOCTOR"))
    }

    @Test
    fun `with backup turned off no invite is created and nothing is sent`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            settings.setBackupAllowed(false)
            val vm = viewModel()
            vm.createInvite(context)
            advanceUntilIdle()
            assertNull(vm.state.value.invite)
            assertTrue(server.calls.none { it.startsWith("invite") })
        }

    @Test
    fun `cancelling an invite and removing a viewer both say so and reload`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            val vm = viewModel()
            vm.createInvite(context)
            advanceUntilIdle()
            assertTrue(vm.state.value.invite != null)

            vm.cancelInvite(context)
            advanceUntilIdle()
            assertNull(vm.state.value.invite)
            assertEquals(R.string.family_invite_cancelled, vm.state.value.notice)

            vm.revoke(context, "daughter@example.com")
            advanceUntilIdle()
            assertEquals(R.string.family_revoked, vm.state.value.notice)
            assertTrue(server.calls.contains("revoke:daughter@example.com"))
        }

    @Test
    fun `a refused invite is an error, not a code`() = runTest(main.dispatcher.scheduler) {
        connectedPatient()
        server.inviteAnswer = ApiResult.Failed(SyncErrorKind.SERVER_PROBLEM)
        val vm = viewModel()
        vm.createInvite(context)
        advanceUntilIdle()
        assertNull(vm.state.value.invite)
        assertEquals(SyncErrorKind.SERVER_PROBLEM, vm.state.value.error)
        assertFalse(vm.state.value.busy)
    }

    // ----- doctor proposals ---------------------------------------------------------------------

    private suspend fun seedPlan() {
        database.planDao().insertExercise(
            PlanExerciseEntity(exerciseId = "mini_squat", side = Side.EITHER, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = today - 10),
        )
        database.planDao().insertExercise(
            PlanExerciseEntity(exerciseId = "ankle_pump", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 10),
        )
    }

    @Test
    fun `accepting a proposal asks the server first, then changes the plan keeping history`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            seedPlan()
            val stored = proposal(
                exercises = arrayOf(
                    ProposalExercise("mini_squat", ProposalAction.CHANGE, sets = 3, reps = 15, timesPerDay = 2),
                    ProposalExercise("ankle_pump", ProposalAction.REMOVE),
                    ProposalExercise("heel_slide", ProposalAction.ADD, sets = 2, reps = 8, timesPerDay = 1),
                ),
            )
            server.pendingAnswer = ApiResult.Ok(listOf(stored))
            val vm = viewModel()
            assertEquals(1, vm.state.value.proposals.size)

            vm.acceptProposal(context, stored)
            vm.state.first { !it.busy && it.notice != null }
            assertTrue("calls=" + server.calls, server.calls.contains("accept:p1"))
            val s = vm.state.value
            assertTrue(s.proposals.isEmpty())
            assertEquals(R.string.proposal_applied, s.notice)
            assertEquals(0, s.noticeCount)

            val current = plan.exercises.first().filter { it.activeOn(today) }
            assertEquals(setOf("mini_squat", "heel_slide"), current.map { it.exerciseId }.toSet())
            val squat = current.first { it.exerciseId == "mini_squat" }
            assertEquals(3, squat.sets)
            assertEquals(15, squat.repsPerSet)
            // The old versions are kept as history, ended yesterday.
            val all = database.planDao().getExercises()
            assertTrue(all.any { it.exerciseId == "mini_squat" && it.endDay == today - 1 && it.repsPerSet == 10 })
            assertTrue(all.any { it.exerciseId == "ankle_pump" && it.endDay == today - 1 })
        }

    @Test
    fun `a proposal the server says is gone is taken off the screen and never applied`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            seedPlan()
            val stored = proposal(
                exercises = arrayOf(ProposalExercise("heel_slide", ProposalAction.ADD)),
            )
            server.pendingAnswer = ApiResult.Ok(listOf(stored))
            server.acceptAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
            val vm = viewModel()

            vm.acceptProposal(context, stored)
            advanceUntilIdle()
            val s = vm.state.value
            assertTrue(s.proposals.isEmpty())
            assertEquals(R.string.proposal_no_longer_available, s.notice)
            assertNull(s.error)
            assertTrue(plan.exercises.first().none { it.exerciseId == "heel_slide" })
        }

    @Test
    fun `a proposal that fails for another reason is taken off the screen with the error`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            val stored = proposal(exercises = arrayOf(ProposalExercise("heel_slide", ProposalAction.ADD)))
            server.pendingAnswer = ApiResult.Ok(listOf(stored))
            server.acceptAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
            val vm = viewModel()

            vm.acceptProposal(context, stored)
            vm.state.first { !it.busy && it.error != null }
            assertTrue(vm.state.value.proposals.isEmpty())
            assertEquals(SyncErrorKind.OFFLINE, vm.state.value.error)
            assertTrue(plan.exercises.first().isEmpty())
        }

    @Test
    fun `changes that cannot be applied are counted and the rest still happen`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            seedPlan()
            val stored = proposal(
                exercises = arrayOf(
                    ProposalExercise("heel_slide", ProposalAction.ADD, sets = 2, reps = 8, timesPerDay = 1),
                    ProposalExercise("not_a_real_exercise", ProposalAction.ADD),
                ),
            )
            server.pendingAnswer = ApiResult.Ok(listOf(stored))
            val vm = viewModel()

            vm.acceptProposal(context, stored)
            vm.state.first { !it.busy && it.notice != null }
            val s = vm.state.value
            assertEquals(R.string.proposal_applied_some_skipped, s.notice)
            assertEquals(1, s.noticeCount)
            assertTrue(plan.exercises.first().any { it.exerciseId == "heel_slide" && it.activeOn(today) })
        }

    @Test
    fun `declining removes the proposal and changes nothing on this phone`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            seedPlan()
            val stored = proposal(exercises = arrayOf(ProposalExercise("heel_slide", ProposalAction.ADD)))
            server.pendingAnswer = ApiResult.Ok(listOf(stored))
            val vm = viewModel()

            vm.declineProposal(context, stored)
            advanceUntilIdle()
            assertTrue(server.calls.contains("decline:p1"))
            assertTrue(vm.state.value.proposals.isEmpty())
            assertEquals(R.string.proposal_declined, vm.state.value.notice)
            assertEquals(2, plan.exercises.first().count { it.activeOn(today) })
        }

    @Test
    fun `declining a proposal that is already gone says so without an error`() =
        runTest(main.dispatcher.scheduler) {
            connectedPatient()
            val stored = proposal()
            server.pendingAnswer = ApiResult.Ok(listOf(stored))
            server.declineAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
            val vm = viewModel()

            vm.declineProposal(context, stored)
            advanceUntilIdle()
            assertTrue(vm.state.value.proposals.isEmpty())
            assertEquals(R.string.proposal_no_longer_available, vm.state.value.notice)
            assertNull(vm.state.value.error)
        }

    @Test
    fun `readiness needs an account, a cloud connection, and proof or a held token`() {
        val connection = CaregiverRepository.PatientConnection(
            connected = true, backupAllowed = true,
            lastSyncedAtMillis = null, hasToken = true,
        )
        assertTrue(FamilyUiState(hasAccount = true, connection = connection, needsSignIn = false).ready)
        assertFalse(FamilyUiState(hasAccount = false, connection = connection, needsSignIn = false).ready)
        assertFalse(
            FamilyUiState(hasAccount = true, connection = connection.copy(connected = false), needsSignIn = false).ready,
        )
        assertFalse(FamilyUiState(hasAccount = true, connection = connection, needsSignIn = true).ready)
        assertTrue(
            FamilyUiState(hasAccount = true, connection = connection, needsSignIn = true, password = "x").ready,
        )
        assertTrue(
            FamilyUiState(hasAccount = true, connection = connection, needsSignIn = true, googleAccount = true).ready,
        )
        assertFalse(
            FamilyUiState(hasAccount = true, connection = connection, needsSignIn = false, busy = true).ready,
        )
        assertTrue(connection.canInvite)
        assertFalse(connection.copy(backupAllowed = false).canInvite)
        assertFalse(connection.copy(connected = false).canInvite)
    }
}
