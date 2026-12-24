@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.settings

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.googleIdentity
import com.physiosaathi.testing.inMemoryDatabase
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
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
 * The account and online records part of Settings: what is sent, when, and what is deleted.
 *
 * Real repositories and a real (in-memory) database; only Firebase and the Google sheet are
 * stand-ins. The thing most worth checking is what leaves the phone, and that nothing does
 * when the patient has said no.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SettingsBackupViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val server = FakeBackupServer()
    private val sync = SyncRepository(database.backupDao(), settings, apiFactory = { server })
    private val made = mutableListOf<SettingsViewModel>()

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    /** Settings as a signed-in patient with one exercise in their plan sees it. */
    private suspend fun TestScope.viewModel(
        googleSubject: String? = null,
        google: FakeGoogleAccounts = FakeGoogleAccounts(context),
    ): SettingsViewModel {
        val dao = MemoryAccountDao(accountRow(googleSubject = googleSubject))
        val accounts = AccountRepository(dao, settings, cloud = { server })
        server.session = "server-token"
        settings.setOwnerUid("server-token")
        settings.setSession(AccountRole.PATIENT)
        database.planDao().insertExercise(
            PlanExerciseEntity(exerciseId = "mini_squat", side = Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2, startDay = 20_000),
        )
        return SettingsViewModel(context, settings, database, accounts, sync, google).also {
            made += it
            runCurrent()
        }
    }

    private suspend fun plan() = database.backupDao().planExercises()

    /** Waits for the button press to finish, however many threads it went through. */
    private suspend fun SettingsViewModel.settled(): BackupUiState = backup.first { !it.busy }

    @Test
    fun `saving now asks for nothing more, because they are logged in`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.backUpNow()
        val state = vm.settled()

        assertEquals(SyncOutcome.UploadedAt(server.uploadedAt), state.outcome)
        assertEquals("the time is shown", server.uploadedAt, state.lastSyncedAt)
        assertTrue(server.signIns.isEmpty())
    }

    @Test
    fun `nothing is sent at all when the patient has said their records stay on the phone`() = runTest(main.dispatcher.scheduler) {
        settings.setBackupAllowed(false)
        val vm = viewModel()
        vm.backUpNow()

        assertEquals(SyncOutcome.NotAllowed, vm.settled().outcome)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `signing out saves what is left, ends the login and keeps the records`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        var done = false
        vm.signOut { done = true }.join()

        assertTrue(done)
        assertEquals(1, server.uploads.size)
        assertNull(server.session)
        assertFalse(settings.isSignedIn())
        assertEquals(1, plan().size)
    }

    @Test
    fun `clearing this phone never clears what is saved online`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.backUpNow()
        vm.settled()
        vm.clearAll {}.join()

        assertTrue(plan().isEmpty())
        assertNull("signed out", server.session)
        assertTrue("the online copy is untouched", server.stored != null)
        assertEquals(1, server.uploads.size)
    }

    @Test
    fun `deleting the account needs the right password`() = runTest(main.dispatcher.scheduler) {
        server.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val vm = viewModel()
        var done = false
        vm.deleteAccount("wrong") { done = true }
        assertEquals(SyncOutcome.Failed(SyncErrorKind.SIGN_IN_REFUSED), vm.settled().outcome)
        assertFalse(done)
        assertFalse(server.calls.contains("deleteAccount"))

        server.passwordAnswer = ApiResult.Ok("server-token")
        vm.deleteAccount("chardikala7") { done = true }
        assertEquals(SyncOutcome.AccountDeleted, vm.settled().outcome)
        assertTrue(done)
        assertFalse(settings.isSignedIn())
        assertEquals("this phone keeps its copy", 1, plan().size)
    }

    @Test
    fun `a Google account is deleted by choosing it again, and closing the sheet calls it off`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(
            context,
            results = listOf(GoogleSignInResult.Cancelled, GoogleSignInResult.Ok(googleIdentity())),
        )
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.deleteGoogleAccount(context) {}
        assertNull(vm.settled().outcome)
        assertTrue(server.calls.isEmpty())

        vm.deleteGoogleAccount(context) {}
        assertEquals(SyncOutcome.AccountDeleted, vm.settled().outcome)
        assertEquals(listOf("google:id-token-g-mansi"), server.signIns)
    }

    @Test
    fun `changing the password says when the current one is wrong`() = runTest(main.dispatcher.scheduler) {
        server.changePasswordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val vm = viewModel()
        vm.changePassword("wrong", "chardikala8", "chardikala8")
        assertEquals(PasswordChangeState.WrongPassword, vm.passwordChange.first { it != PasswordChangeState.Busy })

        server.changePasswordAnswer = ApiResult.Ok(Unit)
        vm.changePassword("chardikala7", "chardikala8", "chardikala8")
        assertEquals(PasswordChangeState.Changed, vm.passwordChange.first { it != PasswordChangeState.Busy })
    }
}
