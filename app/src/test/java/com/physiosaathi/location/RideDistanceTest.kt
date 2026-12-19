package com.physiosaathi.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules that stop GPS noise from becoming distance a patient did not travel.
 *
 * These matter more than the arithmetic. An app that quietly inflates somebody's ride is
 * worse than one that admits it cannot measure, which is what the app did before GPS.
 */
class RideDistanceTest {

    private var clock = 0L
    private fun tick(): Long {
        clock += 1000
        return clock
    }

    private fun fix(lat: Double, lon: Double, acc: Float = 5f) =
        Fix(lat, lon, acc, atMillis = tick())

    private val start = 31.6340
    private val east = 74.8723

    @Test
    fun `a known distance comes out right`() {
        // 0.01 degrees of latitude is about 1.11 km anywhere on Earth.
        val d = RideDistance.metresBetween(
            Fix(start, east, 5f, 0), Fix(start + 0.01, east, 5f, 1000),
        )
        assertEquals(1112f, d, 5f)
    }

    @Test
    fun `distance is the same in both directions`() {
        val a = Fix(start, east, 5f, 0)
        val b = Fix(start + 0.02, east + 0.02, 5f, 1000)
        assertEquals(RideDistance.metresBetween(a, b), RideDistance.metresBetween(b, a), 0.01f)
    }

    @Test
    fun `a tally starts at nothing`() {
        val t = RideTally()
        assertEquals(0f, t.metres, 0.01f)
        assertFalse(t.hasFix)
    }

    @Test
    fun `the first fix is a starting point, not distance`() {
        val t = RideTally()
        assertFalse(t.add(fix(start, east)))
        assertEquals(0f, t.metres, 0.01f)
        assertTrue(t.hasFix)
    }

    @Test
    fun `a phone sitting still records nothing`() {
        val t = RideTally()
        t.add(fix(start, east))
        repeat(50) { t.add(fix(start + it % 2 * 0.00002, east, 5f)) }
        assertEquals("drift must not become distance", 0f, t.metres, 0.01f)
    }

    @Test
    fun `an imprecise fix is thrown away`() {
        val t = RideTally()
        t.add(fix(start, east, acc = 5f))
        assertFalse(t.add(fix(start + 0.01, east, acc = 80f)))
        assertEquals(0f, t.metres, 0.01f)
        assertEquals(1, t.rejected)
    }

    @Test
    fun `a teleport is refused`() {
        val t = RideTally()
        t.add(fix(start, east))
        assertFalse(t.add(fix(start + 0.5, east)))
        assertEquals(0f, t.metres, 0.01f)
        assertEquals(1, t.rejected)
    }

    @Test
    fun `an ordinary ride adds up`() {
        val t = RideTally()
        t.add(fix(start, east))
        repeat(10) { t.add(fix(start + (it + 1) * 0.001, east)) }
        assertEquals(1112f, t.metres, 20f)
    }

    @Test
    fun `one bad fix does not poison the rest of the ride`() {
        val t = RideTally()
        t.add(fix(start, east))
        t.add(fix(start + 0.001, east))
        t.add(fix(start + 0.0015, east, 90f))
        t.add(fix(start + 0.002, east))
        assertEquals(222f, t.metres, 20f)
        assertEquals(1, t.rejected)
    }

    @Test
    fun `reset clears everything`() {
        val t = RideTally()
        t.add(fix(start, east))
        t.add(fix(start + 0.001, east))
        t.reset()
        assertEquals(0f, t.metres, 0.01f)
        assertFalse(t.hasFix)
        assertEquals(0, t.rejected)
    }

    @Test
    fun `a negative accuracy is not trusted`() {
        // Some devices report -1 when they do not know. That is not precision.
        assertFalse(RideDistance.isUsable(Fix(start, east, -1f, 0)))
    }
}
