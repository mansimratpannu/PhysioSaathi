package com.physiosaathi.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the sign-up form accepts and refuses. */
class CredentialsTest {

    @Test
    fun `an ordinary address is accepted`() {
        assertNull(Credentials.checkEmail("mansi@example.com"))
        assertNull(Credentials.checkEmail("  mansi@example.co.in  "))
    }

    @Test
    fun `an address without the shape of one is refused`() {
        assertEquals(CredentialProblem.EMAIL_EMPTY, Credentials.checkEmail("   "))
        listOf("mansi", "mansi@", "@example.com", "mansi@example", "a b@example.com").forEach {
            assertEquals("accepted $it", CredentialProblem.EMAIL_MALFORMED, Credentials.checkEmail(it))
        }
    }

    @Test
    fun `a short password is refused`() {
        assertEquals(CredentialProblem.PASSWORD_TOO_SHORT, Credentials.checkPassword("short"))
        assertNull(Credentials.checkPassword("longenough"))
    }

    @Test
    fun `one character repeated is not a password`() {
        assertEquals(
            CredentialProblem.PASSWORD_ALL_ONE_CHARACTER,
            Credentials.checkPassword("aaaaaaaaaa"),
        )
    }

    @Test
    fun `the email is not allowed as the password`() {
        assertEquals(
            CredentialProblem.PASSWORD_IS_THE_EMAIL,
            Credentials.checkPassword("mansi@example.com", email = "Mansi@Example.com"),
        )
    }

    @Test
    fun `a mistyped repeat is caught`() {
        assertEquals(
            CredentialProblem.PASSWORDS_DO_NOT_MATCH,
            Credentials.checkRepeat("correct horse", "correct hors"),
        )
        assertNull(Credentials.checkRepeat("correct horse", "correct horse"))
    }

    @Test
    fun `every problem with a sign-up is reported at once`() {
        // Not one at a time: a form that reveals its rules one refusal per attempt is how
        // somebody ends up with a password written on the back of the phone.
        val problems = Credentials.checkSignUp(name = "", email = "nope", password = "abc", repeat = "abd")
        assertTrue(problems.contains(CredentialProblem.NAME_EMPTY))
        assertTrue(problems.contains(CredentialProblem.EMAIL_MALFORMED))
        assertTrue(problems.contains(CredentialProblem.PASSWORD_TOO_SHORT))
        assertTrue(problems.contains(CredentialProblem.PASSWORDS_DO_NOT_MATCH))
    }

    @Test
    fun `a good sign-up has nothing wrong with it`() {
        assertTrue(
            Credentials.checkSignUp("Mansimrat", "mansi@example.com", "chardikala7", "chardikala7").isEmpty(),
        )
    }

    @Test
    fun `capital letters do not make a different account`() {
        assertEquals("mansi@example.com", Credentials.normalise("  Mansi@Example.COM "))
    }
}
