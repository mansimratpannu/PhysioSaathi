package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarBadgesTest {

    @Test
    fun `a streak of zero is still shown, as 0`() {
        // The patient asked to always see the count beside the bell, not an empty corner.
        assertEquals(0, BarBadges.streakNumber(0))
    }

    @Test
    fun `the streak number is the number of days`() {
        assertEquals(1, BarBadges.streakNumber(1))
        assertEquals(42, BarBadges.streakNumber(42))
        assertEquals(99, BarBadges.streakNumber(99))
    }

    @Test
    fun `past 99 the flame says 99+ instead of a number`() {
        assertNull(BarBadges.streakNumber(100))
        assertNull(BarBadges.streakNumber(365))
    }

    @Test
    fun `a negative streak can never be shown`() {
        assertEquals(0, BarBadges.streakNumber(-3))
    }

    @Test
    fun `the badge level matches the level card for every award count`() {
        // The badge in the bar and the card on the details screen must never disagree.
        (0..Award.entries.size + 2).forEach { earned ->
            assertEquals(Level.forAwards(earned), BarBadges.level(earned))
        }
    }

    @Test
    fun `nobody is shown below level 1`() {
        assertEquals(1, BarBadges.level(0).number)
        assertEquals(1, BarBadges.level(-1).number)
    }
}
