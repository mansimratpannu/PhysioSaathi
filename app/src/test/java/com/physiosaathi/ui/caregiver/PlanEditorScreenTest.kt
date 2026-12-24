package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.PhysioApp
import com.physiosaathi.R
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanExercise
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.ui.theme.PhysioTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The page itself, opened as the doctor opens it: what [PlanEditorViewModelTest] cannot see. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class PlanEditorScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val patient = LinkedPatient("mother@example.com", 1, null, LinkRole.DOCTOR, name = "Mother")

    private fun text(@StringRes id: Int, vararg args: Any) = context.getString(id, *args)

    private fun buttons(label: String) = rule.onAllNodes(hasText(label) and hasClickAction())

    /** With the real app behind it, because the page has to find the app by itself. */
    @Test
    @Config(application = PhysioApp::class)
    fun `it opens in the real app`() {
        rule.setContent { PhysioTheme { PlanEditorScreen(patient, onClose = {}, onSent = {}) } }
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.doctor_plan_title)).assertIsDisplayed()
        rule.onNodeWithText("Mother").assertIsDisplayed()
    }

    @Test
    fun `the hold time is there for a timed exercise only, moves five seconds at a time, and is sent`() {
        val server = ScriptedCaregiverServer()
        server.plans[patient.email] = StoredPlan(
            4, DoctorPlan(exercises = listOf(PlanExercise("mini_squat", Side.LEFT), PlanExercise("plank_hold"))),
        )
        val settings = SettingsRepository(MemoryPreferences())
        runBlocking { settings.setCaregiverSession("rao@example.com", "enc:server-token") }
        val repo = CaregiverRepository(
            settings = settings,
            cache = ScriptedCaregiverCache(),
            apiFactory = { server },
            encryptToken = { "enc:$it" },
            decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
        )
        val sent = mutableListOf<StoredPlan>()
        rule.setContent {
            PhysioTheme(animationsOn = false) {
                PlanEditorScreen(
                    patient, onClose = {}, onSent = { sent += it },
                    factory = viewModelFactory { initializer { PlanEditorViewModel(repo, patient) } },
                )
            }
        }
        val holdTime = text(R.string.plan_hold_seconds)
        val plank = text(R.string.ex_plank_hold)
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(plank)).fetchSemanticsNodes().isNotEmpty() }

        rule.onNodeWithText(text(R.string.ex_mini_squat)).performScrollTo().performClick()
        rule.onNodeWithText(holdTime).assertDoesNotExist()

        rule.onNodeWithText(plank).performScrollTo().performClick()
        rule.onNodeWithText(holdTime).performScrollTo().assertIsDisplayed()
        // An old plan has no time of its own: the doctor sees the ten seconds it means.
        rule.onNodeWithText(text(R.string.plan_item_hold, 10), substring = true).assertExists()
        repeat(2) { rule.onNodeWithContentDescription(text(R.string.cd_increase, holdTime)).performScrollTo().performClick() }
        rule.onNodeWithText(text(R.string.plan_item_hold, 20), substring = true).assertExists()

        buttons(text(R.string.doctor_plan_send))[0].performClick()
        buttons(text(R.string.doctor_plan_send))[1].performClick()
        rule.waitUntil(10_000) { sent.isNotEmpty() }
        assertEquals(listOf(null, 20), sent.single().plan!!.exercises.map { it.holdSeconds })
    }

    /**
     * The two dialogs with fields to type in are left out: a text field in a dialog, Google's own
     * included, never settles in these tests. What they do is in [PlanEditorViewModelTest].
     */
    @Test
    fun `a plan can be changed, looked over and sent`() {
        val server = ScriptedCaregiverServer()
        server.plans[patient.email] = StoredPlan(
            4,
            DoctorPlan(
                "Slowly",
                listOf(PlanExercise("mini_squat", Side.LEFT)),
                listOf(PlanMedicine("Calcium", "1 tablet", listOf(480))),
            ),
        )
        val settings = SettingsRepository(MemoryPreferences())
        runBlocking { settings.setCaregiverSession("rao@example.com", "enc:server-token") }
        val repo = CaregiverRepository(
            settings = settings,
            cache = ScriptedCaregiverCache(),
            apiFactory = { server },
            encryptToken = { "enc:$it" },
            decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
        )
        val sent = mutableListOf<StoredPlan>()
        rule.setContent {
            PhysioTheme(animationsOn = false) {
                PlanEditorScreen(
                    patient, onClose = {}, onSent = { sent += it },
                    factory = viewModelFactory { initializer { PlanEditorViewModel(repo, patient) } },
                )
            }
        }

        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Calcium")).fetchSemanticsNodes().isNotEmpty() }
        // Only the medicine offers it: the exercise is folded up until it is tapped.
        buttons(text(R.string.action_remove))[0].performScrollTo().performClick()
        buttons(text(R.string.doctor_plan_send))[0].performClick()

        rule.onNodeWithText(text(R.string.doctor_plan_confirm_title, "Mother")).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.plan_news_stopped, "Calcium")).assertIsDisplayed()
        assertTrue("not before the doctor says so", sent.isEmpty())
        buttons(text(R.string.doctor_plan_send))[1].performClick()

        rule.waitUntil(10_000) { sent.isNotEmpty() }
        val plan = sent.single().plan!!
        assertEquals(listOf("mini_squat"), plan.exercises.map { it.exerciseId })
        assertTrue(plan.medicines.isEmpty())
    }
}
