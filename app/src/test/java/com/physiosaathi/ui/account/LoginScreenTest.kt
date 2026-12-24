package com.physiosaathi.ui.account

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.caregiver.ScriptedCaregiverCache
import com.physiosaathi.ui.caregiver.ScriptedCaregiverServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The login page itself, drawn by Compose on Robolectric: what somebody sees and can press. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class LoginScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val patients = FakeBackupServer()
    private val doctors = FakeBackupServer()
    private val accounts = AccountRepository(
        MemoryAccountDao(), settings, cloud = { if (it == AccountRole.PATIENT) patients else doctors },
    )
    private var arrivedAt: LoginDestination? = null

    @After
    fun tearDown() = database.close()

    private fun text(id: Int) = context.getString(id)

    private fun show(googleConfigured: Boolean = false, onFamilyMember: (() -> Unit)? = null): LoginViewModel {
        val caregiver = CaregiverRepository(
            settings, ScriptedCaregiverCache(), apiFactory = { ScriptedCaregiverServer() },
            encryptToken = { "enc:$it" }, decryptToken = { it.removePrefix("enc:") },
        )
        val vm = LoginViewModel(
            accounts, SyncRepository(database.backupDao(), settings, apiFactory = { patients }), caregiver,
            FakeGoogleAccounts(context, configured = googleConfigured), settings,
        )
        compose.setContent { LoginScreen({ arrivedAt = it }, onFamilyMember, vm) }
        compose.waitForIdle()
        return vm
    }

    private fun button(id: Int): SemanticsNodeInteraction =
        compose.onNode(hasText(text(id), substring = true) and hasClickAction() and !hasSetTextAction())

    private fun press(id: Int) {
        button(id).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun type(id: Int, value: String) =
        compose.onNode(hasSetTextAction() and hasText(text(id))).performScrollTo().performTextInput(value)

    private fun shown(id: Int) = compose.onAllNodes(hasText(text(id))).fetchSemanticsNodes().isNotEmpty()

    /**
     * Waits, in real time, for work done off the main thread.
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

    @Test
    fun the_page_opens_on_who_you_are_and_the_ways_in_with_no_way_past_it() {
        show(googleConfigured = true)

        button(R.string.auth_role_patient).assertIsDisplayed()
        button(R.string.auth_role_doctor).assertIsDisplayed()
        button(R.string.auth_login_with_email).performScrollTo().assertIsEnabled()
        button(R.string.auth_login_with_google).performScrollTo().assertIsEnabled()
        button(R.string.auth_sign_up).performScrollTo().assertIsEnabled()
        // No boxes until somebody has said they want to type.
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun a_patient_logs_in() {
        patients.entries["server-token"] = AccountEntry(AccountRole.PATIENT, "Mansi")
        show()
        press(R.string.auth_login_with_email)
        type(R.string.auth_email, "mansi@example.com")
        type(R.string.auth_password, "chardikala7")
        press(R.string.auth_log_in)

        eventually { arrivedAt != null }
        assertEquals(LoginDestination.SETUP, arrivedAt)
        assertEquals(listOf("signin:mansi@example.com:chardikala7"), patients.signIns)
    }

    @Test
    fun a_doctor_signs_up() {
        show()
        press(R.string.auth_role_doctor)
        press(R.string.auth_sign_up)
        type(R.string.auth_name, "Dr Singh")
        type(R.string.auth_email, "doctor@example.com")
        type(R.string.auth_password, "chardikala7")
        type(R.string.auth_password_repeat, "chardikala7")
        press(R.string.auth_sign_up)

        eventually { arrivedAt != null }
        assertEquals(LoginDestination.DOCTOR, arrivedAt)
        assertEquals(AccountEntry(AccountRole.DOCTOR, "Dr Singh"), doctors.entries["server-token"])
        assertTrue(patients.calls.isEmpty())
    }

    @Test
    fun a_refused_password_shows_the_message_and_stays_on_the_page() {
        patients.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        show()
        press(R.string.auth_login_with_email)
        type(R.string.auth_email, "mansi@example.com")
        type(R.string.auth_password, "not-my-password")
        press(R.string.auth_log_in)

        eventually { shown(R.string.auth_login_refused) }
        compose.onNode(hasText(text(R.string.auth_login_refused))).performScrollTo().assertIsDisplayed()
        assertEquals(null, arrivedAt)
    }

    @Test
    fun the_google_button_is_shown_only_when_this_build_can_use_it() {
        show(googleConfigured = false)
        assertTrue(!shown(R.string.auth_login_with_google))
    }

    @Test
    fun a_family_member_has_their_own_way_in() {
        var asked = false
        show(onFamilyMember = { asked = true })
        press(R.string.caregiver_entry)
        assertTrue(asked)
    }
}
