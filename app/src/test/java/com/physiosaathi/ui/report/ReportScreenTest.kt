package com.physiosaathi.ui.report

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.domain.PeriodChoice
import com.physiosaathi.domain.ReportBuilder
import com.physiosaathi.domain.ReportPeriod
import com.physiosaathi.engine.Side
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.ui.theme.PhysioTheme
import com.physiosaathi.util.todayEpochDay
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** What the patient can read, choose and send on the report screen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ReportScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = todayEpochDay()
    private val from = today - 6
    private val squats = PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = from)
    private val done = SessionEntity(
        planExerciseId = 1, exerciseId = "mini_squat", side = Side.EITHER, day = today - 1, startedAtMillis = 0, durationMs = 60_000,
        targetReps = 10, reps = 10, repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = false, bestAngle = 121f,
    )
    private val events = mutableListOf<String>()

    private fun report(plan: List<PlanExerciseEntity>, sessions: List<SessionEntity>) = BuiltReport(
        ReportBuilder.build("Mansi", "", from, today, today, plan, sessions, emptyList(), emptyList(), 0),
        File("report.pdf"),
        listOf(Bitmap.createBitmap(10, 14, Bitmap.Config.ARGB_8888)),
    )

    private fun show(report: BuiltReport?, period: ReportPeriod = ReportPeriod.WEEK, error: Boolean = false, forDoctor: Boolean = false) = compose.setContent {
        PhysioTheme {
            ReportContent(
                ReportUiState("Mansi", today, ReportBuilder.periodChoices(today, null, emptyList()), period, from, today, report, error),
                onBack = { events += "back" },
                onChoose = { choice: PeriodChoice -> events += choice.period.name },
                onOther = { events += "other" },
                onDates = { _, _ -> events += "dates" },
                onTryAgain = { events += "again" },
                onShare = { events += "share" },
                forDoctor = forDoctor,
            )
        }
    }

    @Test
    fun `the figures are in words, and what was not measured is a dash`() {
        show(report(listOf(squats), listOf(done)))
        compose.onNodeWithText("Exercise sessions done").assertIsDisplayed()
        // Once for all exercises, once beside the squat.
        assertEquals(2, compose.onAllNodes(androidx.compose.ui.test.hasText("1 of 7")).fetchSemanticsNodes().size)
        compose.onNodeWithText("Average pain after exercise").performScrollTo()
        // No medicine, no pain score and no steps: three dashes and no zeros.
        assertEquals(3, compose.onAllNodes(androidx.compose.ui.test.hasText("–")).fetchSemanticsNodes().size)
        compose.onNodeWithText("Furthest you moved: 121°").assertExists()
    }

    @Test
    fun `every period is one tap`() {
        show(report(listOf(squats), listOf(done)))
        compose.onNodeWithText("Last 7 days").assertIsSelected()
        compose.onNodeWithText("Last 30 days").performClick()
        compose.onNodeWithText("Other dates").performClick()
        assertEquals(listOf("MONTH", "other"), events)
    }

    @Test
    fun `other dates shows a first and a last day to change`() {
        show(report(listOf(squats), listOf(done)), ReportPeriod.OTHER)
        compose.onNodeWithText("First day").assertIsDisplayed()
        compose.onNodeWithText("Last day").assertIsDisplayed()
    }

    @Test
    fun `the button sends the report`() {
        show(report(listOf(squats), listOf(done)))
        compose.onNodeWithText("Share report").assertIsEnabled().performClick()
        assertEquals(listOf("share"), events)
    }

    @Test
    fun `a plan nobody did can still be sent`() {
        show(report(listOf(squats), emptyList()))
        compose.onNodeWithText("Share report").assertIsEnabled()
    }

    @Test
    fun `with nothing planned or recorded there is nothing to send, and it says so`() {
        show(report(emptyList(), emptyList()))
        compose.onNodeWithText("Nothing was planned or recorded", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Share report").assertIsNotEnabled()
        compose.onNodeWithText("What your doctor gets").assertDoesNotExist()
    }

    @Test
    fun `while it is being made nothing can be sent`() {
        show(null)
        compose.onNodeWithText("Creating report…").assertIsDisplayed()
        compose.onNodeWithText("Share report").assertIsNotEnabled()
    }

    @Test
    fun `a failure can be tried again`() {
        show(null, error = true)
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("again"), events)
        compose.onNodeWithText("Share report").assertIsNotEnabled()
    }

    @Test
    fun `a doctor is told whose report it is and where the records end`() {
        val made = report(listOf(squats), listOf(done))
        val data = made.data.copy(savedAtMillis = 1_800_000_000_000)
        show(BuiltReport(data, made.file, made.pages), forDoctor = true)
        compose.onNodeWithText("Mansi: report").assertIsDisplayed()
        compose.onNodeWithText("From the records their phone saved on", substring = true).assertExists()
        // Nothing is said to them as if they were the patient.
        compose.onNodeWithText("Best angle: 121°").assertExists()
        compose.onNodeWithText("your doctor", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Share report").assertIsEnabled().performClick()
        assertEquals(listOf("share"), events)
    }

    @Test
    fun `the file is named after the patient, in any script and without unsafe letters`() {
        assertEquals("PhysioSaathi_Report_Harpreet_Kaur_2026-12-25.pdf", ReportFiles.fileName(" Harpreet  Kaur", 20_812))
        assertEquals("PhysioSaathi_Report_ਹਰਪ੍ਰੀਤ_2026-12-25.pdf", ReportFiles.fileName("ਹਰਪ੍ਰੀਤ", 20_812))
        assertEquals("PhysioSaathi_Report_a_b_2026-12-25.pdf", ReportFiles.fileName("../a/b", 20_812))
        assertEquals("PhysioSaathi_Report_2026-12-25.pdf", ReportFiles.fileName("", 20_812))
    }
}
