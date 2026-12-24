package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupJson
import com.physiosaathi.sync.BackupProfile
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.ShareId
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
import java.text.DateFormat
import java.util.Date

/** A doctor with two patients: a list first, then one patient at a time under their own name. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class DoctorPatientsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = ScriptedCaregiverServer()
    private var signedOut = 0
    private val reports = mutableListOf<String>()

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
                CaregiverScreen(onBack = null, entryRole = LinkRole.DOCTOR, onSignedOut = { signedOut++ }, onOpenReport = { reports += it }, viewModel = viewModel)
            }
        }
    }

    @Test
    fun `searching by email shows the patient's ID and email before anything is sent`() {
        show()
        waitFor(text(R.string.doctor_add_patient))
        rule.onNode(hasText(text(R.string.doctor_add_patient)) and hasClickAction()).performScrollTo().performClick()
        waitFor(text(R.string.doctor_find_action))
        rule.onNode(hasSetTextAction() and hasText(text(R.string.doctor_find_label))).performTextInput("mansi@example.com")
        rule.onNode(hasText(text(R.string.doctor_find_action)) and hasClickAction()).performClick()

        waitFor(text(R.string.doctor_found_title))
        assertEquals(1, count(ShareId.EXAMPLE))
        assertEquals("in the box and on the card", 2, count("mansi@example.com"))
        assertTrue(server.calls.none { it.startsWith("sendRequest") })

        rule.onNode(hasText(text(R.string.doctor_request_send)) and hasClickAction()).performScrollTo().performClick()
        waitFor(context.getString(R.string.doctor_request_sent, "mansi@example.com"))
        assertTrue(server.calls.contains("sendRequest:${ShareId.EXAMPLE}:mansi@example.com"))
    }

    @Test
    fun `the account is on the profile and not under the patients`() {
        patient("mother@example.com", "Asha", "PT-2222-2222")
        server.shareIdAnswer = ApiResult.Ok("DR-2222-2222")
        show()
        waitFor("Asha")
        val account = listOf("rao@example.com", context.getString(R.string.doctor_your_id, "DR-2222-2222"), text(R.string.auth_sign_out), text(R.string.backup_delete_account))
        for (words in account) assertEquals(words, 0, count(words))

        profile().performClick()
        waitFor(text(R.string.auth_sign_out))
        for (words in account) assertEquals(words, 1, count(words))
        assertEquals(0, count("Asha"))

        rule.onNode(hasText(text(R.string.doctor_tab_patients)) and hasClickAction()).performClick()
        waitFor("Asha")
        // The bar is for these two pages. A patient's own page has the plan's button there.
        rule.onNode(hasText("Asha") and hasClickAction()).performClick()
        waitFor(text(R.string.home_overview_title))
        assertEquals(0, count(text(R.string.caregiver_profile)))
    }

    @Test
    fun `logging out asks first`() {
        show()
        waitFor(text(R.string.caregiver_profile))
        profile().performClick()
        waitFor(text(R.string.auth_sign_out))
        rule.onNode(hasText(text(R.string.auth_sign_out)) and hasClickAction()).performClick()
        waitFor(text(R.string.caregiver_sign_out_title))
        assertEquals(0, signedOut)
        rule.onNode(hasText(text(R.string.auth_sign_out)) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(10_000) { signedOut > 0 }
    }

    private fun profile() = rule.onNode(hasText(text(R.string.caregiver_profile)) and hasClickAction())

    @Test
    fun `the health overview is behind the patient's name`() {
        patient("mother@example.com", "Asha", "PT-2222-2222")
        patient("father@example.com", "Ravi", "PT-3333-3333")
        show()

        waitFor("Ravi")
        assertEquals("no figures on the list", 0, count(text(R.string.home_overview_title)))

        rule.onNode(hasText("Ravi") and hasClickAction()).performClick()
        waitFor(text(R.string.home_overview_title))
        // Once, in the bar, which does not scroll: it is still there beside the last card.
        assertEquals(1, count("Ravi"))
        assertEquals(0, count("Asha"))
        rule.onNode(hasText(text(R.string.doctor_sessions_30d))).performScrollTo()
        rule.onNode(hasText("Ravi")).assertIsDisplayed()

        rule.onNodeWithContentDescription(text(R.string.cd_navigate_back)).performClick()
        waitFor("Asha")
        assertEquals(0, count(text(R.string.home_overview_title)))

        rule.onNode(hasText("Asha") and hasClickAction()).performClick()
        waitFor(text(R.string.home_overview_title))
        assertEquals(0, count("Ravi"))
    }

    @Test
    fun `the doctor can open the report about the patient on screen`() {
        patient("mother@example.com", "Asha", "PT-2222-2222")
        patient("father@example.com", "Ravi", "PT-3333-3333")
        show()
        waitFor("Ravi")
        assertEquals("not on the list, where it would be nobody's", 0, count(text(R.string.doctor_report)))
        rule.onNode(hasText("Ravi") and hasClickAction()).performClick()
        waitFor(text(R.string.doctor_report))
        rule.onNode(hasText(text(R.string.doctor_report)) and hasClickAction()).performClick()
        assertEquals(listOf("father@example.com"), reports)
    }

    @Test
    fun `a patient's page says when it was updated and when the plan was sent, and no more`() {
        val at = 1_800_000_000_000
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.resources.configuration.locales[0])
            .format(Date(at))
        patient("mother@example.com", "Asha", "PT-2222-2222")
        patient("father@example.com", "Ravi", "PT-3333-3333")
        server.plans["mother@example.com"] = StoredPlan(2, DoctorPlan(note = "x"), updatedAtMillis = at, receivedRev = 2)
        server.plans["father@example.com"] = StoredPlan(2, DoctorPlan(note = "x"), updatedAtMillis = at, receivedRev = 1)
        show()

        waitFor("Asha")
        rule.onNode(hasText("Asha") and hasClickAction()).performClick()
        waitFor("Last updated: $date")
        rule.onNode(hasText(text(R.string.doctor_tab_plan)) and hasClickAction()).performClick()
        waitFor("Sent $date")

        // One that has not arrived is still said to be on its way.
        rule.onNodeWithContentDescription(text(R.string.cd_navigate_back)).performClick()
        waitFor("Ravi")
        rule.onNode(hasText("Ravi") and hasClickAction()).performClick()
        waitFor("Last updated: $date")
        rule.onNode(hasText(text(R.string.doctor_tab_plan)) and hasClickAction()).performClick()
        waitFor(context.getString(R.string.doctor_plan_on_its_way, date))
    }
}
