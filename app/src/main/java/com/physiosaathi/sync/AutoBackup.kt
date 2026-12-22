package com.physiosaathi.sync

/**
 * The rules for automatic daily backup, kept pure so they can be tested without a phone.
 *
 * Automatic backup only ever runs when a backup connection already exists: the
 * patient connected cloud backup themselves (password or Google) at least once.
 * It is on by default once that connection exists, and the switch in Settings
 * turns it off -- which also forgets the stored session marker.
 */
object AutoBackup {

    /**
     * How often the alarm fires. The cloud sign-in persists, so this is simply
     * "about once a day" -- 20 hours keeps it drifting earlier rather than later,
     * which is what the person reading Settings expects from "every day".
     */
    const val INTERVAL_MILLIS: Long = 20L * 60 * 60 * 1000

    /** Whether an automatic backup may run right now. */
    fun shouldRun(
        enabled: Boolean,
        backupAllowed: Boolean,
        cloudConnected: Boolean,
        hasStoredToken: Boolean,
    ): Boolean = enabled && backupAllowed && cloudConnected && hasStoredToken

    /** When to set the next alarm for, given when the last attempt finished. */
    fun nextRunAt(lastAttemptAtMillis: Long?): Long =
        (lastAttemptAtMillis ?: 0L) + INTERVAL_MILLIS

    /** Delay from [nowMillis] until the next run; never negative, never more than one interval. */
    fun delayMillis(nowMillis: Long, lastAttemptAtMillis: Long?): Long {
        if (lastAttemptAtMillis == null) return INTERVAL_MILLIS
        return (nextRunAt(lastAttemptAtMillis) - nowMillis).coerceIn(0L, INTERVAL_MILLIS)
    }

    /**
     * Whether to offer bringing a cloud backup down onto this phone.
     *
     * Only when a backup actually exists, and never silently: the caller shows the
     * prompt and the patient chooses. [localDataExists] does not suppress the prompt,
     * it changes its wording -- restoring replaces what is on the phone, and that has
     * to be said out loud when there is something to lose.
     */
    fun shouldPromptRestore(backupUpdatedAtMillis: Long?, alreadyPromptedForMillis: Long?): Boolean =
        backupUpdatedAtMillis != null && backupUpdatedAtMillis != alreadyPromptedForMillis

    /** True when an automatic outcome counts as success for the Settings status line. */
    fun isSuccess(outcome: SyncOutcome): Boolean = when (outcome) {
        is SyncOutcome.UploadedAt, SyncOutcome.AlreadyUpToDate -> true
        else -> false
    }
}
