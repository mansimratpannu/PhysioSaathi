package com.physiosaathi.sync

import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.testing.MemoryPreferences
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Family links against a fake server.
 *
 * What matters most here is separation: the family member's session must never land in
 * the backup token's place (or this phone would back up into their account), inviting
 * must respect the patient's backup switch, and a token that runs out is refreshed or
 * reported as needing a sign-in -- never as a bare refusal.
 *
 * Parsing a fetched backup needs Android's org.json, which plain JVM tests do not have,
 * so the snapshot success path is exercised on a device/CI, not here.
 */
class CaregiverRepositoryTest {

    private val server = FakeCaregiverServer()
    private val settings = SettingsRepository(MemoryPreferences())
    private val cache = MemoryCaregiverCache()
    private val repo = CaregiverRepository(
        settings = settings,
        cache = cache,
        apiFactory = { server },
        encryptToken = { "enc:$it" },
        decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
    )

    private suspend fun connectBackup() {
        settings.setServerAddress("https://backup.example.com")
    }

    // ----- the patient side ---------------------------------------------------------------

    @Test
    fun `inviting needs the backup connection and the patient's permission`() = runTest {
        assertEquals(CaregiverResult.NotConnected, repo.createInvite())
        connectBackup()
        settings.setBackupAllowed(false)
        assertEquals(CaregiverResult.NotConnected, repo.createInvite())
        // Nothing was sent to the server in either case.
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `links reuse the stored backup token without asking for a password`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:stored-token")
        val result = repo.links()
        assertTrue(result is CaregiverResult.Ok)
        assertEquals(listOf("links:stored-token"), server.calls)
    }

    @Test
    fun `a refused stored token is refreshed once and the new one kept`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:old-token")
        server.linksAnswers += ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        server.refreshAnswer = ApiResult.Ok("fresh-token")

        val result = repo.links()

