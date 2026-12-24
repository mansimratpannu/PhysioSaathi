@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.account

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupJson
import com.physiosaathi.sync.BackupProfile
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.googleIdentity
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.caregiver.ScriptedCaregiverCache
import com.physiosaathi.ui.caregiver.ScriptedCaregiverServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The login page's logic, over the real repositories and database. Only Firebase is a stand-in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LoginViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private val patients = FakeBackupServer()
    private val doctors = FakeBackupServer()
    private val accounts = AccountRepository(
        dao, settings, cloud = { if (it == AccountRole.PATIENT) patients else doctors },
    )
    private val sync = SyncRepository(database.backupDao(), settings, apiFactory = { patients })
    private val caregiver = CaregiverRepository(
        settings, ScriptedCaregiverCache(), apiFactory = { ScriptedCaregiverServer() },
        encryptToken = { "enc:$it" }, decryptToken = { it.removePrefix("enc:") },
    )
    private val made = mutableListOf<LoginViewModel>()

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private fun TestScope.viewModel(google: FakeGoogleAccounts = FakeGoogleAccounts(context)) = LoginViewModel(
        accounts, sync, caregiver, google, settings,
        clearPhone = {
            withContext(Dispatchers.IO) { database.clearAllTables() }
            settings.clear()
        },
    ).also {
        made += it
        runCurrent()
    }

    private suspend fun LoginViewModel.settled(): LoginUiState = state.first { !it.busy }

    private fun LoginViewModel.fill(email: String = "mansi@example.com", password: String = "chardikala7") {
        setEmail(email)
        setPassword(password)
    }

    private suspend fun recordsOnPhone() {
        database.planDao().insertExercise(exercise("mini_squat"))
    }

    private fun exercise(name: String) = PlanExerciseEntity(
        exerciseId = name, side = Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2, startDay = 20_000,
    )

    private fun recordsInCloud() {
        patients.entries["server-token"] = AccountEntry(AccountRole.PATIENT, "Mansi")
        patients.serverUpdatedAt = 9_000
        patients.stored = BackupJson.write(
            BackupSnapshot(planExercises = listOf(exercise("heel_slide").copy(id = 1))),
            BackupProfile(patientName = "Mansi"), 9_000,
        )
    }

    private suspend fun plan() = database.backupDao().planExercises().map { it.exerciseId }

    @Test
    fun `signing up makes the account and its entry, and goes on to setup`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.setMode(LoginMode.SIGN_UP)
        vm.setName("Mansi")
        vm.fill(email = " Mansi@Example.com ")
        vm.setRepeatPassword("chardikala7")

        vm.submit()
        val state = vm.settled()

        assertEquals(LoginDestination.SETUP, state.done)
        assertEquals(AccountEntry(AccountRole.PATIENT, "Mansi"), patients.entries["server-token"])
        assertEquals("the password is not kept on screen", "", state.password)
        assertEquals(AccountRole.PATIENT, accounts.session())
        assertEquals("mansi@example.com", dao.get()?.email)
    }

    @Test
    fun `logging in on a new phone brings the records with it`() = runTest(main.dispatcher.scheduler) {
        recordsInCloud()
        val vm = viewModel()
        vm.fill()
        vm.submit()

        assertTrue(vm.settled().done != null)
        assertEquals(listOf("heel_slide"), plan())
        assertTrue("nothing is made or sent", patients.uploads.isEmpty() && patients.calls.none { it.startsWith("entry") })
    }

    @Test
    fun `a doctor goes to the doctor's side and nothing of the patient's is touched`() = runTest(main.dispatcher.scheduler) {
        doctors.entries["server-token"] = AccountEntry(AccountRole.DOCTOR, "Dr Singh")
        val vm = viewModel()
        vm.setRole(AccountRole.DOCTOR)
        vm.fill(email = "doctor@example.com")
        vm.submit()

        assertEquals(LoginDestination.DOCTOR, vm.settled().done)
        assertEquals(AccountRole.DOCTOR, accounts.session())
        assertEquals("doctor@example.com", caregiver.caregiverSession()?.email)
        assertTrue(patients.calls.isEmpty())
        assertNull(dao.get())
    }

    @Test
    fun `the wrong side of the selector is explained, not worked around`() = runTest(main.dispatcher.scheduler) {
        patients.entries["server-token"] = AccountEntry(AccountRole.DOCTOR, "Dr Singh")
        doctors.entries["server-token"] = AccountEntry(AccountRole.PATIENT, "Mansi")
        val vm = viewModel()
        vm.fill()
        vm.submit()
        assertEquals(R.string.auth_is_doctor_account, vm.settled().error)

        vm.setRole(AccountRole.DOCTOR)
        assertNull("changing it clears the message", vm.state.value.error)
        vm.submit()
        assertEquals(R.string.auth_is_patient_account, vm.settled().error)
        assertNull(accounts.session())
    }

    @Test
    fun `a refused login says so and signs nobody in`() = runTest(main.dispatcher.scheduler) {
        patients.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val vm = viewModel()
        vm.fill()
        vm.submit()

        val state = vm.settled()
        assertEquals(R.string.auth_login_refused, state.error)
        assertNull(state.done)
        assertFalse(settings.isSignedIn())
        assertEquals(listOf("signin:mansi@example.com:chardikala7"), patients.calls)
    }

    @Test
    fun `a form that is not filled in is not sent`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.submit()
        assertEquals(
            listOf(CredentialProblem.EMAIL_EMPTY, CredentialProblem.PASSWORD_TOO_SHORT),
            vm.state.value.problems,
        )
        vm.setMode(LoginMode.SIGN_UP)
        vm.submit()
        assertTrue(CredentialProblem.NAME_EMPTY in vm.state.value.problems)
        vm.forgotPassword()
        assertEquals(listOf(CredentialProblem.EMAIL_EMPTY), vm.state.value.problems)
        assertTrue(patients.calls.isEmpty())
    }

    @Test
    fun `losing the connection before the records arrive does not open an empty app`() = runTest(main.dispatcher.scheduler) {
        patients.metaAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        val vm = viewModel()
        vm.fill()
        vm.submit()

        assertEquals(R.string.auth_err_offline, vm.settled().error)
        assertNull(accounts.session())
        assertNull(patients.session)
    }

    @Test
    fun `an account made on this phone before keeps its records when it signs up`() = runTest(main.dispatcher.scheduler) {
        dao.put(accountRow())
        recordsOnPhone()
        val vm = viewModel()
        assertEquals("filled in already", "mansi@example.com", vm.state.first { it.email.isNotEmpty() }.email)
        vm.setMode(LoginMode.SIGN_UP)
        vm.setName("Mansi")
        vm.fill()
        vm.setRepeatPassword("chardikala7")
        vm.submit()

        val state = vm.settled()
        assertNull(state.otherOwner)
        assertTrue(state.done != null)
        assertEquals(listOf("mini_squat"), plan())
        assertEquals("and they are saved online", 1, patients.uploads.size)
    }

    @Test
    fun `somebody else's records are only removed after asking`() = runTest(main.dispatcher.scheduler) {
        dao.put(accountRow(email = "bibi@example.com"))
        recordsOnPhone()
        val vm = viewModel()
        vm.fill()
        vm.submit()
        assertEquals("bibi@example.com", vm.settled().otherOwner)
        assertEquals(listOf("mini_squat"), plan())
        assertNull("not in yet", accounts.session())

        vm.cancelWaiting()
        vm.settled()
        assertEquals(listOf("mini_squat"), plan())
        assertNull(patients.session)

        vm.submit()
        vm.settled()
        vm.replaceOtherOwner()
        assertEquals(LoginDestination.SETUP, vm.settled().done)
        assertTrue(plan().isEmpty())
        assertTrue("never sent to the wrong account", patients.uploads.isEmpty())
        assertEquals("mansi@example.com", dao.get()?.email)
    }

    @Test
    fun `different records in both places are the patient's to choose between`() = runTest(main.dispatcher.scheduler) {
        recordsInCloud()
        recordsOnPhone()
        val vm = viewModel()
        vm.fill()
        vm.submit()
        val asking = vm.settled()
        assertTrue(asking.choosingRecords)
        assertNull(asking.done)

        vm.keepThisPhone()
        val state = vm.settled()
        assertTrue(state.done != null)
        assertFalse(state.choosingRecords)
        assertEquals(listOf("mini_squat"), plan())
        assertEquals(1, patients.uploads.size)
    }

    @Test
    fun `Google logs in with the token from the sheet, and closing the sheet is not an error`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(
            context,
            results = listOf(
                GoogleSignInResult.Cancelled,
                GoogleSignInResult.NoAccountOnPhone,
                GoogleSignInResult.Ok(googleIdentity()),
            ),
        )
        val vm = viewModel(google)
        vm.continueWithGoogle(context)
        vm.settled().let { assertTrue(it.error == null && it.googleProblem == null && it.done == null) }
        vm.continueWithGoogle(context)
        assertEquals(GoogleProblem.NO_ACCOUNT, vm.settled().googleProblem)
        assertTrue(patients.calls.isEmpty())

        vm.continueWithGoogle(context)
        assertEquals(LoginDestination.SETUP, vm.settled().done)
        assertEquals(listOf("google:id-token-g-mansi"), patients.signIns)
        assertEquals("g-mansi", dao.get()?.googleSubject)
    }

    @Test
    fun `a forgotten password is a link by email`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.setEmail("Mansi@example.com")
        vm.forgotPassword()
        assertEquals("Mansi@example.com", vm.settled().resetSentTo)
        assertEquals(listOf("reset:mansi@example.com"), patients.calls)
    }
}
