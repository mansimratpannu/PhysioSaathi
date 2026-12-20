package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What each answer from the server is shown as.
 *
 * Google sign-in is the endpoint where the same status means different things: a 409 there is
 * "an older password account has this email", not "the backup is too new", and a 401 is
 * "Google was refused" unless a password was sent, when it is "that password is wrong".
 */
class SyncErrorsTest {

    @Test
    fun `everywhere else, the statuses keep their old meanings`() {
        assertEquals(SyncErrorKind.SIGN_IN_REFUSED, Sync.errorFor(401))
        assertEquals(SyncErrorKind.SIGN_IN_REFUSED, Sync.errorFor(403))
        assertEquals(SyncErrorKind.BACKUP_TOO_NEW, Sync.errorFor(409))
        assertEquals(SyncErrorKind.TOO_MANY_TRIES, Sync.errorFor(429))
        assertEquals(SyncErrorKind.NO_BACKUP_THERE, Sync.errorFor(404))
        assertEquals(SyncErrorKind.SERVER_PROBLEM, Sync.errorFor(500))
    }

    @Test
    fun `a 409 from Google sign-in means an older password account, when the server says so`() {
        assertEquals(
            SyncErrorKind.PASSWORD_ACCOUNT_EXISTS,
            Sync.googleSignInErrorFor(409, "password_account_exists", sentPassword = false),
        )
    }

    @Test
    fun `a 409 from Google sign-in with some other detail is not guessed at`() {
        assertEquals(SyncErrorKind.SERVER_PROBLEM, Sync.googleSignInErrorFor(409, "something else", false))
        assertEquals(SyncErrorKind.SERVER_PROBLEM, Sync.googleSignInErrorFor(409, null, false))
    }

    @Test
    fun `a 401 from Google sign-in is Google refused, or a wrong password when one was sent`() {
        assertEquals(SyncErrorKind.GOOGLE_REFUSED, Sync.googleSignInErrorFor(401, null, sentPassword = false))
        assertEquals(SyncErrorKind.SIGN_IN_REFUSED, Sync.googleSignInErrorFor(401, null, sentPassword = true))
    }

    @Test
    fun `too many wrong passwords reads the same on Google sign-in`() {
        assertEquals(SyncErrorKind.TOO_MANY_TRIES, Sync.googleSignInErrorFor(429, null, sentPassword = true))
    }

    @Test
    fun `a server with no Google client id says it is not set up, not that it broke`() {
        assertEquals(SyncErrorKind.GOOGLE_NOT_SET_UP, Sync.googleSignInErrorFor(503, null, false))
        assertEquals(SyncErrorKind.SERVER_PROBLEM, Sync.googleSignInErrorFor(500, null, false))
    }

    @Test
    fun `the detail is read out of the server's error body`() {
        assertEquals("password_account_exists", Sync.errorDetail("""{"detail":"password_account_exists"}"""))
        assertEquals("password_account_exists", Sync.errorDetail("""{ "detail" : "password_account_exists" }"""))
        assertNull(Sync.errorDetail(null))
        assertNull(Sync.errorDetail(""))
        assertNull(Sync.errorDetail("<html>Bad gateway</html>"))
        // FastAPI's validation errors put a list under detail; that is not a word to act on.
        assertNull(Sync.errorDetail("""{"detail":[{"loc":["body"],"msg":"field required"}]}"""))
    }

    @Test
    fun `neither credential prints its secret`() {
        val password = ServerCredential.Password("a@b.c", "hunter2hunter2").toString()
        val google = ServerCredential.Google("eyJ.secret.token", accountPassword = "hunter2hunter2").toString()
        assertEquals(false, password.contains("hunter2"))
        assertEquals(false, google.contains("secret") || google.contains("hunter2"))
    }
}
