package com.physiosaathi.ui.session

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The page an exercise opens on: the camera is the only way to start it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ExerciseDetailScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val database = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private var started = 0

    @After
    fun tearDown() = database.close()

    private fun show(id: String) {
        val viewModel = ExerciseDetailViewModel(id, HistoryRepository(database), SettingsRepository(MemoryPreferences()))
        compose.setContent {
            PhysioTheme {
                ExerciseDetailScreen(
                    exerciseId = id, side = Side.EITHER, repsPerSet = 10, sets = 2, holdSeconds = null,
                    onStart = { started++ }, onBack = {}, viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun `a movement starts with the camera and nothing else`() {
        show("resistance_band_row")
        compose.onNodeWithText("Start with camera").assertIsDisplayed().performClick()
        assertEquals(1, started)
        compose.onNodeWithText("tapping", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a hold cannot be timed without the camera`() {
        show("plank_hold")
        compose.onNodeWithText("Start with camera").assertIsDisplayed()
        compose.onNodeWithText("without the camera", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an exercise written in by name can be read but not started`() {
        show("custom:Wall sit")
        compose.onNodeWithText("Wall sit").assertIsDisplayed()
        compose.onNodeWithText("Start with camera").assertDoesNotExist()
    }
}
