package com.physiosaathi.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who is shown how far their joints move.
 *
 * Worth a test rather than a glance, because getting it wrong in one direction hides the most
 * important chart in the app from the patient it was built for.
 */
class GoalChartsTest {

    @Test
    fun `somebody recovering sees their joint range`() {
        assertTrue(Goal.RECOVER.showsJointRange)
    }

    @Test
    fun `somebody managing a condition sees it too`() {
        // Arthritis is precisely a question about what a joint will still do.
        assertTrue(Goal.MANAGE_CONDITION.showsJointRange)
    }

    @Test
    fun `healthy goals do not see it`() {
        assertFalse(Goal.LOSE_WEIGHT.showsJointRange)
        assertFalse(Goal.GET_STRONGER.showsJointRange)
        assertFalse(Goal.STAY_HEALTHY.showsJointRange)
    }

    @Test
    fun `it matches the goals that are asked about standing`() {
        // Not a coincidence worth drifting: both are the question "is something wrong with
        // how this body moves right now".
        Goal.entries.forEach {
            assertTrue("$it disagrees", it.showsJointRange == it.asksAboutStanding)
        }
    }
}
