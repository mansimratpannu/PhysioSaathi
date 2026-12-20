@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.settings

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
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
 * The backup part of Settings: what is sent to the server, when, and what the patient is told.
 *
 * Real repositories and a real (in-memory) database; only the server and the Google sheet are
 * stand-ins. The thing most worth checking is what leaves the phone: which password goes where,
 * and that nothing is sent at all when the patient has not said so.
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

    private fun TestScope.viewModel(
        googleSubject: String? = null,
        google: FakeGoogleAccounts = FakeGoogleAccounts(context),
    ): SettingsViewModel {
        val accounts = AccountRepository(MemoryAccountDao(accountRow(googleSubject = googleSubject)), settings)
        return SettingsViewModel(context, settings, database, accounts, sync, google).also {
            made += it
            runCurrent()
        }
    }

    /** Waits for the button press to finish, however many threads it went through. */
    private suspend fun SettingsViewModel.settled(): BackupUiState = backup.first { !it.busy }

    @Test
    fun `a password account sends its email and the typed password, and the time is shown`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.setServerAddress("https://backup.example.com")
        vm.setBackupPassword("chardikala7")

        vm.backUpNow(context)
        val state = vm.settled()

        assertEquals(listOf("signin:mansi@example.com:chardikala7"), server.signIns)
        assertEquals(SyncOutcome.UploadedAt(server.uploadedAt), state.outcome)
        assertEquals(server.uploadedAt, state.lastSyncedAt)
        assertEquals("the address is kept for next time", "https://backup.example.com", settings.serverAddress())
        assertTrue("signed in, the token is held for the next press", sync.hasSession())
    }

    @Test
    fun `too many wrong passwords is its own answer, not a wrong password`() = runTest(main.dispatcher.scheduler) {
        server.passwordAnswer = ApiResult.Failed(SyncErrorKind.TOO_MANY_TRIES)
        val vm = viewModel()
        vm.setServerAddress("https://backup.example.com")
        vm.setBackupPassword("chardikala7")

        vm.backUpNow(context)

        assertEquals(SyncOutcome.Failed(SyncErrorKind.TOO_MANY_TRIES), vm.settled().outcome)
        // Not turned into a register: a limited sign-in is not a missing account.
        assertEquals(listOf("signin:mansi@example.com:chardikala7"), server.signIns)
        assertFalse(sync.hasSession())
    }

    @Test
    fun `nothing is sent at all when the patient has said their records stay on the phone`() = runTest(main.dispatcher.scheduler) {
        settings.setBackupAllowed(false)
        val vm = viewModel()
        vm.setServerAddress("https://backup.example.com")
        vm.setBackupPassword("chardikala7")

        vm.backUpNow(context)

        assertEquals(SyncOutcome.NotAllowed, vm.settled().outcome)
        assertTrue("not even the password", server.calls.isEmpty())
    }

    @Test
    fun `a Google account needs no password box, and sends the id token from the sheet`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity())))
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")

        assertTrue("ready without a password", vm.backup.first { it.googleAccount }.ready)

        vm.backUpNow(context)
        val state = vm.settled()

        assertEquals(1, google.opened)
        assertEquals(listOf("google:id-token-g-mansi:null:false"), server.signIns)
        assertEquals(SyncOutcome.UploadedAt(server.uploadedAt), state.outcome)
    }

    @Test
    fun `a different Google account from the one on this phone sends nothing`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity(subject = "g-someone-else"))))
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")

        vm.backUpNow(context)

        assertEquals(SyncOutcome.Failed(SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT), vm.settled().outcome)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `closing the Google sheet is not an error, and no Google account is said plainly`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(
            context,
            results = listOf(GoogleSignInResult.Cancelled, GoogleSignInResult.NoAccountOnPhone),
        )
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")

        vm.backUpNow(context)
        val closed = vm.settled()
        assertNull(closed.outcome)
        assertNull(closed.googleProblem)

        vm.backUpNow(context)
        assertEquals(com.physiosaathi.ui.account.GoogleProblem.NO_ACCOUNT, vm.settled().googleProblem)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `an older password account asks first, and joining sends that password with the same token`() = runTest(main.dispatcher.scheduler) {
        server.googleAnswers += ApiResult.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        val google = FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity())))
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")

        vm.backUpNow(context)
        val asking = vm.settled()
        assertTrue("the patient is asked: join or start fresh", asking.choosingAccount)
        assertNull("nothing has gone wrong yet", asking.outcome)
        assertFalse(sync.hasSession())

        vm.setAccountPassword("old-password")
        vm.joinWithPassword()
        val done = vm.settled()

        assertEquals(1, google.opened)
        assertEquals(
            listOf("google:id-token-g-mansi:null:false", "google:id-token-g-mansi:old-password:false"),
            server.signIns,
        )
        assertEquals(SyncOutcome.UploadedAt(server.uploadedAt), done.outcome)
        assertFalse(done.choosingAccount)
        assertEquals("the old password is not kept once used", "", done.accountPassword)
    }

    @Test
    fun `a wrong old password, then too many, keep the choice open and say which`() = runTest(main.dispatcher.scheduler) {
        server.googleAnswers += ApiResult.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        server.googleAnswers += ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        server.googleAnswers += ApiResult.Failed(SyncErrorKind.TOO_MANY_TRIES)
        val google = FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity())))
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")
        vm.backUpNow(context)
        vm.settled()

        vm.setAccountPassword("wrong-one")
        vm.joinWithPassword()
        val wrong = vm.settled()
        assertTrue(wrong.choosingAccount)
        assertEquals(SyncErrorKind.SIGN_IN_REFUSED, wrong.accountPasswordError)

        vm.setAccountPassword("wrong-two")
        vm.joinWithPassword()
        val limited = vm.settled()
        assertTrue(limited.choosingAccount)
        assertEquals(SyncErrorKind.TOO_MANY_TRIES, limited.accountPasswordError)
        assertEquals("the sheet is not shown again for each try", 1, google.opened)
    }

    @Test
    fun `starting fresh asks the server to replace the old account and sends no password`() = runTest(main.dispatcher.scheduler) {
        server.googleAnswers += ApiResult.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        val google = FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity())))
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")
        vm.backUpNow(context)
        vm.settled()

        vm.startFresh()
        val done = vm.settled()

        assertEquals("google:id-token-g-mansi:null:true", server.signIns.last())
        assertEquals(SyncOutcome.UploadedAt(server.uploadedAt), done.outcome)
    }

    @Test
    fun `leaving the older account alone sends nothing more`() = runTest(main.dispatcher.scheduler) {
        server.googleAnswers += ApiResult.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        val google = FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity())))
        val vm = viewModel(googleSubject = "g-mansi", google = google)
        vm.setServerAddress("https://backup.example.com")
        vm.backUpNow(context)
        vm.settled()
        vm.setAccountPassword("typed-then-changed-my-mind")

        vm.cancelGoogleChoice()
        vm.startFresh()   // a stray press after cancelling must not replace anything
        runCurrent()

        val state = vm.settled()
        assertFalse(state.choosingAccount)
        assertEquals("", state.accountPassword)
        assertEquals(1, server.signIns.size)
    }

    @Test
    fun `signing out drops the server token, so the next backup has to sign in again`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.setServerAddress("https://backup.example.com")
        vm.setBackupPassword("chardikala7")
        vm.backUpNow(context)
        vm.settled()
        assertTrue(sync.hasSession())

        var signedOut = false
        vm.signOut { signedOut = true }.join()

        assertTrue(signedOut)
        assertFalse(sync.hasSession())
        assertFalse(settings.isSignedIn())
    }
}
