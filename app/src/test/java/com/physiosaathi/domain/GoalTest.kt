package com.physiosaathi.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalTest {

    @Test
    fun `only someone recovering is asked about an injury`() {
        assertTrue(Goal.RECOVER.asksAboutInjury)
        Goal.entries.filter { it != Goal.RECOVER }.forEach {
            assertFalse("$it should not be asked which knee hurts", it.asksAboutInjury)
        }
    }

    @Test
    fun `the camera is only asked for up front when the goal uses it`() {
        assertTrue(Goal.RECOVER.needsCamera)
        assertTrue(Goal.GET_STRONGER.needsCamera)
        // Someone losing weight lives on the walk screen; asking for the camera on day one
        // would collect a refusal for a feature they have not met.
        assertFalse(Goal.LOSE_WEIGHT.needsCamera)
        assertFalse(Goal.STAY_HEALTHY.needsCamera)
    }
}
