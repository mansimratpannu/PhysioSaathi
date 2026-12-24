package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invite codes as typed on another phone, possibly read aloud or pasted with spaces. */
class InviteCodeTest {

    @Test
    fun `normalising trims, upper-cases and drops grouping`() {
        assertEquals("ABCDEFGHJKLMNPQRSTUVWXYZ23", InviteCode.normalize("  abcd-efgh-jklm-npqr-stuv-wxyz-23 "))
        assertEquals("ABCDEFGHJKLMNPQRSTUVWXYZ23", InviteCode.normalize("abcd efgh jklm npqr stuv wxyz 23"))
        assertEquals("ABCD1234", InviteCode.normalize("\tabcd\n1234 "))
    }

    @Test
    fun `only a full 26 character base32 code is valid`() {
        assertTrue(InviteCode.isValid("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23"))
        assertTrue(InviteCode.isValid(" abcd efgh jklm npqr stuv wxyz 23 "))
        assertFalse("the old eight-character code is far too guessable", InviteCode.isValid("K7QX-4M2P"))
        assertFalse(InviteCode.isValid("123456"))
        assertFalse(InviteCode.isValid(""))
        assertFalse(InviteCode.isValid("----"))
        assertFalse(InviteCode.isValid("hello there, this is my code"))
        assertFalse(InviteCode.isValid("ABCDEFGHJKLMNPQRSTUVWXYZ29"))
        assertFalse(InviteCode.isValid("ABCDEFGHJKLMNPQRSTUVWXYZ23A"))
    }

    @Test
    fun `the code is found in the message it was shared in`() {
        val code = "ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23"
        val message = "I would like you to follow my recovery in Physio Saathi.\n1. Open the app and tap 'I'm a family " +
            "member'.\n2. Sign in, or create an account.\n3. Type this invite code: $code\nThe code expires 27 Dec 2026, 1:54 pm."
        // A box of one line may drop the line breaks, and a chat app may change the dashes.
        val pasted = listOf(message, message.replace("\n", ""), message.replace('-', '\u2013'), "code: $code.")
        for (text in pasted) {
            assertTrue(text, InviteCode.isValid(text))
            assertEquals(InviteCode.hash(code), InviteCode.hash(text))
        }
        assertFalse(InviteCode.isValid(message.replace(code, "ABCD-EFGH")))
    }

    @Test
    fun `digits a code never has are read as the letters they look like`() {
        assertEquals("OIBDEFGHJKLMNPQRSTUVWXYZ23", InviteCode.normalize("018D-EFGH-JKLM-NPQR-STUV-WXYZ-23"))
    }

    @Test
    fun `generated codes are grouped and use only the alphabet`() {
        val generated = InviteCode.generate { count -> ByteArray(count) { it.toByte() } }
        assertEquals(InviteCode.LENGTH, InviteCode.normalize(generated).length)
        assertTrue(InviteCode.isValid(generated))
        assertEquals(listOf(4, 4, 4, 4, 4, 4, 2), generated.split("-").map { it.length })
        assertTrue(InviteCode.normalize(generated).all { it in InviteCode.ALPHABET })
    }

    @Test
    fun `hashing ignores how the code was typed`() {
        assertEquals(InviteCode.hash("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23"), InviteCode.hash(" abcd efgh jklm npqr stuv wxyz 23 "))
        assertEquals(64, InviteCode.hash("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23").length)
        assertTrue(InviteCode.hash("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23").all { it in "0123456789abcdef" })
    }

    @Test
    fun `stored timestamps read as seconds or milliseconds by size`() {
        assertEquals(1_800_000_000_000L, epochToMillis(1_800_000_000L))
        assertEquals(1_800_000_000_000L, epochToMillis(1_800_000_000_000L))
        assertEquals(0L, epochToMillis(0L))
    }
}
