package com.physiosaathi.sync

import com.physiosaathi.account.GoogleIdentity
import com.physiosaathi.account.GoogleSignInResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The order of a Google backup: held token first, then the sheet, then the server, and the
 * choice about an older password account in between.
 */
class GoogleBackupTest {

    private val me = GoogleIdentity(idToken = "id-token-1", subject = "sub-me", email = "me@example.com", displayName = "Me")

    private var session = false
    private var sheetOpened = 0
    private val sent = mutableListOf<ServerCredential.Google>()
    private val answers = ArrayDeque<SyncOutcome>()

    private val backup = GoogleBackup(hasSession = { session })

    private suspend fun sheet(): GoogleSignInResult {
        sheetOpened++
        return GoogleSignInResult.Ok(me)
    }

    private suspend fun action(credential: ServerCredential): SyncOutcome {
        sent += credential as ServerCredential.Google
        return answers.removeFirstOrNull() ?: SyncOutcome.UploadedAt(1L)
    }

    @Test
    fun `with no token held, the sheet is opened and its id token is sent`() = runTest {
        val step = backup.start("sub-me", ::sheet, ::action)

        assertEquals(1, sheetOpened)
        assertEquals("id-token-1", sent.single().idToken)
        assertNull(sent.single().accountPassword)
        assertFalse(sent.single().replaceExisting)
        assertEquals(GoogleBackupStep.Done(SyncOutcome.UploadedAt(1L), me), step)
    }

    @Test
    fun `with a token held, no sheet is opened`() = runTest {
        session = true
        val step = backup.start("sub-me", ::sheet, ::action)

        assertEquals(0, sheetOpened)
        assertEquals(1, sent.size)
        assertTrue(step is GoogleBackupStep.Done)
    }

    @Test
    fun `a held token the server refused is replaced by signing in again`() = runTest {
        answers += SyncOutcome.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        // A token is held until the server refuses it; the repository then drops it, which is
        // what "held only while nothing has been sent" stands for here.
        val step = GoogleBackup(hasSession = { sent.isEmpty() }).start("sub-me", ::sheet, ::action)

        assertEquals(1, sheetOpened)
        assertEquals(2, sent.size)
        assertEquals("id-token-1", sent.last().idToken)
        assertEquals(GoogleBackupStep.Done(SyncOutcome.UploadedAt(1L), me), step)
    }

    @Test
    fun `a different Google account from the one on this phone is refused before anything is sent`() = runTest {
        val step = backup.start("sub-somebody-else", ::sheet, ::action)

        assertTrue(sent.isEmpty())
        assertEquals(
            GoogleBackupStep.Done(SyncOutcome.Failed(SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT), me),
            step,
        )
    }

    @Test
    fun `closing the sheet sends nothing and says nothing`() = runTest {
        val step = backup.start("sub-me", { GoogleSignInResult.Cancelled }, ::action)
        assertEquals(GoogleBackupStep.Cancelled, step)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a sheet that fails is told apart from no Google account on the phone`() = runTest {
        assertEquals(
            GoogleBackupStep.SheetFailed(noAccountOnPhone = true),
            backup.start("sub-me", { GoogleSignInResult.NoAccountOnPhone }, ::action),
        )
        assertEquals(
            GoogleBackupStep.SheetFailed(noAccountOnPhone = false),
            backup.start("sub-me", { GoogleSignInResult.Failed("no network") }, ::action),
        )
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `an older password account asks the patient, and joining sends its password with the same token`() = runTest {
        answers += SyncOutcome.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        assertEquals(GoogleBackupStep.NeedsAccountPassword(), backup.start("sub-me", ::sheet, ::action))
        assertTrue(backup.waitingForChoice)

        val step = backup.joinWithPassword("old-password")

        assertEquals(1, sheetOpened) // not opened a second time
        assertEquals("id-token-1", sent.last().idToken)
        assertEquals("old-password", sent.last().accountPassword)
        assertFalse(sent.last().replaceExisting)
        assertEquals(GoogleBackupStep.Done(SyncOutcome.UploadedAt(1L), me), step)
        assertFalse(backup.waitingForChoice)
    }

    @Test
    fun `a wrong password, or too many, keeps the choice open`() = runTest {
        answers += SyncOutcome.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        backup.start("sub-me", ::sheet, ::action)

        answers += SyncOutcome.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        assertEquals(
            GoogleBackupStep.NeedsAccountPassword(SyncErrorKind.SIGN_IN_REFUSED),
            backup.joinWithPassword("wrong"),
        )
        answers += SyncOutcome.Failed(SyncErrorKind.TOO_MANY_TRIES)
        assertEquals(
            GoogleBackupStep.NeedsAccountPassword(SyncErrorKind.TOO_MANY_TRIES),
            backup.joinWithPassword("wrong again"),
        )
        assertTrue(backup.waitingForChoice)
    }

    @Test
    fun `starting fresh sends replace_existing with the old password as proof`() = runTest {
        answers += SyncOutcome.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        backup.start("sub-me", ::sheet, ::action)

        backup.startFresh("old-password")

        assertTrue(sent.last().replaceExisting)
        assertEquals("old-password", sent.last().accountPassword)
        assertFalse(backup.waitingForChoice)
    }

    @Test
    fun `nothing is joined or replaced without a pending choice`() = runTest {
        assertEquals(GoogleBackupStep.Cancelled, backup.joinWithPassword("x"))
        assertEquals(GoogleBackupStep.Cancelled, backup.startFresh("old-password"))

        answers += SyncOutcome.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        backup.start("sub-me", ::sheet, ::action)
        backup.cancel()
        assertEquals(GoogleBackupStep.Cancelled, backup.startFresh("old-password"))
        assertEquals(1, sent.size)
    }

    @Test
    fun `recovering on a new phone checks no subject, because there is no account here yet`() = runTest {
        val step = backup.start(expectedSubject = null, signIn = ::sheet, action = ::action)
        assertEquals(GoogleBackupStep.Done(SyncOutcome.UploadedAt(1L), me), step)
    }
}
