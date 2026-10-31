package com.physiosaathi.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class VisitCountdownTest {
    private val today = LocalDate.of(2026, 11, 1)

    @Test fun `no date means not set`() =
        assertEquals(VisitStatus.NotSet, visitStatus(today, null))

    @Test fun `same day is today`() =
        assertEquals(VisitStatus.Today, visitStatus(today, today))

    @Test fun `future date counts days`() =
        assertEquals(VisitStatus.InDays(10), visitStatus(today, LocalDate.of(2026, 11, 11)))

    @Test fun `counting works across month end`() =
        assertEquals(VisitStatus.InDays(1), visitStatus(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1)))

    @Test fun `past date is passed`() =
        assertEquals(VisitStatus.Passed, visitStatus(today, LocalDate.of(2026, 10, 1)))
}
