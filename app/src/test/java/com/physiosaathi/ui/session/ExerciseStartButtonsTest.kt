package com.physiosaathi.ui.session

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** How an exercise can be started: with the camera whenever it can follow the exercise. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ExerciseStartButtonsTest {

    @get:Rule
    val compose = createComposeRule()

    private val started = mutableListOf<String>()

    private fun show(id: String) = compose.setContent {
        PhysioTheme { StartActions(Exercises.byId(id)) { started += it } }
    }

    @Test
    fun `the band row starts with the camera, or by tapping`() {
        show("resistance_band_row")
        compose.onNodeWithText("Start with camera").assertIsDisplayed().performClick()
        compose.onNodeWithText("Count by tapping instead").performClick()
        assertEquals(listOf("CAMERA", "TAP"), started)
    }

    @Test
    fun `a hold starts with the camera, or with the timer alone`() {
        show("plank_hold")
        compose.onNodeWithText("Start with camera").assertIsDisplayed().performClick()
        compose.onNodeWithText("Use the timer without the camera").performClick()
        assertEquals(listOf("CAMERA", "TAP"), started)
    }

    @Test
    fun `an exercise that is no longer offered can still be done by tapping`() {
        show("side_stepping")
        compose.onNodeWithText("Start with camera").assertDoesNotExist()
        compose.onNodeWithText("Count by tapping instead").assertIsDisplayed().performClick()
        assertEquals(listOf("TAP"), started)
    }
}
