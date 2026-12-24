package com.physiosaathi.ui.medicines

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.ui.components.MedicineRow
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** How a medicine reads, to the patient ticking it and to the doctor who wrote it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DoseRowTest {

    @get:Rule
    val compose = createComposeRule()

    private fun slot(dose: String) =
        DoseSlot(MedicineEntity(id = 1, name = "Paracetamol", dose = dose, timesOfDay = listOf(480), startDay = 0), 480, taken = false)

    @Test
    fun `the amount is named, under the time, and a tap anywhere ticks it`() {
        var ticks = 0
        compose.setContent { PhysioTheme { DoseRow(slot("1")) { ticks++ } } }
        val time = compose.onNodeWithText("8:00", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val dose = compose.onNodeWithText("Total dose: 1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(dose.top >= time.bottom)
        compose.onNode(isToggleable()).assertIsOff().performClick()
        assertEquals(1, ticks)
    }

    @Test
    fun `with several times a day the amount is said to be for each`() {
        compose.setContent { PhysioTheme { MedicineRow("Paracetamol", "1", listOf(480, 1200)) } }
        compose.onNodeWithText("Total dose: 1 each time").assertIsDisplayed()
    }

    @Test
    fun `a medicine with no dose written says nothing about it`() {
        compose.setContent { PhysioTheme { Column { MedicineRow("Vitamin D", "", listOf(1260)) } } }
        compose.onNodeWithText("Vitamin D").assertIsDisplayed()
        compose.onNodeWithText("Total dose", substring = true).assertDoesNotExist()
    }
}