        assertTrue(result is CaregiverResult.Ok)
        assertEquals(listOf("links:old-token", "refresh:old-token", "links:fresh-token"), server.calls)
        assertEquals("enc:fresh-token", settings.storedBackupToken())
    }

    @Test
    fun `a token that cannot be refreshed asks for a sign-in and is forgotten`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:dead-token")
        server.linksAnswers += ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        server.refreshAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(CaregiverResult.NeedsSignIn, repo.links())
        assertNull(settings.storedBackupToken())
    }

    @Test
    fun `a refused stale token does not clear the rotated stored one`() = runTest {
        // Refreshing rotates: automatic backup may already have replaced the stored
        // token while this repository still holds the old one in memory. Refusing the
        // old one must not clear the live stored copy.
        connectBackup()
        settings.setStoredBackupToken("enc:old-token")
        assertTrue(repo.links() is CaregiverResult.Ok)
        settings.setStoredBackupToken("enc:rotated-token")
        server.linksAnswers += ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        server.refreshAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(CaregiverResult.NeedsSignIn, repo.links())
        assertEquals("enc:rotated-token", settings.storedBackupToken())
        // And the next call picks the stored token up and works.
        assertTrue(repo.links() is CaregiverResult.Ok)
        assertEquals("links:rotated-token", server.calls.last())
    }

    @Test
    fun `with no token and no credential the screen is told to ask`() = runTest {
        connectBackup()
        assertEquals(CaregiverResult.NeedsSignIn, repo.links())
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a patient password sign-in registers the first time, like backup does`() = runTest {
        connectBackup()
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val result = repo.createInvite(credential = ServerCredential.Password("me@example.com", "a-password"))
        assertTrue(result is CaregiverResult.Ok)
        assertEquals(
            listOf("signin:me@example.com", "register:me@example.com", "invite:server-token:CAREGIVER"),
            server.calls,
        )
    }

    @Test
    fun `a doctor invite is created for the doctor role`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:stored-token")
        val result = repo.createInvite(LinkRole.DOCTOR)
        assertTrue(result is CaregiverResult.Ok)
        assertEquals(LinkRole.DOCTOR, (result as CaregiverResult.Ok).value.role)
        assertEquals(listOf("invite:stored-token:DOCTOR"), server.calls)
    }

    @Test
    fun `accepting a proposal the server refuses is passed on, not applied`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:stored-token")
        // A removed doctor's proposal: the server says it is gone.
        server.acceptAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
        assertEquals(
            CaregiverResult.Failed(SyncErrorKind.NO_BACKUP_THERE),
            repo.acceptProposal("proposal-1"),
        )
    }

    @Test
    fun `removing somebody already gone is a success`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:stored-token")
        server.revokeAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
        assertEquals(CaregiverResult.Ok(Unit), repo.revoke("family@example.com"))
    }

    // ----- the family member side -----------------------------------------------------------

    @Test
    fun `caregiver sign-in keeps its own session and never touches the backup token`() = runTest {
        connectBackup()
        settings.setStoredBackupToken("enc:patient-token")

        val result = repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )

        assertEquals(CaregiverResult.Ok("daughter@example.com"), result)
        assertEquals("enc:server-token", settings.caregiverToken())
        assertEquals("daughter@example.com", settings.caregiverEmail())
        // The patient's backup sign-in is exactly where it was.
        assertEquals("enc:patient-token", settings.storedBackupToken())
        assertEquals("https://backup.example.com", settings.serverAddress())
    }

    @Test
    fun `a caregiver password sign-in never registers quietly`() = runTest {
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val result = repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "typo@example.com",
            credential = ServerCredential.Password("typo@example.com", "a-password"),
        )
        assertEquals(CaregiverResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), result)
        assertEquals(listOf("signin:typo@example.com"), server.calls)
        assertNull(settings.caregiverEmail())
    }

    @Test
    fun `creating a caregiver account says so when the email is taken`() = runTest {
        server.registerAnswer = ApiResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER)
        val result = repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
            createAccount = true,
        )
        assertEquals(CaregiverResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER), result)
        assertEquals(listOf("register:daughter@example.com"), server.calls)
    }

    @Test
    fun `redeeming normalises the code and a malformed code never leaves the phone`() = runTest {
        repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )
        val result = repo.redeem(" k7qx-4m2p ")
        assertTrue(result is CaregiverResult.Ok)
        assertTrue(server.calls.contains("redeem:K7QX-4M2P"))

        val callsBefore = server.calls.size
        assertEquals(
            CaregiverResult.Failed(SyncErrorKind.INVITE_INVALID),
            repo.redeem("not a code!!"),
        )
        assertEquals(callsBefore, server.calls.size)
    }

    @Test
    fun `the patient list is cached for offline viewing`() = runTest {
        repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )
        server.patientsAnswer = ApiResult.Ok(
            listOf(LinkedPatient("mother@example.com", linkedAtMillis = 1_000, backupUpdatedAtMillis = 2_000)),
        )
        assertTrue(repo.patients() is CaregiverResult.Ok)
        assertEquals(listOf("mother@example.com"), repo.cachedPatients().map { it.email })
    }

    @Test
    fun `no backup yet is its own answer, not a server fault`() = runTest {
        repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )
        server.patientBackupAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
        val result = repo.patientSnapshot(LinkedPatient("mother@example.com", 1_000, null))
        assertEquals(CaregiverResult.Failed(SyncErrorKind.NO_BACKUP_THERE), result)
    }

    @Test
    fun `an expired caregiver token that cannot refresh asks for a sign-in`() = runTest {
        repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )
        server.patientsAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        server.refreshAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(CaregiverResult.NeedsSignIn, repo.patients())
        assertNull(settings.caregiverToken())
        // The email stays, so the sign-in form can be pre-filled.
        assertEquals("daughter@example.com", settings.caregiverEmail())
    }

    @Test
    fun `signing out as a caregiver forgets the session and the saved copies`() = runTest {
        repo.signInCaregiver(
            address = "https://backup.example.com",
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )
        cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null)))
        cache.saveBackup("mother@example.com", "{}")

        repo.signOutCaregiver()

        // The session is revoked on the server too, not just forgotten here.
        assertEquals("logout:server-token", server.calls.last())
        assertNull(repo.caregiverSession())
        assertTrue(repo.cachedPatients().isEmpty())
        assertNull(cache.backup("mother@example.com"))
    }
}

/** The server, answering from a script. Answers not scripted default to "it worked". */
private class FakeCaregiverServer : CaregiverServer {
    val calls = mutableListOf<String>()
    var signInAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var registerAnswer: ApiResult<String> = ApiResult.Ok("server-token")
    var refreshAnswer: ApiResult<String> = ApiResult.Ok("refreshed-token")
    val linksAnswers = ArrayDeque<ApiResult<CaregiverLinks>>()
    var revokeAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var patientsAnswer: ApiResult<List<LinkedPatient>> = ApiResult.Ok(emptyList())
    var patientBackupAnswer: ApiResult<JSONObject> = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)

    override suspend fun register(email: String, password: String): ApiResult<String> {
        calls += "register:$email"
        return registerAnswer
    }

    override suspend fun signIn(email: String, password: String): ApiResult<String> {
        calls += "signin:$email"
        return signInAnswer
    }

    override suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String?,
        replaceExisting: Boolean,
    ): ApiResult<String> {
        calls += "google"
        return ApiResult.Ok("server-token")
    }

    override suspend fun refreshToken(token: String): ApiResult<String> {
        calls += "refresh:$token"
        return refreshAnswer
    }

    override suspend fun logout(token: String): ApiResult<Unit> {
        calls += "logout:$token"
        return ApiResult.Ok(Unit)
    }

    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> = ApiResult.Ok(null)
    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> = ApiResult.Ok(0)
    override suspend fun download(token: String): ApiResult<JSONObject> =
        ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
    override suspend fun deleteBackup(token: String): ApiResult<Unit> = ApiResult.Ok(Unit)
    override suspend fun deleteAccount(token: String): ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite> {
        calls += "invite:$token:$role"
        return ApiResult.Ok(CaregiverInvite("K7QX-4M2P", expiresAtMillis = 1_800_000_000_000, role = role))
    }

    override suspend fun cancelInvite(token: String, role: LinkRole): ApiResult<Unit> {
        calls += "cancelInvite:$token:$role"
        return ApiResult.Ok(Unit)
    }

    override suspend fun redeemInvite(token: String, code: String): ApiResult<RedeemResult> {
        calls += "redeem:$code"
        return ApiResult.Ok(RedeemResult("mother@example.com", linkedAtMillis = 1_000))
    }

    override suspend fun linkedPatients(token: String): ApiResult<List<LinkedPatient>> {
        calls += "patients:$token"
        return patientsAnswer
    }

    override suspend fun patientBackup(token: String, patientEmail: String): ApiResult<JSONObject> {
        calls += "patientBackup:$patientEmail"
        return patientBackupAnswer
    }

    override suspend fun caregiverLinks(token: String): ApiResult<CaregiverLinks> {
        calls += "links:$token"
        return linksAnswers.removeFirstOrNull() ?: ApiResult.Ok(CaregiverLinks())
    }

    override suspend fun revokeCaregiver(token: String, email: String): ApiResult<Unit> {
        calls += "revoke:$email"
        return revokeAnswer
    }

    var proposalAnswer: ApiResult<String> = ApiResult.Ok("proposal-1")
    var acceptAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun sendProposal(
        token: String,
        patientEmail: String,
        proposal: com.physiosaathi.domain.DoctorProposal,
    ): ApiResult<String> {
        calls += "sendProposal:$patientEmail:${proposal.exercises.size}"
        return proposalAnswer
    }

    override suspend fun sentProposals(
        token: String,
        patientEmail: String,
    ): ApiResult<List<com.physiosaathi.domain.StoredProposal>> {
        calls += "sentProposals:$patientEmail"
        return ApiResult.Ok(emptyList())
    }

    override suspend fun pendingProposals(
        token: String,
    ): ApiResult<List<com.physiosaathi.domain.StoredProposal>> {
        calls += "pendingProposals:$token"
        return ApiResult.Ok(emptyList())
    }

    override suspend fun acceptProposal(token: String, proposalId: String): ApiResult<Unit> {
        calls += "accept:$proposalId"
        return acceptAnswer
    }

    override suspend fun declineProposal(token: String, proposalId: String): ApiResult<Unit> {
        calls += "decline:$proposalId"
        return ApiResult.Ok(Unit)
    }
}

private class MemoryCaregiverCache : CaregiverCache {
    private var patients: List<LinkedPatient> = emptyList()
    private val backups = mutableMapOf<String, CachedBackup>()

    override suspend fun savePatients(patients: List<LinkedPatient>) {
        this.patients = patients
    }

    override suspend fun patients(): List<LinkedPatient> = patients

    override suspend fun saveBackup(patientEmail: String, rawJson: String) {
        backups[patientEmail] = CachedBackup(rawJson, fetchedAtMillis = 42)
    }

    override suspend fun backup(patientEmail: String): CachedBackup? = backups[patientEmail]

    override suspend fun clear() {
        patients = emptyList()
        backups.clear()
    }
}
