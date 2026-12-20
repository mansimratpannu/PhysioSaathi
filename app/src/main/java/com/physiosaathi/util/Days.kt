package com.physiosaathi.util

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Today as an "epoch day" number (how dates are stored in the database). */
fun todayEpochDay(): Long = LocalDate.now().toEpochDay()

/** Milliseconds from [now] until just after the next midnight. */
fun millisUntilTomorrow(now: LocalDateTime = LocalDateTime.now()): Long =
    Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMillis() + 1_000L

/**
 * Today, and then tomorrow when midnight passes.
 *
 * Screens that show "today" used to read the date once when they were created, so an app
 * left open overnight kept showing yesterday's plan, doses and streak until it was
 * reopened. Collecting this instead rolls the screen over at midnight on its own.
 */
fun todayFlow(): Flow<Long> = flow {
    while (true) {
        emit(todayEpochDay())
        delay(millisUntilTomorrow())
    }
}
