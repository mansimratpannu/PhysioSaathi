package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupJson
import com.physiosaathi.sync.BackupProfile
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.ui.theme.PhysioTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A doctor with two patients: a list first, then one patient at a time under their own name. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class DoctorPatientsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = ScriptedCaregiverServer()

    private fun text(@StringRes id: Int) = context.getString(id)
    private fun count(words: String) = rule.onAllNodes(hasText(words)).fetchSemanticsNodes().size
    private fun waitFor(words: String) = rule.waitUntil(10_000) { count(words) > 0 }

    private fun patient(email: String, name: String, id: String) {
        val known = (server.patientsAnswer as ApiResult.Ok).value
        server.patientsAnswer =
            ApiResult.Ok(known + LinkedPatient(email, 1, 1_800_000_000_000, LinkRole.DOCTOR, name = name, shareId = id))
        server.backupAnswers[email] =
            ApiResult.Ok(BackupJson.write(BackupSnapshot(), BackupProfile(patientName = name), updatedAtMillis = 1_800_000_000_000))
    }

    private fun show() {
        val settings = SettingsRepository(MemoryPreferences())
        runBlocking { settings.setCaregiverSession("rao@example.com", "enc:server-token") }
        val repo = CaregiverRepository(
            settings = settings,
            cache = ScriptedCaregiverCache(),
            apiFactory = { server },
            encryptToken = { "enc:$it" },
            decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
        )
        val viewModel = CaregiverViewModel(repo, FakeGoogleAccounts(context), LinkRole.DOCTOR)
        rule.setContent {
            PhysioTheme(animationsOn = false) {
                CaregiverScreen(onBack = null, entryRole = LinkRole.DOCTOR, onSignedOut = {}, viewModel = viewModel)
            }
        }
    }

    @Test
    fun `the health overview is behind the patient's name`() {
        patient("mother@example.com", "Asha", "PT-2222-2222")
        patient("father@example.com", "Ravi", "PT-3333-3333")
        show()

        waitFor("Ravi")
        assertEquals("no figures on the list", 0, count(text(R.string.home_overview_title)))

        rule.onNode(hasText("Ravi") and hasClickAction()).performClick()
        waitFor(text(R.string.home_overview_title))
        assertEquals("in the bar and on the card", 2, count("Ravi"))
        assertEquals(0, count("Asha"))
        // The bar does not scroll, so the name is still there beside the last chart.
        rule.onNode(hasText(text(R.string.caregiver_refresh))).performScrollTo()
        assertTrue((0 until 2).any { rule.onAllNodes(hasText("Ravi"))[it].isDisplayed() })

        rule.onNodeWithContentDescription(text(R.string.cd_navigate_back)).performClick()
        waitFor("Asha")
        assertEquals(0, count(text(R.string.home_overview_title)))

        rule.onNode(hasText("Asha") and hasClickAction()).performClick()
        waitFor(text(R.string.home_overview_title))
        assertEquals(0, count("Ravi"))
    }
}
