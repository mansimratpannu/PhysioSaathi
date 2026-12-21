package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invite codes as typed on another phone, possibly read aloud or pasted with spaces. */
class InviteCodeTest {

    @Test
    fun `normalising trims, upper-cases and drops spaces`() {
        assertEquals("K7QX-4M2P", InviteCode.normalize("  k7qx-4m2p "))
        assertEquals("K7QX4M2P", InviteCode.normalize("k7qx 4m2p"))
        assertEquals("ABCD1234", InviteCode.normalize("\tabcd\n1234 "))
    }

    @Test
    fun `plausible codes are valid however they were typed`() {
        assertTrue(InviteCode.isValid("K7QX-4M2P"))
        assertTrue(InviteCode.isValid(" k7qx 4m2p "))
        assertTrue(InviteCode.isValid("123456"))
    }

    @Test
    fun `half-typed codes and pasted sentences are not`() {
        assertFalse(InviteCode.isValid(""))
        assertFalse(InviteCode.isValid("K7Q"))
        assertFalse(InviteCode.isValid("----"))
        assertFalse(InviteCode.isValid("hello there, this is my code"))
        assertFalse(InviteCode.isValid("K7QX_4M2P!"))
        assertFalse(InviteCode.isValid("A".repeat(33)))
    }

    @Test
    fun `server timestamps read as seconds or milliseconds by size`() {
        // Invite expiry is epoch seconds; backup times are milliseconds.
        assertEquals(1_800_000_000_000L, epochToMillis(1_800_000_000L))
        assertEquals(1_800_000_000_000L, epochToMillis(1_800_000_000_000L))
        assertEquals(0L, epochToMillis(0L))
    }
}
