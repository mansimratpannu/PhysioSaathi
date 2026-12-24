package com.physiosaathi.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Keeping the phone and Firestore in agreement, over the real database.
 *
 * The things that must never happen: an empty phone replacing a history in the cloud, one
 * person's records going into another's account, and a disagreement being settled for them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SyncRepositoryTest {

    private val database = inMemoryDatabase(ApplicationProvider.getApplicationContext<Context>())
    private val server = FakeBackupServer(session = "uid-1")
    private val settings = SettingsRepository(MemoryPreferences())
    private val repo = SyncRepository(database.backupDao(), settings, apiFactory = { server })

    @After
    fun tearDown() = database.close()

    private fun exercise(name: String = "mini_squat") = PlanExerciseEntity(
        exerciseId = name, side = Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2, startDay = 20_000,
    )

    private suspend fun plan() = database.backupDao().planExercises().map { it.exerciseId }

    private suspend fun signedIn() {
        settings.setSession(AccountRole.PATIENT)
        settings.setOwnerUid("uid-1")
    }

    /** Another phone saved [names] at [at]. */
    private fun savedElsewhere(at: Long, vararg names: String) {
        server.stored = BackupJson.write(
            BackupSnapshot(planExercises = names.mapIndexed { i, name -> exercise(name).copy(id = i + 1L) }),
            BackupProfile(patientName = "Mansi"),
            at,
        )
        server.serverUpdatedAt = at
    }

    @Test
    fun `records are sent once, and not again until something changes`() = runTest {
        database.planDao().insertExercise(exercise())
        assertEquals(SyncOutcome.UploadedAt(5_000), repo.sync())
        assertEquals(SyncOutcome.AlreadyUpToDate, repo.sync())
        assertEquals(1, server.uploads.size)

        // An edited plan carries no time of its own. It must be noticed all the same.
        server.uploadedAt = 6_000
        database.planDao().insertExercise(exercise("heel_slide"))
        assertEquals(SyncOutcome.UploadedAt(6_000), repo.sync())
    }

    @Test
    fun `steps are sent, but never count as a disagreement`() = runTest {
        database.planDao().insertExercise(exercise())
        repo.sync()
        database.backupDao().putDaySteps(listOf(DayStepsEntity(day = 20_000, steps = 900)))
        assertTrue(repo.sync() is SyncOutcome.UploadedAt)

        database.backupDao().putDaySteps(listOf(DayStepsEntity(day = 20_000, steps = 950)))
        savedElsewhere(9_000, "heel_slide")
        assertEquals(SyncOutcome.Restored, repo.sync())
    }

    @Test
    fun `an empty phone sends nothing, and never replaces what is saved`() = runTest {
        assertEquals(SyncOutcome.AlreadyUpToDate, repo.openRecords())
        savedElsewhere(9_000, "heel_slide")
        assertEquals(SyncOutcome.Restored, repo.openRecords())

        assertTrue(server.uploads.isEmpty())
        assertEquals(listOf("heel_slide"), plan())
        assertEquals("what just came down is not sent back", SyncOutcome.AlreadyUpToDate, repo.sync())
    }

    @Test
    fun `when both have records the patient chooses, and either choice holds`() = runTest {
        database.planDao().insertExercise(exercise())
        savedElsewhere(9_000, "heel_slide")
        assertTrue(repo.openRecords() is SyncOutcome.BothChanged)
        assertEquals("nothing is touched until they do", listOf("mini_squat"), plan())
        assertTrue(server.uploads.isEmpty())

        assertEquals(SyncOutcome.Restored, repo.forceRestore())
        assertEquals(listOf("heel_slide"), plan())
        assertEquals(SyncOutcome.AlreadyUpToDate, repo.sync())
    }

    @Test
    fun `saving by itself records a disagreement and leaves both copies alone`() = runTest {
        signedIn()
        database.planDao().insertExercise(exercise())
        savedElsewhere(9_000, "heel_slide")

        assertTrue(repo.autoBackup() is SyncOutcome.BothChanged)
        assertEquals(listOf("mini_squat"), plan())
        assertTrue(server.uploads.isEmpty())
    }

    @Test
    fun `saving by itself needs somebody signed in, permission, and to be on`() = runTest {
        database.planDao().insertExercise(exercise())
        assertEquals("nobody signed in", SyncOutcome.NotAllowed, repo.autoBackup())
        signedIn()
        repo.setAutoBackupOn(false)
        assertEquals(SyncOutcome.NotAllowed, repo.autoBackup())
        repo.setAutoBackupOn(true)
        settings.setBackupAllowed(false)
        assertEquals(SyncOutcome.NotAllowed, repo.autoBackup())
        assertTrue("nothing was even asked", server.calls.isEmpty())

        settings.setBackupAllowed(true)
        assertTrue(repo.autoBackup() is SyncOutcome.UploadedAt)
    }

    @Test
    fun `one person's records never go into another's account`() = runTest {
        settings.setOwnerUid("uid-2")
        database.planDao().insertExercise(exercise())

        val signedOut = SyncOutcome.Failed(SyncErrorKind.SIGNED_OUT)
        assertEquals(signedOut, repo.sync())
        assertEquals(signedOut, repo.forceUpload())
        assertEquals(signedOut, repo.forceRestore())
        assertEquals(signedOut, repo.deleteBackup())
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a sign-in the cloud no longer accepts means logging in again`() = runTest {
        server.metaAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        assertEquals(SyncOutcome.Failed(SyncErrorKind.SIGNED_OUT), repo.sync())
        server.metaAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        assertEquals(SyncOutcome.Failed(SyncErrorKind.OFFLINE), repo.sync())
    }

    @Test
    fun `records from a newer version of the app are left alone`() = runTest {
        savedElsewhere(9_000, "heel_slide")
        server.stored = JSONObject(server.stored.toString()).put(Backup.Keys.FORMAT_VERSION, 999)
        assertEquals(SyncOutcome.Failed(SyncErrorKind.BACKUP_TOO_NEW), repo.openRecords())
        assertTrue(plan().isEmpty())
    }

    @Test
    fun `deleting what is saved online keeps the phone's copy and is not undone by the next save`() = runTest {
        signedIn()
        database.planDao().insertExercise(exercise())
        repo.sync()

        assertEquals(SyncOutcome.BackupDeleted, repo.deleteBackup())
        assertEquals(SyncOutcome.NotAllowed, repo.autoBackup())
        assertNull(server.stored)
        assertEquals(listOf("mini_squat"), plan())
    }

    private val credential = ServerCredential.Password("me@example.com", "chardikala7")

    @Test
    fun `deleting the account needs proof that it is the same person, and a wrong answer changes nothing`() = runTest {
        for (kind in listOf(SyncErrorKind.SIGN_IN_REFUSED, SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT)) {
            server.identityAnswer = ApiResult.Failed(kind)
            assertEquals(SyncOutcome.Failed(kind), repo.deleteAccount(credential))
        }
        assertFalse(server.calls.contains("deleteAccount"))
        assertEquals("still logged in", "uid-1", server.session)
        assertTrue("nobody was signed in to find out", server.signIns.isEmpty())

        server.identityAnswer = ApiResult.Ok(true)
        assertEquals(SyncOutcome.AccountDeleted, repo.deleteAccount(credential))
        assertNull(server.session)
    }

    @Test
    fun `a deletion that stops half way keeps the login, and asking again finishes it`() = runTest {
        server.deleteAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        assertEquals(SyncOutcome.Failed(SyncErrorKind.DELETE_UNFINISHED), repo.deleteAccount(credential))
        assertEquals("uid-1", server.session)

        server.deleteAnswer = ApiResult.Ok(Unit)
        assertEquals(SyncOutcome.AccountDeleted, repo.deleteAccount(credential))
    }

    @Test
    fun `an account that is already gone is only forgotten here`() = runTest {
        server.identityAnswer = ApiResult.Ok(false)
        assertEquals(SyncOutcome.AccountDeleted, repo.deleteAccount(credential))
        assertFalse(server.calls.contains("deleteAccount"))
        assertNull(server.session)
    }
}
