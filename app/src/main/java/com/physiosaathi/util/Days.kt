package com.physiosaathi.util

import java.time.LocalDate

/** Today as an "epoch day" number (how dates are stored in the database). */
fun todayEpochDay(): Long = LocalDate.now().toEpochDay()
