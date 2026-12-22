@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.account

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AuthResult
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.googleIdentity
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
 * The sign-in screen's logic, against the real account code and real password hashing.
 *
 * Robolectric only because the hashing encodes with android.util.Base64.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LoginViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private var clock = 1_800_000_000_000L
    private val accounts = AccountRepository(dao, settings, now = { clock })
    private val made = mutableListOf<LoginViewModel>()

    @After
    fun tearDown() = made.forEach { it.viewModelScope.cancel() }

    /** A patient who set up a password account on this phone and has since signed out. */
    private suspend fun passwordAccount() {
        val result = accounts.signUp(
            name = "Mansi",
            email = "Mansi@Example.com",
            password = "chardikala7",
            repeatPassword = "chardikala7",
            securityQuestion = "first_school",
            securityAnswer = "Govt School Patiala",
        )
        assertEquals(AuthResult.Ok, result)
        accounts.signOut()
    }

    private fun TestScope.viewModel(google: FakeGoogleAccounts = FakeGoogleAccounts(context)): LoginViewModel =
        LoginViewModel(accounts, google).also {
            made += it
            runCurrent()
        }

    private suspend fun LoginViewModel.settled(): LoginUiState = state.first { !it.busy }

    @Test
    fun `the email of the account on this phone is filled in already`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        assertEquals("mansi@example.com", vm.state.first { it.email.isNotEmpty() }.email)
        assertEquals("first_school", vm.state.value.securityQuestionId)
    }

    @Test
    fun `the right password signs in, whatever the case of the email`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        vm.setEmail(" MANSI@example.com ")
        vm.setPassword("chardikala7")

        vm.signIn()
        val state = vm.settled()

        assertTrue(state.signedIn)
        assertEquals("the password is not kept on screen", "", state.password)
        assertTrue(settings.isSignedIn())
    }

    @Test
    fun `a wrong password says so, clears the box, and does not sign in`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        vm.setPassword("not-my-password")

        vm.signIn()
        val state = vm.settled()

        assertFalse(state.signedIn)
        assertEquals(WrongField.PASSWORD, state.wrongField)
        assertEquals("", state.password)
        assertFalse(settings.isSignedIn())

        vm.setPassword("c")
        assertNull("typing again clears the message", vm.state.value.wrongField)
    }

    @Test
    fun `a wrong email is told apart from a wrong password`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        vm.setEmail("someone-else@example.com")
        vm.setPassword("chardikala7")

        vm.signIn()

        val state = vm.settled()
        assertFalse(state.signedIn)
        assertEquals(WrongField.EMAIL, state.wrongField)
        assertEquals(
            AuthResult.WrongEmail,
            accounts.signIn("someone-else@example.com", "chardikala7"),
        )
    }

    @Test
    fun `start fresh clears data and says so`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        var cleared = false
        val vm = LoginViewModel(accounts, FakeGoogleAccounts(context)) { cleared = true }
            .also { made += it; runCurrent() }

        vm.startFresh()

        assertTrue(vm.settled().dataCleared)
        assertTrue(cleared)
    }

    @Test
    fun `five wrong passwords lock sign-in for a minute, the right one included`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        repeat(AccountRepository.TRIES_BEFORE_LOCKOUT) {
            vm.setPassword("wrong-$it")
            vm.signIn()
            vm.settled()
        }
        assertEquals(60L, vm.state.value.lockedOutSeconds)

        vm.setPassword("chardikala7")
        vm.signIn()
        val locked = vm.settled()
        assertFalse("not even the right password while locked", locked.signedIn)
        assertTrue(locked.lockedOutSeconds > 0)

        clock += AccountRepository.LOCKOUT_MS
        vm.signIn()
        assertTrue("after the wait the right password works", vm.settled().signedIn)
    }

    @Test
    fun `a lock still running when the screen opens is shown straight away`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        settings.setFailedSignIns(AccountRepository.TRIES_BEFORE_LOCKOUT, clock - 20_000)
        val vm = viewModel()
        assertEquals(40L, vm.state.value.lockedOutSeconds)
    }

    @Test
    fun `a forgotten password is reset with the security answer, in any case and spacing`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        vm.forgotten()
        assertEquals(LoginMode.FORGOTTEN, vm.state.value.mode)
        vm.setAnswer("  govt school PATIALA ")
        vm.setNewPassword("navapassword1")
        vm.setRepeatPassword("navapassword1")

        vm.reset()

        assertTrue(vm.settled().signedIn)
        accounts.signOut()
        assertEquals("the new password works", AuthResult.Ok, accounts.signIn("mansi@example.com", "navapassword1"))
        assertEquals(AuthResult.WrongPassword, accounts.signIn("mansi@example.com", "chardikala7"))
    }

    @Test
    fun `a wrong security answer changes nothing`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        vm.forgotten()
        vm.setAnswer("some other school")
        vm.setNewPassword("navapassword1")
        vm.setRepeatPassword("navapassword1")

        vm.reset()

        val state = vm.settled()
        assertFalse(state.signedIn)
        assertEquals(WrongField.ANSWER, state.wrongField)
        assertEquals(AuthResult.Ok, accounts.signIn("mansi@example.com", "chardikala7"))
    }

    @Test
    fun `new passwords that do not match are caught before anything is checked`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel()
        vm.forgotten()
        vm.setAnswer("govt school patiala")
        vm.setNewPassword("navapassword1")
        vm.setRepeatPassword("navapassword2")

        vm.reset()

        assertEquals(listOf(CredentialProblem.PASSWORDS_DO_NOT_MATCH), vm.settled().problems)
    }

    @Test
    fun `the Google button is only offered when this build can use it`() = runTest(main.dispatcher.scheduler) {
        assertFalse(viewModel(FakeGoogleAccounts(context, configured = false)).googleOffered)
        assertTrue(viewModel(FakeGoogleAccounts(context, configured = true)).googleOffered)
    }

    @Test
    fun `Google signs in to the account it made here`() = runTest(main.dispatcher.scheduler) {
        assertEquals(AuthResult.Ok, accounts.signInWithGoogle(googleIdentity()))
        accounts.signOut()
        val vm = viewModel(FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity()))))

        vm.signInWithGoogle(context)

        assertTrue(vm.settled().signedIn)
    }

    @Test
    fun `Google with the same email joins the password account made here, keeping it`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val vm = viewModel(FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(googleIdentity()))))

        vm.signInWithGoogle(context)

        assertTrue(vm.settled().signedIn)
        val row = dao.get()!!
        assertEquals("g-mansi", row.googleSubject)
        assertEquals("the same account, not a new one", "Mansi", row.displayName)
    }

    @Test
    fun `somebody else's Google account cannot open the account on this phone`() = runTest(main.dispatcher.scheduler) {
        passwordAccount()
        val stranger = googleIdentity(subject = "g-stranger", email = "stranger@example.com")
        val vm = viewModel(FakeGoogleAccounts(context, results = listOf(GoogleSignInResult.Ok(stranger))))

        vm.signInWithGoogle(context)
        val state = vm.settled()

        assertFalse(state.signedIn)
        // Said plainly: this Google account is not the account on this phone. It is
        // not a wrong password, and must not be reported as one.
        assertEquals(GoogleProblem.DIFFERENT_ACCOUNT, state.googleProblem)
        assertNull(state.wrongField)
        assertNull("the account is left exactly as it was", dao.get()!!.googleSubject)
        assertEquals("mansi@example.com", dao.get()!!.email)
    }

    @Test
    fun `a Google sheet that fails or finds no account says which, and closing it says nothing`() = runTest(main.dispatcher.scheduler) {
        val google = FakeGoogleAccounts(
            context,
            results = listOf(
                GoogleSignInResult.NoAccountOnPhone,
                GoogleSignInResult.Failed("no network"),
                GoogleSignInResult.Cancelled,
            ),
        )
        val vm = viewModel(google)

        vm.signInWithGoogle(context)
        assertEquals(GoogleProblem.NO_ACCOUNT, vm.settled().googleProblem)

        vm.signInWithGoogle(context)
        assertEquals(GoogleProblem.FAILED, vm.settled().googleProblem)

        vm.dismissGoogleProblem()
        vm.signInWithGoogle(context)
        val closed = vm.settled()
        assertNull(closed.googleProblem)
        assertFalse(closed.signedIn)
        assertNull(closed.wrongField)
    }

    @Test fun `a Google account is known to be one, so no password is offered`() = runTest {
        // signUp stores a random UUID in the password column for a Google account, so the
        // password check can only ever fail and the question can only ever be absent.
        assertEquals(AuthResult.Ok, accounts.signInWithGoogle(googleIdentity()))
        accounts.signOut()

        val state = viewModel().settled()
        assertTrue(state.googleAccount)
        // Nothing for the forgotten-password flow to ask, which is why offering it lied.
        assertNull(state.securityQuestionId)
    }

    @Test fun `a password account still offers the password`() = runTest {
        passwordAccount()
        val state = viewModel().settled()
        assertFalse(state.googleAccount)
        assertEquals("first_school", state.securityQuestionId)
    }

    @Test fun `no account on the phone is said plainly, not blamed on the password`() = runTest {
        // No signUp at all: the gate should never route here, but when it does the screen
        // used to report a wrong password for an account that does not exist.
        val vm = viewModel()
        vm.setEmail("mansi@example.com")
        vm.setPassword("chardikala7")
        vm.signIn()

        val state = vm.settled()
        assertTrue(state.noAccount)
        assertNull(state.wrongField)
        assertFalse(state.signedIn)
    }
}
