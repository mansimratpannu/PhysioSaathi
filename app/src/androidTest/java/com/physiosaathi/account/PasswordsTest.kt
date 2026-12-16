package com.physiosaathi.account

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Password hashing.
 *
 * Instrumented rather than a plain unit test because it uses android.util.Base64, which on the
 * JVM is a stub that silently returns nothing -- a test of it there would pass while proving
 * the opposite of what it claims.
 */
@RunWith(AndroidJUnit4::class)
class PasswordsTest {

    @Test
    fun theRightPasswordIsAccepted() {
        val stored = Passwords.hash("chardikala7")
        assertTrue(Passwords.matches("chardikala7", stored))
    }

    @Test
    fun aWrongPasswordIsRefused() {
        val stored = Passwords.hash("chardikala7")
        assertFalse(Passwords.matches("chardikala8", stored))
        assertFalse(Passwords.matches("", stored))
        assertFalse(Passwords.matches("CHARDIKALA7", stored))
    }

    @Test
    fun theHashIsNotThePassword() {
        val stored = Passwords.hash("chardikala7")
        // The thing that gets written to the database must not contain the password.
        assertFalse(stored.hash.contains("chardikala7"))
        assertNotEquals("chardikala7", stored.hash)
        assertTrue(stored.hash.length > 20)
    }

    @Test
    fun twoAccountsWithTheSamePasswordGetDifferentHashes() {
        // Different salts. Otherwise one cracked password reveals every account that shares
        // it, and identical hashes announce which accounts those are.
        val a = Passwords.hash("chardikala7")
        val b = Passwords.hash("chardikala7")
        assertNotEquals(a.salt, b.salt)
        assertNotEquals(a.hash, b.hash)
        assertTrue(Passwords.matches("chardikala7", a))
        assertTrue(Passwords.matches("chardikala7", b))
    }

    @Test
    fun theSameSaltGivesTheSameHash() {
        val salt = Passwords.newSalt()
        assertEquals(
            Passwords.hash("chardikala7", salt).hash,
            Passwords.hash("chardikala7", salt).hash,
        )
    }

    @Test
    fun theStoredIterationCountIsUsedWhenChecking() {
        // An account hashed by an older version holds its own count. Checking it with today's
        // count would lock its owner out of their own phone.
        val old = Passwords.hash("chardikala7", Passwords.newSalt(), iterations = 10_000)
        assertEquals(10_000, old.iterations)
        assertTrue(Passwords.matches("chardikala7", old))
    }

    @Test
    fun aPunjabiPasswordWorks() {
        // Non-ASCII must survive the round trip: somebody typing in Gurmukhi has to be able
        // to get back in.
        val stored = Passwords.hash("ਸਤਿਸ੍ਰੀਅਕਾਲ7")
        assertTrue(Passwords.matches("ਸਤਿਸ੍ਰੀਅਕਾਲ7", stored))
        assertFalse(Passwords.matches("ਸਤਿਸ੍ਰੀਅਕਾਲ8", stored))
    }
}
