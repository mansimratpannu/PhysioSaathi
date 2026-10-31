package com.physiosaathi.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SmootherTest {
    @Test fun `averages the last values in the window`() {
        val s = Smoother(window = 3)
        assertEquals(10f, s.add(10f), 0.001f)
        assertEquals(15f, s.add(20f), 0.001f)
        assertEquals(20f, s.add(30f), 0.001f)
        assertEquals(30f, s.add(40f), 0.001f) // 10 has dropped out: (20+30+40)/3
    }

    @Test fun `removes a single spike mostly`() {
        val s = Smoother(window = 5)
        repeat(4) { s.add(170f) }
        val withSpike = s.add(120f) // one noisy frame
        assertEquals(160f, withSpike, 0.001f) // still far above a 140° target
    }

    @Test fun `reset forgets old values`() {
        val s = Smoother(window = 5)
        s.add(100f); s.add(100f)
        s.reset()
        assertEquals(50f, s.add(50f), 0.001f)
    }
}
