package com.physiosaathi.ui.components

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The bar along the bottom: the open tab is wide, and the ones that are only icons still have names. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PhysioTabBarTest {

    @get:Rule
    val compose = createComposeRule()

    private var current by mutableStateOf(BottomTab.HOME)
    private val opened = mutableListOf<String>()

    @Before
    fun show() = compose.setContent {
        PhysioTheme {
            PhysioTabBar(current) { route ->
                opened += route
                current = BottomTab.entries.first { it.route == route }
            }
        }
    }

    private fun tab(name: String) = compose.onNodeWithText(name)
    private fun width(name: String) = tab(name).getUnclippedBoundsInRoot().width

    @Test
    fun `every tab can be found by its name, open or not`() {
        tab("Home").assertIsSelected()
        listOf("Workout", "My plan", "Progress", "Settings").forEach { tab(it).assertIsNotSelected() }
    }

    @Test
    fun `the tab that is opened becomes the wide one`() {
        assertTrue(width("Home") > width("Progress") * 2)
        tab("Progress").performClick()
        assertEquals(listOf(Routes.HISTORY), opened)
        assertTrue(width("Progress") > width("Home") * 2)
    }

    @Test
    fun `the tab you are on does not open a second time`() {
        tab("Home").performClick()
        assertEquals(emptyList<String>(), opened)
    }
}
