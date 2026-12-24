package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.googleIdentity
import com.physiosaathi.ui.theme.PhysioTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Deleting the account from the foot of the doctor's list and of a family member's profile.
 *
 * With Google accounts only: under Robolectric a dialog with a text field in it never comes to
 * rest. The password goes the same way from there on, see CaregiverViewModelTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class DeleteAccountScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = ScriptedCaregiverServer()
    private val google = FakeGoogleAccounts(context, results = List(2) { GoogleSignInResult.Ok(googleIdentity()) })
    private var signedOut = 0

    private fun text(@StringRes id: Int) = context.getString(id)
    private fun count(words: String) = rule.onAllNodes(hasText(words)).fetchSemanticsNodes().size
    private fun waitFor(@StringRes id: Int) = rule.waitUntil(10_000) { count(text(id)) > 0 }
    private fun button(@StringRes id: Int) = rule.onNode(hasText(text(id)) and hasClickAction())

    private fun deletions() = server.calls.count { it.startsWith("deleteAccount") }

    private fun open(role: AccountRole) {
        server.session = "server-token"
        server.passwordAccount = false
        server.entry = AccountEntry(role, "Somebody")
        val settings = SettingsRepository(MemoryPreferences())
        runBlocking { settings.setCaregiverSession("rao@example.com", "enc:server-token") }
        val repo = CaregiverRepository(
            settings = settings,
            cache = ScriptedCaregiverCache(),
            apiFactory = { server },
            encryptToken = { "enc:$it" },
            decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
        )
        val doctor = role == AccountRole.DOCTOR
        val entryRole = if (doctor) LinkRole.DOCTOR else LinkRole.CAREGIVER
        val viewModel = CaregiverViewModel(repo, google, entryRole)
        rule.setContent {
            PhysioTheme(animationsOn = false) {
                CaregiverScreen(
                    onBack = null,
                    entryRole = entryRole,
                    onSignedOut = if (doctor) ({ signedOut++ }) else null,
                    viewModel = viewModel,
                )
            }
        }
        if (!doctor) {
            waitFor(R.string.caregiver_profile)
            button(R.string.caregiver_profile).performClick()
        }
        waitFor(R.string.auth_sign_out)
        rule.waitForIdle()
        button(R.string.backup_delete_account).performScrollTo().performClick()
        waitFor(R.string.backup_confirm_account_title)
    }

    @Test
    fun `a doctor is told what goes and what stays, and is asked again after a failure`() {
        server.deleteAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        open(AccountRole.DOCTOR)
        assertEquals(1, count(text(R.string.doctor_delete_account_body)))
        assertEquals(1, count(text(R.string.backup_delete_google_prompt)))
        assertEquals(0, deletions())

        button(R.string.action_delete).performClick()
        waitFor(R.string.err_delete_unfinished)
        assertEquals("still says what goes", 1, count(text(R.string.doctor_delete_account_body)))
        assertEquals(0, signedOut)

        server.deleteAnswer = ApiResult.Ok(Unit)
        button(R.string.action_delete).performClick()
        rule.waitUntil(10_000) { signedOut > 0 }
        assertEquals(2, deletions())
    }

    @Test
    fun `a family member can think better of it, and sees when it is done`() {
        open(AccountRole.FAMILY)
        assertEquals(1, count(text(R.string.caregiver_delete_account_body)))
        button(R.string.action_cancel).performClick()
        rule.waitUntil(10_000) { count(text(R.string.backup_confirm_account_title)) == 0 }
        assertEquals(0, deletions())

        button(R.string.backup_delete_account).performScrollTo().performClick()
        waitFor(R.string.backup_confirm_account_title)
        button(R.string.action_delete).performClick()
        waitFor(R.string.caregiver_account_deleted)
        assertEquals(1, count(text(R.string.caregiver_intro)))
        assertEquals(1, deletions())
    }

    @Test
    fun `a patient's account gets the way to delete it, and no button here`() {
        open(AccountRole.PATIENT)
        assertEquals(1, count(text(R.string.err_account_is_a_patients)))
        assertEquals(0, count(text(R.string.action_delete)))
        button(R.string.action_ok).performClick()
        rule.waitUntil(10_000) { count(text(R.string.backup_confirm_account_title)) == 0 }
        assertEquals(0, deletions())
    }
}
