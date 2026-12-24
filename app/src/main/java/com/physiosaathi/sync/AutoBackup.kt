package com.physiosaathi.sync

/**
 * The rules for saving to the cloud without being asked, kept pure so they can be tested
 * without a phone.
 *
 * Changes are saved a few seconds after they are made (see PhysioApp). The alarm these
 * times are for is the safety net: about once a day it picks up whatever a phone with no
 * signal could not send at the time. The switch in Settings turns both off.
 */
object AutoBackup {

    /**
     * How often the alarm fires. The cloud sign-in persists, so this is simply
     * "about once a day" -- 20 hours keeps it drifting earlier rather than later,
     * which is what the person reading Settings expects from "every day".
     */
    const val INTERVAL_MILLIS: Long = 20L * 60 * 60 * 1000

    /** Whether an automatic backup may run right now. */
    fun shouldRun(enabled: Boolean, backupAllowed: Boolean, signedIn: Boolean): Boolean =
        enabled && backupAllowed && signedIn

    /** When to set the next alarm for, given when the last attempt finished. */
    fun nextRunAt(lastAttemptAtMillis: Long?): Long =
        (lastAttemptAtMillis ?: 0L) + INTERVAL_MILLIS

    /** Delay from [nowMillis] until the next run; never negative, never more than one interval. */
    fun delayMillis(nowMillis: Long, lastAttemptAtMillis: Long?): Long {
        if (lastAttemptAtMillis == null) return INTERVAL_MILLIS
        return (nextRunAt(lastAttemptAtMillis) - nowMillis).coerceIn(0L, INTERVAL_MILLIS)
    }

    /** True when an automatic outcome counts as success for the Settings status line. */
    fun isSuccess(outcome: SyncOutcome): Boolean = when (outcome) {
        is SyncOutcome.UploadedAt, SyncOutcome.AlreadyUpToDate, SyncOutcome.Restored -> true
        else -> false
    }
}
