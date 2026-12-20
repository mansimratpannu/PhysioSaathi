package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupTest {

    @Test
    fun `runs only with a connection and a stored token`() {
        assertTrue(AutoBackup.shouldRun(true, true, "https://backup.example.com", true))
        assertFalse(AutoBackup.shouldRun(false, true, "https://backup.example.com", true))
        assertFalse(AutoBackup.shouldRun(true, false, "https://backup.example.com", true))
        assertFalse(AutoBackup.shouldRun(true, true, "", true))
        assertFalse(AutoBackup.shouldRun(true, true, "https://backup.example.com", false))
    }

    @Test
    fun `interval stays inside the 24 hour token life`() {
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
    fun `restore is offered only when a backup exists and not twice for the same one`() {
        assertTrue(AutoBackup.shouldPromptRestore(2_000, null))
        assertFalse(AutoBackup.shouldPromptRestore(null, null))
        assertFalse(AutoBackup.shouldPromptRestore(2_000, 2_000))
        assertTrue(AutoBackup.shouldPromptRestore(3_000, 2_000))
    }

    @Test
    fun `only uploaded and up-to-date count as automatic success`() {
        assertTrue(AutoBackup.isSuccess(SyncOutcome.UploadedAt(1)))
        assertTrue(AutoBackup.isSuccess(SyncOutcome.AlreadyUpToDate))
        assertFalse(AutoBackup.isSuccess(SyncOutcome.BothChanged(2, 1)))
        assertFalse(AutoBackup.isSuccess(SyncOutcome.Failed(SyncErrorKind.OFFLINE)))
        assertFalse(AutoBackup.isSuccess(SyncOutcome.NotAllowed))
    }
}
