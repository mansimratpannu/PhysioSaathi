package com.physiosaathi.ui.home

import com.physiosaathi.domain.Level
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeUiStateLevelTest {

    @Test
    fun `before anything is loaded the bar shows level 1`() {
        assertEquals(Level.STARTING, HomeUiState().level)
    }

    @Test
    fun `the level follows the awards earned`() {
        assertEquals(Level.FINDING_FEET, HomeUiState(awardsEarned = 1).level)
        assertEquals(Level.STEADY, HomeUiState(awardsEarned = 3).level)
        assertEquals(Level.UNSTOPPABLE, HomeUiState(awardsEarned = 9).level)
    }
}
