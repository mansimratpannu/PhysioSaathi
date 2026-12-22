package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cloud failures are kinds the screens can explain, never raw provider messages. */
class SyncErrorsTest {

    @Test
    fun `firebase-era failures have their own kinds`() {
        assertTrue(SyncErrorKind.entries.contains(SyncErrorKind.CLOUD_NOT_SET_UP))
        assertTrue(SyncErrorKind.entries.contains(SyncErrorKind.EMAIL_NOT_VERIFIED))
        assertTrue(SyncErrorKind.entries.contains(SyncErrorKind.LINK_GONE))
        assertEquals(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS, SyncErrorKind.valueOf("PASSWORD_ACCOUNT_EXISTS"))
    }

    @Test
    fun `neither credential prints its secret`() {
        val password = ServerCredential.Password("a@b.c", "hunter2hunter2").toString()
        val google = ServerCredential.Google("eyJ.secret.token", accountPassword = "hunter2hunter2").toString()
        assertFalse(password.contains("hunter2"))
        assertFalse(google.contains("secret") || google.contains("hunter2"))
    }
}
