package com.physiosaathi.ui.account

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AuthResult
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The sign-in screen itself, drawn by Compose on Robolectric: what a patient sees and can press.
 *
 * The ViewModel is real, over the real account code, so a press here goes all the way to the
 * password check.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class LoginScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = SettingsRepository(MemoryPreferences())
    private val accounts = AccountRepository(MemoryAccountDao(), settings)

    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    /** A patient with a password account on this phone, signed out. */
    private fun withAccount() = runBlocking {
        assertEquals(
            AuthResult.Ok,
            accounts.signUp("Mansi", "mansi@example.com", "chardikala7", "chardikala7", "first_school", "govt school"),
        )
        accounts.signOut()
    }

    private fun show(
        google: FakeGoogleAccounts = FakeGoogleAccounts(context, configured = false),
        onSignedIn: () -> Unit = {},
    ): LoginViewModel {
        val vm = LoginViewModel(accounts, google)
        compose.setContent { LoginScreen(onSignedIn = onSignedIn, viewModel = vm) }
        compose.waitForIdle()
        return vm
    }

    /**
     * Waits, in real time, for work the ViewModel does off the main thread (the password hash).
     *
     * Not compose.waitUntil with a plain condition: that does not let Robolectric's main thread
     * run, so the ViewModel's result, which is handed back on that thread, would never arrive.
     */
    private fun eventually(seconds: Long = 20, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000
        while (true) {
            compose.waitForIdle()
            if (condition()) return
            check(System.nanoTime() < deadline) { "still waiting after $seconds seconds" }
            Thread.sleep(20)
        }
    }

    private fun signInButton() = compose.onNode(hasText(text(R.string.auth_sign_in)) and hasClickAction())

    private fun passwordBox() = compose.onNode(hasSetTextAction() and hasText(text(R.string.auth_password)))

    @Test
    fun the_right_password_signs_in() {
        withAccount()
        var signedIn = false
        val vm = show(onSignedIn = { signedIn = true })

        compose.onNode(hasSetTextAction() and hasText(text(R.string.auth_email))).performTextReplacement("mansi@example.com")
        passwordBox().performTextInput("chardikala7")
        signInButton().performClick()

        eventually { vm.state.value.let { it.signedIn || it.wrongCredentials } }
        assertTrue("the screen ended in ${vm.state.value}", vm.state.value.signedIn)
        eventually { signedIn }
    }

    @Test
    fun a_wrong_password_shows_the_message_and_does_not_sign_in() {
        withAccount()
        var signedIn = false
        show(onSignedIn = { signedIn = true })

        passwordBox().performTextInput("not-my-password")
        signInButton().performClick()

        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(text(R.string.err_wrong_credentials))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasText(text(R.string.err_wrong_credentials))).performScrollTo().assertIsDisplayed()
        assertTrue(!signedIn)
    }

    @Test
    fun while_locked_out_the_button_is_off_and_the_wait_is_shown() {
        withAccount()
        runBlocking { settings.setFailedSignIns(AccountRepository.TRIES_BEFORE_LOCKOUT, System.currentTimeMillis()) }
        show()

        // "Too many tries. Please wait 60 seconds." -- the number may already have ticked down.
        val lockedMessage = text(R.string.err_locked_out, 0).substringBefore("0")
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(lockedMessage, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        signInButton().assertIsNotEnabled()
    }

    @Test
    fun the_google_button_is_shown_only_when_this_build_can_use_it() {
        withAccount()
        show(FakeGoogleAccounts(context, configured = false))
        compose.onAllNodes(hasText(text(R.string.auth_google))).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }

    @Test
    fun the_google_button_is_there_and_usable_when_configured() {
        withAccount()
        show(FakeGoogleAccounts(context, configured = true))
        compose.onNode(hasText(text(R.string.auth_google)) and hasClickAction()).performScrollTo().assertIsEnabled()
        signInButton().assertIsEnabled()
    }

    @Test
    fun forgotten_password_switches_to_the_security_question() {
        withAccount()
        show()
        compose.onNode(hasText(text(R.string.auth_forgot)) and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText(text(R.string.auth_forgot_title))).assertIsDisplayed()
        compose.onNode(hasText(text(R.string.auth_reset)) and hasClickAction()).performScrollTo().assertIsEnabled()
    }
}
