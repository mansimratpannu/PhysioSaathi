package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelTest {

    @Test
    fun `nobody starts below the first level`() {
        assertEquals(Level.STARTING, Level.forAwards(0))
        assertEquals(1, Level.forAwards(0).number)
    }

    @Test
    fun `the first award is a level up`() {
        // The day somebody decides whether to open this again.
        assertEquals(Level.FINDING_FEET, Level.forAwards(1))
    }

    @Test
    fun `levels arrive at their thresholds and not before`() {
        assertEquals(Level.FINDING_FEET, Level.forAwards(2))
        assertEquals(Level.STEADY, Level.forAwards(3))
        assertEquals(Level.STEADY, Level.forAwards(4))
        assertEquals(Level.STRONG, Level.forAwards(5))
        assertEquals(Level.DEDICATED, Level.forAwards(7))
        assertEquals(Level.DEDICATED, Level.forAwards(10))
        assertEquals(Level.UNSTOPPABLE, Level.forAwards(11))
        assertEquals(Level.CHAMPION, Level.forAwards(16))
        assertEquals(Level.LEGEND, Level.forAwards(22))
    }

    @Test
    fun `every award earned is the top level`() {
        assertEquals(Level.LEGEND, Level.forAwards(Award.entries.size))
    }

    @Test
    fun `the top level is reachable, and is not past the number of awards there are`() {
        // A level nobody can ever reach would be a promise the app cannot keep.
        assertTrue(Level.LEGEND.awardsNeeded <= Award.entries.size)
    }

    @Test
    fun `more than every award is still the top level`() {
        // Should awards ever be added without the levels being revisited, this must not fall over.
        assertEquals(Level.LEGEND, Level.forAwards(99))
    }

    @Test
    fun `how many more it takes counts down`() {
        assertEquals(1, Level.awardsToNext(0))
        assertEquals(2, Level.awardsToNext(1))
        assertEquals(1, Level.awardsToNext(2))
        assertEquals(2, Level.awardsToNext(5))
    }

    @Test
    fun `there is nothing after the top`() {
        assertNull(Level.after(Award.entries.size))
        assertNull(Level.awardsToNext(Award.entries.size))
    }

    @Test
    fun `thresholds only ever go up`() {
        Level.entries.zipWithNext { a, b ->
            assertTrue("${a.name} to ${b.name} goes backwards", b.awardsNeeded > a.awardsNeeded)
        }
    }
}
