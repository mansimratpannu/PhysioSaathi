package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.util.todayEpochDay
import com.physiosaathi.engine.Side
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

/** A family member's two pages: today by name, and their own profile. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class FamilyScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = ScriptedCaregiverServer()
    private val today = todayEpochDay()

    private fun text(@StringRes id: Int, vararg args: Any) = context.getString(id, *args)
    private fun count(words: String, substring: Boolean = false) =
        rule.onAllNodes(hasText(words, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun waitFor(words: String) = rule.waitUntil(10_000) { count(words) > 0 }
    private fun button(@StringRes id: Int) = rule.onNode(hasText(text(id)) and hasClickAction())

    private fun records(name: String, atMillis: Long) = BackupJson.write(
        BackupSnapshot(
            planExercises = listOf(
                PlanExerciseEntity(id = 1, exerciseId = "heel_slide", side = Side.LEFT, sets = 2, repsPerSet = 10, timesPerDay = 1, startDay = today - 10),
                PlanExerciseEntity(id = 2, exerciseId = "calf_raise", side = Side.EITHER, sets = 3, repsPerSet = 10, timesPerDay = 2, startDay = today - 10),
                PlanExerciseEntity(id = 3, exerciseId = "step_jack", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 10),
            ),
            sessions = listOf("heel_slide" to Side.LEFT, "calf_raise" to Side.EITHER).mapIndexed { i, (id, side) ->
                SessionEntity(
                    id = i + 1L, planExerciseId = i + 1L, exerciseId = id, side = side, day = today, startedAtMillis = atMillis - 60_000,
                    durationMs = 50_000, targetReps = 10, reps = 10, repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = false,
                )
            },
            medicines = listOf(
                MedicineEntity(id = 4, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today - 10),
                MedicineEntity(id = 5, name = "Vitamin D", dose = "", timesOfDay = listOf(1260), startDay = today - 10),
            ),
            doseLogs = listOf(DoseLogEntity(id = 1, medicineId = 4, day = today, timeOfDay = 480, takenAtMillis = atMillis - 60_000)),
        ),
        BackupProfile(patientName = name, nextVisitEpochDay = null),
        updatedAtMillis = atMillis,
    )

    private fun open(vararg names: String, atMillis: Long = System.currentTimeMillis()) {
        server.session = "server-token"
        val patients = names.map { LinkedPatient("${it.lowercase()}@example.com", 1_000, atMillis) }
        server.patientsAnswer = ApiResult.Ok(patients)
        names.forEach { server.backupAnswers["${it.lowercase()}@example.com"] = ApiResult.Ok(records(it, atMillis)) }
        val settings = SettingsRepository(MemoryPreferences())
        runBlocking { settings.setCaregiverSession("daughter@example.com", "enc:server-token") }
        val repo = CaregiverRepository(
            settings = settings,
            cache = ScriptedCaregiverCache(),
            apiFactory = { server },
            encryptToken = { "enc:$it" },
            decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
        )
        val viewModel = CaregiverViewModel(repo, FakeGoogleAccounts(context), LinkRole.CAREGIVER)
        rule.setContent {
            PhysioTheme(animationsOn = false) { CaregiverScreen(onBack = null, viewModel = viewModel) }
        }
        waitFor(if (names.isEmpty()) text(R.string.caregiver_no_patients) else "Calcium")
        rule.waitForIdle()
    }

    @Test
    fun `each exercise and medicine of today is named once, with whether it was done`() {
        open("Mother")
        for (name in listOf(text(R.string.ex_heel_slide), text(R.string.ex_step_jack), "Calcium", "Vitamin D")) assertEquals(name, 1, count(name))
        assertEquals("the heel slide", 1, count(text(R.string.cd_done)))
        // The calf raise has been done once of twice, as have two of the four sessions and one of the two doses.
        assertEquals(2, count(text(R.string.caregiver_done_of, 1, 2)))
        assertEquals(1, count(text(R.string.caregiver_done_of, 2, 4)))
        assertEquals("Calcium", 1, count(text(R.string.caregiver_taken)))
        assertEquals("the step jack and the vitamin", 2, count(text(R.string.caregiver_not_yet)))
        assertEquals("a second list of the same names", 0, count(text(R.string.doctor_tab_plan)))
    }

    @Test
    fun `records from before today do not say that nothing was done today`() {
        open("Mother", atMillis = System.currentTimeMillis() - 30L * 60 * 60 * 1000)
        assertEquals(0, count(text(R.string.caregiver_not_yet)))
        assertTrue(count(text(R.string.caregiver_not_known)) > 0)
    }

    @Test
    fun `the profile has the name, the note, linking, logging out and deleting, and the figures have none of it`() {
        open("Mother")
        val onProfile = listOf(
            "Mother", "daughter@example.com", text(R.string.caregiver_link_another), text(R.string.auth_sign_out),
            text(R.string.backup_delete_account),
        )
        for (words in onProfile) assertEquals(words, 0, count(words))
        assertEquals(0, count(text(R.string.caregiver_read_only), substring = true))

        button(R.string.caregiver_profile).performClick()
        waitFor(text(R.string.auth_sign_out))
        for (words in onProfile) assertEquals(words, 1, count(words))
        assertEquals(1, count(text(R.string.caregiver_read_only), substring = true))
        assertEquals(0, count("Calcium"))

        button(R.string.family_title).performClick()
        waitFor("Calcium")
    }

    @Test
    fun `with two people the name is in the bar, and the profile is where to change`() {
        open("Mother", "Uncle")
        assertEquals(1, count("Mother"))
        button(R.string.caregiver_profile).performClick()
        waitFor("uncle@example.com")
        rule.onNode(hasText("uncle@example.com") and hasClickAction()).performClick()
        waitFor("Uncle")
        waitFor("Calcium")
        assertEquals(0, count("Mother"))
    }

    @Test
    fun `linking somebody from the profile shows them`() {
        open("Mother")
        openLinking()
        rule.onNode(hasSetTextAction()).performScrollTo().performTextInput("Type this invite code: ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23")
        button(R.string.caregiver_link_action).performScrollTo().performClick()
        waitFor("Calcium")
        assertTrue(server.calls.contains("redeem:ABCDEFGHJKLMNPQRSTUVWXYZ23"))
        assertEquals(1, count(text(R.string.caregiver_linked_ok, "mother@example.com")))
    }

    @Test
    fun `linking has a page of its own, and what was wrong with a code is not said outside it`() {
        open("Mother")
        openLinking()
        assertEquals("the profile is not under the box", 0, count(text(R.string.auth_sign_out)))
        rule.onNode(hasSetTextAction()).performTextInput("ABCD")
        button(R.string.caregiver_link_action).performClick()
        val problem = text(R.string.err_code_length, 26, 4)
        waitFor(problem)
        rule.onNode(hasContentDescription(text(R.string.cd_navigate_back)) and hasClickAction()).performClick()
        waitFor(text(R.string.auth_sign_out))
        assertEquals(0, count(problem))
        openLinking()
        assertEquals("the code is still in the box", 1, count("ABCD"))
        assertEquals(0, count(problem))
    }

    @Test
    fun `logging out asks first, and says what goes`() {
        open("Mother")
        button(R.string.caregiver_profile).performClick()
        waitFor(text(R.string.auth_sign_out))
        button(R.string.auth_sign_out).performClick()
        waitFor(text(R.string.caregiver_sign_out_title))
        assertEquals(1, count(text(R.string.caregiver_sign_out_detail)))
        button(R.string.action_cancel).performClick()
        rule.waitUntil(10_000) { count(text(R.string.caregiver_sign_out_title)) == 0 }
        assertEquals("still logged in", 1, count("daughter@example.com"))

        button(R.string.auth_sign_out).performClick()
        waitFor(text(R.string.caregiver_sign_out_title))
        rule.onNode(hasText(text(R.string.auth_sign_out)) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitFor(text(R.string.caregiver_intro))
    }

    @Test
    fun `with nobody linked the code can be typed on the first page, and not again on the profile`() {
        open()
        assertEquals(1, count(text(R.string.caregiver_link_action)))
        button(R.string.caregiver_profile).performClick()
        waitFor(text(R.string.auth_sign_out))
        assertEquals(0, count(text(R.string.caregiver_link_another)))
        assertEquals(0, count(text(R.string.caregiver_patients_title)))
    }

    private fun openLinking() {
        if (count(text(R.string.auth_sign_out)) == 0) button(R.string.caregiver_profile).performClick()
        waitFor(text(R.string.auth_sign_out))
        button(R.string.caregiver_link_another).performClick()
        waitFor(text(R.string.caregiver_link_action))
    }
}
