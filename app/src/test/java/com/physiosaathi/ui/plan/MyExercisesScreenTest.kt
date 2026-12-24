package com.physiosaathi.ui.plan

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Workout, Exercises: what the patient was given to do, without the rest of the plan. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MyExercisesScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableListOf<Long>()
    private var backs = 0
    private val fromDoctor = StoredPlan(1, DoctorPlan("Go slowly"), doctorName = "Dr Rao")
    private val squat = PlanExerciseEntity(id = 7, exerciseId = "mini_squat", side = Side.EITHER, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = 0)
    private val calcium = MedicineEntity(name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = 0)

    private fun show(state: PlanUiState) = compose.setContent {
        PhysioTheme { MyExercises(state, onBack = { backs++ }, onOpenExercise = { opened += it.id }) }
    }

    @Test
    fun `only the exercises are there, and one opens when tapped`() {
        show(PlanUiState(loading = false, fromDoctor = fromDoctor, exercises = listOf(squat), medicines = listOf(calcium)))
        compose.onNodeWithText("Calcium").assertDoesNotExist()
        compose.onNodeWithText("Go slowly").assertDoesNotExist()
        compose.onNodeWithText("Mini squat").assertIsDisplayed().performClick()
        assertEquals(listOf(7L), opened)
        compose.onNodeWithContentDescription("Go back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `while the plan is being read it does not say there is none`() {
        show(PlanUiState(loading = true))
        compose.onNodeWithText("Loading", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Your doctor has not sent a plan yet", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a plan with no exercises says so`() {
        show(PlanUiState(loading = false, fromDoctor = fromDoctor, medicines = listOf(calcium)))
        compose.onNodeWithText("No exercises from your doctor yet.").assertIsDisplayed()
    }

    @Test
    fun `without a doctor's plan it says how to get one`() {
        show(PlanUiState(loading = false, shareId = "ABCD-2345"))
        compose.onNodeWithText("Your doctor has not sent a plan yet", substring = true).assertIsDisplayed()
    }
}
