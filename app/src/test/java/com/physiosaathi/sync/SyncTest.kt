package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which way a backup should go.
 *
 * The case worth caring about is the last one: when both sides have moved, the app must not
 * choose. Choosing wrongly deletes somebody's exercise history and nobody finds out until they
 * go looking for a month that is no longer there.
 */
class SyncTest {

    @Test
    fun `with no backup in the cloud, the phone's copy goes up`() {
        assertEquals(
            SyncDecision.UPLOAD,
            Sync.decide(localChangedAt = 500, serverUpdatedAt = null, lastSyncedAt = null),
        )
    }

    @Test
    fun `a fresh phone takes what the cloud has`() {
        // Nothing recorded here: a new or reset phone restoring somebody's records.
        assertEquals(
            SyncDecision.DOWNLOAD,
            Sync.decide(localChangedAt = 0, serverUpdatedAt = 900, lastSyncedAt = null),
        )
    }

    @Test
    fun `work done on the phone since the last backup goes up`() {
        assertEquals(
            SyncDecision.UPLOAD,
            Sync.decide(localChangedAt = 1_500, serverUpdatedAt = 1_000, lastSyncedAt = 1_000),
        )
    }

    @Test
    fun `a backup made elsewhere since comes down`() {
        assertEquals(
            SyncDecision.DOWNLOAD,
            Sync.decide(localChangedAt = 800, serverUpdatedAt = 1_500, lastSyncedAt = 1_000),
        )
    }

    @Test
    fun `when neither has moved, nothing happens`() {
        assertEquals(
            SyncDecision.NOTHING_TO_DO,
            Sync.decide(localChangedAt = 1_000, serverUpdatedAt = 1_000, lastSyncedAt = 1_000),
        )
    }

    @Test
    fun `when both have moved, the patient is asked`() {
        assertEquals(
            SyncDecision.ASK_THE_PATIENT,
            Sync.decide(localChangedAt = 1_800, serverUpdatedAt = 1_500, lastSyncedAt = 1_000),
        )
    }

    @Test
    fun `a never-synced phone that already holds records asks rather than guessing`() {
        // Somebody who used the app for a month, then set up backup, and whose account
        // already has a backup from an older phone. Nobody can say which is the real one.
        assertEquals(
            SyncDecision.ASK_THE_PATIENT,
            Sync.decide(localChangedAt = 2_000, serverUpdatedAt = 1_000, lastSyncedAt = null),
        )
    }

    @Test
    fun `the phone being behind by a lot still only means download`() {
        // Never "upload and overwrite": a phone that has been off for a year has nothing
        // newer to contribute.
        assertEquals(
            SyncDecision.DOWNLOAD,
            Sync.decide(localChangedAt = 10, serverUpdatedAt = 9_999_999, lastSyncedAt = 10),
        )
    }
}
