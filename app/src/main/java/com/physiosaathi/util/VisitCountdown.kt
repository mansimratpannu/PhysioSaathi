package com.physiosaathi.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the Home screen should say about the next doctor visit. */
sealed interface VisitStatus {
    data object NotSet : VisitStatus
    data object Today : VisitStatus
    data object Passed : VisitStatus
    data class InDays(val days: Int) : VisitStatus
}

/** Pure function (no Android code), so it is easy to unit-test. */
fun visitStatus(today: LocalDate, nextVisit: LocalDate?): VisitStatus {
    if (nextVisit == null) return VisitStatus.NotSet
    val days = ChronoUnit.DAYS.between(today, nextVisit)
    return when {
        days == 0L -> VisitStatus.Today
        days < 0L -> VisitStatus.Passed
        else -> VisitStatus.InDays(days.toInt())
    }
}
