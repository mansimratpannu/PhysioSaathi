package com.physiosaathi.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.physiosaathi.data.db.BackupDao
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.data.db.WeightEntity
import com.physiosaathi.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Signing in to the backup server, for both kinds of account.
 *
 * Only the sign-in and the decisions around it are tested here, with a fake server. Building
 * and reading the snapshot needs Android's org.json, which plain JVM tests do not have, so the
 * fake is always set up so that nothing has to be uploaded or restored.
 */
class SyncRepositoryTest {

    private val server = FakeServer()
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = FakeBackupDao()
    private val repo = SyncRepository(dao, settings, apiFactory = { server })

    /** Phone and server both at t=1000, so a sync has nothing to send or fetch. */
    private suspend fun inStep() {
        settings.setServerAddress("https://backup.example.com")
        settings.setLastSyncedAt(1_000)
        dao.lastRecorded = 1_000
        server.updatedAt = 1_000
    }

    @Test
    fun `a Google account signs in with its id token and never with a password`() = runTest {
        inStep()
        val outcome = repo.sync(ServerCredential.Google("id-token"))

        assertEquals(SyncOutcome.AlreadyUpToDate, outcome)
        assertEquals(listOf("google:id-token:null:false", "meta:server-token"), server.calls)
        assertTrue(repo.hasSession())
    }

    @Test
    fun `a password account still signs in, and registers the first time`() = runTest {
        inStep()
        server.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        repo.sync("me@example.com", "a-password")

        assertEquals(listOf("signin:me@example.com", "register:me@example.com", "meta:server-token"), server.calls)
    }

    @Test
    fun `a refused Google sign-in is not turned into a register`() = runTest {
        inStep()
        server.googleAnswer = ApiResult.Failed(SyncErrorKind.GOOGLE_REFUSED)
        val outcome = repo.sync(ServerCredential.Google("expired"))

        assertEquals(SyncOutcome.Failed(SyncErrorKind.GOOGLE_REFUSED), outcome)
        assertEquals(listOf("google:expired:null:false"), server.calls)
        assertFalse(repo.hasSession())
    }

