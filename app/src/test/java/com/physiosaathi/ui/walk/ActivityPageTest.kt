package com.physiosaathi.ui.walk

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.Gait
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.domain.Walking
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Each activity in Workout has a page of its own, with only what that activity has. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ActivityPageTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()
    private var activity by mutableStateOf(ActivityType.WALK)
    private var ui by mutableStateOf(WalkUiState())
    private var starts = 0

    private fun show() = compose.setContent {
        PhysioTheme {
            ActivityPage(
                activity, ui, onBack = {}, onStart = { starts++ }, onStop = {}, onAgain = {}, onDelete = {}, onAllowSteps = {},
            )
        }
    }

    private fun entity(id: Long, type: ActivityType, minutes: Int) = WalkEntity(
        id = id, day = 0, startedAtMillis = 0, durationMs = minutes * 60_000L, steps = 0, metres = 0, kilocalories = null, activity = type,
        gait = Gait.WALK, strideCm = 70f, strideSource = StrideSource.AVERAGE,
    )

    @Test
    fun `every activity opens under its own name`() {
        show()
        for (type in ActivityType.entries) {
            activity = type
            compose.onNodeWithText(context.getString(activityLabel(type))).assertIsDisplayed()
            compose.onNodeWithText("Ready when you are").assertIsDisplayed()
        }
        compose.onNodeWithText("Start").performClick()
        assertEquals(1, starts)
    }

    @Test
    fun `steps are only on the pages of what the phone can count`() {
        show()
        for (type in ActivityType.entries) {
            activity = type
            val steps = compose.onNodeWithText("steps")
            if (type.countsSteps) steps.assertExists() else steps.assertDoesNotExist()
        }
    }

    @Test
    fun `meditation is only the clock`() {
        activity = ActivityType.MEDITATE
        ui = WalkUiState(
            state = WalkState.TRACKING, activity = ActivityType.MEDITATE,
            result = Walking.summarise(steps = 0, durationMs = 300_000, heightCm = null, weightKg = 70f, activity = ActivityType.MEDITATE),
        )
        show()
        compose.onNodeWithText("5:00").assertIsDisplayed()
        for (label in listOf("Distance", "Calories", "Pace")) compose.onNodeWithText(label).assertDoesNotExist()
    }

    @Test
    fun `a ride with no distance shows a dash, not zero metres`() {
        activity = ActivityType.CYCLE
        show()
        compose.onNodeWithText("Distance").assertIsDisplayed()
        compose.onNodeWithText("\u2013").assertIsDisplayed()
        compose.onNodeWithText("Pace").assertDoesNotExist()
    }

    @Test
    fun `too short says how long is long enough`() {
        activity = ActivityType.MEDITATE
        ui = WalkUiState(state = WalkState.FINISHED, saved = false)
        show()
        compose.onNodeWithText("at least one minute", substring = true).assertExists()
        activity = ActivityType.WALK
        compose.onNodeWithText("at least 10 steps", substring = true).assertExists()
    }

    @Test
    fun `only today's entries of the same activity are listed`() {
        activity = ActivityType.MEDITATE
        ui = WalkUiState(todayWalks = listOf(entity(1, ActivityType.CYCLE, 20), entity(2, ActivityType.MEDITATE, 7)))
        show()
        compose.onNodeWithText("Went for 7:00").assertExists()
        compose.onNodeWithText("Went for 20:00").assertDoesNotExist()
    }
}
