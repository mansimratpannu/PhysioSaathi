package com.physiosaathi.domain

import com.physiosaathi.engine.Effort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExercisingTest {

    @Test
    fun `no weight means no guess`() {
        // The formula needs body weight. Without it the app says nothing rather than
        // picking an average person's figure and presenting it as this patient's.
        assertEquals(0, Exercising.kilocalories(Effort.STRENGTHENING, null, 600_000L))
        assertEquals(0, Exercising.kilocalories(Effort.STRENGTHENING, 0f, 600_000L))
    }

    @Test
    fun `an hour of strengthening at seventy kilos`() {
        assertEquals((3.5f * 70f).toInt(), Exercising.kilocalories(Effort.STRENGTHENING, 70f, 3_600_000L))
    }

    @Test
    fun `gentle range work burns less than strengthening over the same time`() {
        val gentle = Exercising.kilocalories(Effort.GENTLE_RANGE, 70f, 1_800_000L)
        val strong = Exercising.kilocalories(Effort.STRENGTHENING, 70f, 1_800_000L)
        assertTrue("gentle work must not out-earn strengthening", gentle < strong)
    }

    @Test
    fun `a session that has not started yet is zero`() {
        assertEquals(0, Exercising.kilocalories(Effort.STRENGTHENING, 70f, 0L))
        assertEquals(0, Exercising.kilocalories(Effort.STRENGTHENING, 70f, -5L))
    }
}
