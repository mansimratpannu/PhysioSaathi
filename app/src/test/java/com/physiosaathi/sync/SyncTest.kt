package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which way a backup should go, and which addresses may receive one.
 *
 * The case worth caring about is the last one: when both sides have moved, the app must not
 * choose. Choosing wrongly deletes somebody's exercise history and nobody finds out until they
 * go looking for a month that is no longer there.
 */
class SyncTest {

    @Test
    fun `with no backup on the server, the phone's copy goes up`() {
        assertEquals(
            SyncDecision.UPLOAD,
            Sync.decide(localChangedAt = 500, serverUpdatedAt = null, lastSyncedAt = null),
        )
    }

    @Test
    fun `a fresh phone takes what the server has`() {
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

    // ----- where a backup may be sent -------------------------------------------------------

    @Test
    fun `https is required`() {
        assertTrue(Sync.isAddressSafe("https://backup.example.com"))
        assertTrue(Sync.isAddressSafe("  HTTPS://Backup.Example.com/  "))
    }

    @Test
    fun `plain http is refused outright`() {
        // Not warned about: a warning tapped past once sends a medical history across a
        // village wi-fi in the clear, and there is no taking it back.
        assertFalse(Sync.isAddressSafe("http://backup.example.com"))
        assertFalse(Sync.isAddressSafe("http://203.0.113.9"))
    }

    @Test
    fun `a development machine is allowed, because it never leaves the desk`() {
        assertTrue(Sync.isAddressSafe("http://localhost:8000"))
        assertTrue(Sync.isAddressSafe("http://127.0.0.1:8000"))
        assertTrue(Sync.isAddressSafe("http://10.0.2.2:8000"))
    }

    @Test
    fun `an address that is not an address at all is refused`() {
        assertFalse(Sync.isAddressSafe(""))
        assertFalse(Sync.isAddressSafe("backup.example.com"))
        assertFalse(Sync.isAddressSafe("ftp://backup.example.com"))
        // The one that would catch somebody out: a host that merely begins with the word.
        assertFalse(Sync.isAddressSafe("http://localhost.attacker.example.com"))
    }
}
