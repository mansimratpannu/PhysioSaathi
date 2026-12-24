package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupTest {

    @Test
    fun `runs only when it is on, allowed, and somebody is signed in`() {
        assertTrue(AutoBackup.shouldRun(enabled = true, backupAllowed = true, signedIn = true))
        assertFalse(AutoBackup.shouldRun(enabled = false, backupAllowed = true, signedIn = true))
        assertFalse(AutoBackup.shouldRun(enabled = true, backupAllowed = false, signedIn = true))
        assertFalse(AutoBackup.shouldRun(enabled = true, backupAllowed = true, signedIn = false))
    }

    @Test
    fun `interval is about once a day`() {
        assertTrue(AutoBackup.INTERVAL_MILLIS < 24L * 60 * 60 * 1000)
    }

    @Test
    fun `delay is one interval with no history and counts down after an attempt`() {
        assertEquals(AutoBackup.INTERVAL_MILLIS, AutoBackup.delayMillis(1_000, null))
        val last = 10_000L
        assertEquals(
            AutoBackup.INTERVAL_MILLIS - 5_000,
            AutoBackup.delayMillis(last + 5_000, last),
        )
        // Long overdue (phone off for a week): run now, not in the past.
        assertEquals(0L, AutoBackup.delayMillis(last + AutoBackup.INTERVAL_MILLIS * 7, last))
    }

    @Test
    fun `sent, fetched and up-to-date count as automatic success`() {
        assertTrue(AutoBackup.isSuccess(SyncOutcome.UploadedAt(1)))
        assertTrue(AutoBackup.isSuccess(SyncOutcome.AlreadyUpToDate))
        assertTrue(AutoBackup.isSuccess(SyncOutcome.Restored))
        assertFalse(AutoBackup.isSuccess(SyncOutcome.BothChanged(2, 1)))
        assertFalse(AutoBackup.isSuccess(SyncOutcome.Failed(SyncErrorKind.OFFLINE)))
        assertFalse(AutoBackup.isSuccess(SyncOutcome.NotAllowed))
    }
}