    @Test
    fun `an older password account comes back as its own answer, with nothing held`() = runTest {
        inStep()
        server.googleAnswer = ApiResult.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        val outcome = repo.sync(ServerCredential.Google("id-token"))

        assertEquals(SyncOutcome.Failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS), outcome)
        assertFalse(repo.hasSession())
    }

    @Test
    fun `joining and starting fresh reach the server as asked`() = runTest {
        inStep()
        repo.sync(ServerCredential.Google("t1", accountPassword = "old-password"))
        repo.forgetToken()
        repo.sync(ServerCredential.Google("t2", replaceExisting = true))

        assertEquals("google:t1:old-password:false", server.calls[0])
        // Forgetting the token between the two also revokes it on the server.
        assertEquals("logout:server-token", server.calls[2])
        assertEquals("google:t2:null:true", server.calls[3])
    }

    @Test
    fun `too many tries is passed on as itself`() = runTest {
        inStep()
        server.googleAnswer = ApiResult.Failed(SyncErrorKind.TOO_MANY_TRIES)
        assertEquals(
            SyncOutcome.Failed(SyncErrorKind.TOO_MANY_TRIES),
            repo.sync(ServerCredential.Google("t", accountPassword = "guess")),
        )
    }

    @Test
    fun `a held token is reused, so Google is not asked twice`() = runTest {
        inStep()
        repo.sync(ServerCredential.Google("id-token"))
        repo.sync(ServerCredential.Google("never-sent"))

        assertEquals(1, server.calls.count { it.startsWith("google:") })
    }

    @Test
    fun `forgetting the token revokes it on the server, keeping it does not`() = runTest {
        inStep()
        repo.sync(ServerCredential.Google("id-token"))
        // Onboarding drops the in-memory token so the Google sheet opens again; the
        // stored session is meant to keep working, so nothing is revoked.
        repo.forgetToken(keepStored = true)
        assertTrue(server.calls.none { it.startsWith("logout") })

        repo.sync(ServerCredential.Google("id-token"))
        repo.forgetToken()
        assertEquals("logout:server-token", server.calls.last())
        assertFalse(repo.hasSession())
    }

    @Test
    fun `a token the server refuses is dropped, so the next press signs in afresh`() = runTest {
        inStep()
        repo.sync(ServerCredential.Google("id-token"))
        server.metaAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(SyncOutcome.Failed(SyncErrorKind.SIGN_IN_REFUSED), repo.sync(ServerCredential.Google("x")))
        assertFalse(repo.hasSession())
    }

    @Test
    fun `with backup turned off, a Google account sends nothing either`() = runTest {
        inStep()
        settings.setBackupAllowed(false)

        assertEquals(SyncOutcome.NotAllowed, repo.sync(ServerCredential.Google("id-token")))
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a Google account can delete its backup and its account`() = runTest {
        inStep()
        assertEquals(SyncOutcome.BackupDeleted, repo.deleteBackup(ServerCredential.Google("id-token")))
        assertEquals(SyncOutcome.AccountDeleted, repo.deleteAccount(ServerCredential.Google("unused")))

        assertEquals(
            listOf("google:id-token:null:false", "deleteBackup:server-token", "deleteAccount:server-token"),
            server.calls,
        )
        // The account is gone, so its token is too.
        assertFalse(repo.hasSession())
    }

    @Test
    fun `deleting with a password still never registers`() = runTest {
        inStep()
        server.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(
            SyncOutcome.Failed(SyncErrorKind.SIGN_IN_REFUSED),
            repo.deleteBackup("me@example.com", "wrong"),
        )
        assertEquals(listOf("signin:me@example.com"), server.calls)
    }

    @Test
    fun `recovering with Google signs in with Google at the address typed`() = runTest {
        server.downloadAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
        val outcome = repo.recoverOnThisDevice("https://new.example.com", ServerCredential.Google("id-token"))

        assertEquals(SyncOutcome.Failed(SyncErrorKind.NO_BACKUP_THERE), outcome)
        assertEquals("https://new.example.com", settings.serverAddress())
        assertEquals(listOf("google:id-token:null:false", "download:server-token"), server.calls)
    }
    @Test
    fun `peek finds a backup without downloading it`() = runTest {
        server.updatedAt = 5_000
        val peek = repo.peekBackup(
            "https://backup.example.com",
            ServerCredential.Password("me@example.com", "a-password"),
        )
        assertEquals(BackupPeek.Found(5_000), peek)
        assertFalse(server.calls.any { it.startsWith("download") })
    }

    @Test
    fun `peek says none when nothing was backed up`() = runTest {
        server.updatedAt = null
        val peek = repo.peekBackup(
            "https://backup.example.com",
            ServerCredential.Password("me@example.com", "a-password"),
        )
        assertEquals(BackupPeek.None, peek)
    }

    @Test
    fun `automatic backup refreshes the stored token and does nothing when up to date`() = runTest {
        val auto = SyncRepository(
            dao, settings, apiFactory = { server },
            encryptToken = { "enc:$it" }, decryptToken = { it.removePrefix("enc:") },
        )
        inStep()
        settings.setStoredBackupToken("enc:stored-token")
        val outcome = auto.autoBackup()
        assertEquals(SyncOutcome.AlreadyUpToDate, outcome)
        assertEquals(listOf("refresh:stored-token", "meta:fresh-token"), server.calls)
        // The fresh token replaces the stored one, so tomorrow still works.
        assertEquals("enc:fresh-token", settings.storedBackupToken())
    }

    @Test
    fun `automatic backup does not run when turned off`() = runTest {
        val auto = SyncRepository(
            dao, settings, apiFactory = { server },
            encryptToken = { "enc:$it" }, decryptToken = { it.removePrefix("enc:") },
        )
        inStep()
        settings.setStoredBackupToken("enc:stored-token")
        auto.setAutoBackupOn(false)
        assertEquals(null, settings.storedBackupToken())
        assertEquals(SyncOutcome.NotAllowed, auto.autoBackup())
        assertTrue(server.calls.isEmpty())
    }
}

private class FakeServer : BackupServer {
    val calls = mutableListOf<String>()
    var updatedAt: Long? = null
    var passwordAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var googleAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var metaAnswer: ApiResult<Long?>? = null
    var downloadAnswer: ApiResult<JSONObject> = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)

    override suspend fun register(email: String, password: String): ApiResult<String> {
        calls += "register:$email"
        return ApiResult.Ok("server-token")
    }

    override suspend fun signIn(email: String, password: String): ApiResult<String> {
        calls += "signin:$email"
        return passwordAnswer
    }

    override suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String?,
        replaceExisting: Boolean,
    ): ApiResult<String> {
        calls += "google:$idToken:$accountPassword:$replaceExisting"
        return googleAnswer
    }

    override suspend fun refreshToken(token: String): ApiResult<String> {
        calls += "refresh:$token"
        return if (token == "stored-token") ApiResult.Ok("fresh-token")
        else ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
    }

    override suspend fun logout(token: String): ApiResult<Unit> {
        calls += "logout:$token"
        return ApiResult.Ok(Unit)
    }

    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> {
        calls += "meta:$token"
        return metaAnswer ?: ApiResult.Ok(updatedAt)
    }

    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> {
        calls += "upload:$token"
        return ApiResult.Ok(2_000)
    }

    override suspend fun download(token: String): ApiResult<JSONObject> {
        calls += "download:$token"
        return downloadAnswer
    }

    override suspend fun deleteBackup(token: String): ApiResult<Unit> {
        calls += "deleteBackup:$token"
        return ApiResult.Ok(Unit)
    }

    override suspend fun deleteAccount(token: String): ApiResult<Unit> {
        calls += "deleteAccount:$token"
        return ApiResult.Ok(Unit)
    }
}

/** DataStore without a file, which is all [SettingsRepository] needs from it. */
private class MemoryPreferences : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> get() = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val next = transform(state.value)
        state.value = next
        return next
    }
}

private class FakeBackupDao : BackupDao {
    var lastRecorded: Long? = null
    override suspend fun planExercises(): List<PlanExerciseEntity> = emptyList()
    override suspend fun medicines(): List<MedicineEntity> = emptyList()
    override suspend fun sessions(): List<SessionEntity> = emptyList()
    override suspend fun doseLogs(): List<DoseLogEntity> = emptyList()
    override suspend fun walks(): List<WalkEntity> = emptyList()
    override suspend fun daySteps(): List<DayStepsEntity> = emptyList()
    override suspend fun weights(): List<WeightEntity> = emptyList()
    override suspend fun lastRecordedAtMillis(): Long? = lastRecorded
    override suspend fun putPlanExercises(rows: List<PlanExerciseEntity>) = Unit
    override suspend fun putMedicines(rows: List<MedicineEntity>) = Unit
    override suspend fun putSessions(rows: List<SessionEntity>) = Unit
    override suspend fun putDoseLogs(rows: List<DoseLogEntity>) = Unit
    override suspend fun putWalks(rows: List<WalkEntity>) = Unit
    override suspend fun putDaySteps(rows: List<DayStepsEntity>) = Unit
    override suspend fun putWeights(rows: List<WeightEntity>) = Unit
    override suspend fun clearPlanExercises() = Unit
    override suspend fun clearMedicines() = Unit
    override suspend fun clearSessions() = Unit
    override suspend fun clearDoseLogs() = Unit
    override suspend fun clearWalks() = Unit
    override suspend fun clearDaySteps() = Unit
    override suspend fun clearWeights() = Unit
}
