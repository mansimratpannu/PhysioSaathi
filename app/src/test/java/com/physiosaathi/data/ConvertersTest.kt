package com.physiosaathi.data

import com.physiosaathi.data.db.Converters
import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {
    private val c = Converters()

    @Test fun `int list round trip`() {
        assertEquals(listOf(480, 1200), c.textToIntList(c.intListToText(listOf(480, 1200))))
        assertEquals(emptyList<Int>(), c.textToIntList(c.intListToText(emptyList())))
    }

    @Test fun `warning counts round trip`() {
        val counts = mapOf("lean_forward" to 2, "knee_forward" to 1)
        assertEquals(counts, c.textToCounts(c.countsToText(counts)))
        assertEquals(emptyMap<String, Int>(), c.textToCounts(""))
    }

    @Test fun `broken text is ignored safely`() =
        assertEquals(mapOf("a" to 1), c.textToCounts("a=1;broken;b=x"))
}
