package com.physiosaathi.sync

import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.testing.MemoryPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Family links against a fake cloud.
 *
 * What matters most here is separation: the family member's session must never land in
 * the backup token's place (or this phone would back up into their account), inviting
 * must respect the patient's backup switch, and a token that runs out is refreshed or
 * reported as needing a sign-in -- never as a bare refusal.
 *
 * Parsing a fetched backup needs Android's org.json, which plain JVM tests do not have,
 * so the snapshot success path is exercised on a device/CI, not here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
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
        settings.setCloudConnected(true)
    }

    // ----- the patient side ---------------------------------------------------------------

    @Test
    fun `inviting needs the backup connection and the patient's permission`() = runTest {
        assertEquals(CaregiverResult.NotConnected, repo.createInvite())
        connectBackup()
        settings.setBackupAllowed(false)
        assertEquals(CaregiverResult.NotConnected, repo.createInvite())
        // Nothing was sent to the cloud in either case.
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `links use the live sign-in without asking for a password`() = runTest {
        connectBackup()
        server.session = "stored-token"
        val result = repo.links()
        assertTrue(result is CaregiverResult.Ok)
        assertEquals(listOf("links:stored-token"), server.calls)
    }

    @Test
    fun `a refused sign-in is refreshed once and tried again`() = runTest {
        server.session = "stored-token"
        server.linksAnswers += ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertTrue(repo.links() is CaregiverResult.Ok)
        assertEquals(listOf("links:stored-token", "refresh:stored-token", "links:stored-token"), server.calls)
    }

    @Test
    fun `a sign-in that cannot be refreshed asks for a new one`() = runTest {
        server.session = "dead-token"
        server.linksAnswers += ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        server.refreshAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(CaregiverResult.NeedsSignIn, repo.links())
    }

    @Test
    fun `nobody can be invited to records that are not the signed-in person's`() = runTest {
        server.session = "somebody-else"
        settings.setOwnerUid("the-patient")

        assertEquals(CaregiverResult.Failed(SyncErrorKind.SIGNED_OUT), repo.createInvite())
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `with no token and no credential the screen is told to ask`() = runTest {
        connectBackup()
        assertEquals(CaregiverResult.NeedsSignIn, repo.links())
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a patient password sign-in never registers`() = runTest {
        connectBackup()
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val result = repo.createInvite(credential = ServerCredential.Password("me@example.com", "a-password"))
        assertEquals(CaregiverResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), result)
        assertEquals(listOf("signin:me@example.com"), server.calls)
    }

    // ----- IDs and requests ---------------------------------------------------------------

    @Test
    fun `an ID is fetched once and then read from the phone`() = runTest {
        connectBackup()
        server.session = "stored-token"
        server.shareIdAnswer = ApiResult.Ok(ShareId.EXAMPLE)

        assertEquals(CaregiverResult.Ok(ShareId.EXAMPLE), repo.patientShareId())
        assertEquals(CaregiverResult.Ok(ShareId.EXAMPLE), repo.patientShareId())
        assertEquals(listOf("shareId:stored-token"), server.calls)
    }

    @Test
    fun `the next person on this phone does not get the last one's ID`() = runTest {
        settings.setOwnerUid("mother")
        settings.setShareId(ShareId.EXAMPLE)
        settings.setOwnerUid("mother")
        assertEquals("the same person keeps it", ShareId.EXAMPLE, settings.shareId.first())

        settings.setOwnerUid("father")
        assertNull(settings.shareId.first())

        settings.setCaregiverSession("rao@example.com", "enc:a")
        settings.setCaregiverShareId("DR-2222-2222")
        settings.setCaregiverSession("other@example.com", "enc:b")
        assertNull(settings.caregiverShareId())
    }

    @Test
    fun `accepting a doctor needs the backup, declining one does not`() = runTest {
        connectBackup()
        server.session = "stored-token"
        settings.setBackupAllowed(false)

        assertEquals(CaregiverResult.NotConnected, repo.acceptRequest(request()))
        assertTrue(server.calls.isEmpty())
        assertEquals(CaregiverResult.Ok(Unit), repo.declineRequest(request()))
        assertEquals(listOf("declineRequest:doctor-uid"), server.calls)

        settings.setBackupAllowed(true)
        assertEquals(CaregiverResult.Ok(Unit), repo.acceptRequest(request()))
        assertEquals("acceptRequest:doctor-uid", server.calls.last())
    }

    @Test
    fun `declining a request that was taken back is as good as declined`() = runTest {
        connectBackup()
        server.session = "stored-token"
        server.declineRequestAnswer = ApiResult.Failed(SyncErrorKind.REQUEST_GONE)
        assertEquals(CaregiverResult.Ok(Unit), repo.declineRequest(request()))

        server.acceptRequestAnswer = ApiResult.Failed(SyncErrorKind.REQUEST_GONE)
        assertEquals(CaregiverResult.Failed(SyncErrorKind.REQUEST_GONE), repo.acceptRequest(request()))
    }

    @Test
    fun `what a doctor types is an email address, an ID or neither`() {
        assertEquals(PatientQuery.ById(ShareId.EXAMPLE), PatientQuery.parse("pt 7k4m 2qxx"))
        assertEquals(PatientQuery.ByEmail("mansi@example.com"), PatientQuery.parse(" Mansi@Example.com "))
        listOf("PT-7K4M-2QXY", "DR-2222-2222", "mansi@", "mansi@example", "mansi", "").forEach {
            assertNull(it, PatientQuery.parse(it))
        }
    }

    @Test
    fun `an email address is listed once for each person, and tried again until it is verified`() = runTest {
        connectBackup()
        server.session = "stored-token"
        server.listEmailAnswer = ApiResult.Failed(SyncErrorKind.EMAIL_NOT_VERIFIED)
        assertEquals(CaregiverResult.Failed(SyncErrorKind.EMAIL_NOT_VERIFIED), repo.listEmail())

        server.listEmailAnswer = ApiResult.Ok(Unit)
        repeat(3) { assertEquals(CaregiverResult.Ok(Unit), repo.listEmail()) }
        assertEquals(2, server.calls.count { it.startsWith("listEmail") })

        settings.setOwnerUid("father")
        assertFalse("the next person on this phone is not listed yet", settings.emailListed())
    }

    @Test
    fun `a doctor invite is created for the doctor role`() = runTest {
        connectBackup()
        server.session = "stored-token"
        val result = repo.createInvite(LinkRole.DOCTOR)
        assertTrue(result is CaregiverResult.Ok)
        assertEquals(LinkRole.DOCTOR, (result as CaregiverResult.Ok).value.role)
        assertEquals(listOf("invite:stored-token:DOCTOR"), server.calls)
    }

    @Test
    fun `the doctor's plan is fetched and confirmed with the live sign-in, never a password`() = runTest {
        connectBackup()
        assertEquals(CaregiverResult.NeedsSignIn, repo.doctorPlan())
        assertTrue(server.calls.isEmpty())

        server.session = "stored-token"
        val sent = StoredPlan(rev = 3, plan = DoctorPlan(note = "Rest today"), doctorName = "Dr Rao")
        server.planAnswer = ApiResult.Ok(sent)
        assertEquals(CaregiverResult.Ok(sent), repo.doctorPlan())
        assertEquals(CaregiverResult.Ok(Unit), repo.confirmPlan(3))
        assertEquals(listOf("ownPlan:stored-token", "confirmPlan:3"), server.calls)
    }

    @Test
    fun `removing somebody already gone is a success`() = runTest {
        connectBackup()
        server.session = "stored-token"
        server.revokeAnswer = ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
        assertEquals(CaregiverResult.Ok(Unit), repo.revoke("family@example.com"))
    }

    // ----- the family member side -----------------------------------------------------------

    @Test
    fun `caregiver sign-in keeps its own session and never touches the patient's`() = runTest {
        settings.setOwnerUid("the-patient")
        settings.setSession(AccountRole.PATIENT)

        val result = repo.signInCaregiver(
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )

        assertEquals(CaregiverResult.Ok("daughter@example.com"), result)
        assertEquals("enc:server-token", settings.caregiverToken())
        assertEquals("daughter@example.com", settings.caregiverEmail())
        // Whose records these are, and who the app is open as, are exactly as they were.
        assertEquals("the-patient", settings.ownerUid())
        assertEquals(AccountRole.PATIENT, settings.accountRole())
    }

    @Test
    fun `a new family member gets an entry, and a doctor keeps theirs`() = runTest {
        val her = ServerCredential.Password("daughter@example.com", "her-password")
        repo.signInCaregiver("daughter@example.com", her)
        assertEquals(AccountRole.FAMILY, server.entry?.role)

        server.entry = AccountEntry(AccountRole.DOCTOR, "Dr Singh")
        repo.signInCaregiver("daughter@example.com", her)
        assertEquals(AccountEntry(AccountRole.DOCTOR, "Dr Singh"), server.entry)
    }

    @Test
    fun `a doctor taking over from a family member does not see the saved copies`() = runTest {
        repo.adoptSession("daughter@example.com", "t1")
        cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null)))
        repo.adoptSession("daughter@example.com", "t1")
        assertEquals("the same person keeps them", 1, repo.cachedPatients().size)

        repo.adoptSession("doctor@example.com", "t2")
        assertTrue(repo.cachedPatients().isEmpty())
    }

    @Test
    fun `a caregiver password sign-in never registers quietly`() = runTest {
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val result = repo.signInCaregiver(
            email = "typo@example.com",
            credential = ServerCredential.Password("typo@example.com", "a-password"),
        )
        assertEquals(CaregiverResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), result)
        assertEquals(listOf("signin:typo@example.com"), server.calls)
        assertNull(settings.caregiverEmail())
    }

    @Test
    fun `creating a caregiver account says so when the email is taken by somebody else`() = runTest {
        server.registerAnswer = ApiResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER)
        server.signInAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        val result = repo.signInCaregiver(
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
            createAccount = true,
        )
        assertEquals(CaregiverResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER), result)
        assertEquals(listOf("register:daughter@example.com", "signin:daughter@example.com"), server.calls)

        // With the right password they are simply signed in to it.
        server.signInAnswer = ApiResult.Ok("server-token")
        assertTrue(
            repo.signInCaregiver(
                email = "daughter@example.com",
                credential = ServerCredential.Password("daughter@example.com", "her-password"),
                createAccount = true,
            ) is CaregiverResult.Ok,
        )
    }

    @Test
    fun `redeeming normalises the code and a malformed code never leaves the phone`() = runTest {
        repo.signInCaregiver(
            email = "daughter@example.com",
            credential = ServerCredential.Password("daughter@example.com", "her-password"),
        )
        val result = repo.redeem(" abcd-efgh-jklm-npqr-stuv-wxyz-23 ")
        assertTrue(result is CaregiverResult.Ok)
        assertTrue(server.calls.contains("redeem:ABCDEFGHJKLMNPQRSTUVWXYZ23"))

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

    // ----- deleting a doctor's or family member's account ---------------------------------------

    private val again = ServerCredential.Password("rao@example.com", "his-password")

    private suspend fun signedInAs(role: AccountRole?) {
        server.session = "server-token"
        server.entry = role?.let { AccountEntry(it, "Dr Rao") }
        settings.setCaregiverSession("rao@example.com", "enc:server-token")
        settings.setCaregiverShareId("DR-2222-2222")
        cache.savePatients(listOf(LinkedPatient("mother@example.com", 1_000, null)))
        cache.saveBackup("mother@example.com", "{}")
    }

    private suspend fun assertNothingForgotten() {
        assertEquals("rao@example.com", repo.caregiverSession()?.email)
        assertEquals(1, repo.cachedPatients().size)
        assertTrue(cache.backup("mother@example.com") != null)
    }

    @Test
    fun `deleting the account asks who it is first and forgets everything last`() = runTest {
        signedInAs(AccountRole.DOCTOR)
        server.whileDeleting = { assertNothingForgotten() }

        assertEquals(CaregiverResult.Ok(Unit), repo.deleteAccount(again))

        assertEquals(
            listOf("confirm:server-token:Password(email=rao@example.com)", "deleteAccount:server-token"),
            server.calls.filterNot { it.startsWith("logout") },
        )
        assertNull(repo.caregiverSession())
        assertNull(settings.caregiverToken())
        assertNull(settings.caregiverShareId())
        assertTrue(repo.cachedPatients().isEmpty())
        assertNull(cache.backup("mother@example.com"))
    }

    @Test
    fun `whoever cannot prove who they are deletes nothing and stays signed in`() = runTest {
        signedInAs(AccountRole.FAMILY)
        for (kind in listOf(SyncErrorKind.SIGN_IN_REFUSED, SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT, SyncErrorKind.OFFLINE)) {
            server.identityAnswer = ApiResult.Failed(kind)
            assertEquals(CaregiverResult.Failed(kind), repo.deleteAccount(again))
        }
        assertTrue(server.calls.none { it.startsWith("deleteAccount") || it.startsWith("logout") })
        assertNothingForgotten()
    }

    @Test
    fun `a deletion that stopped half way keeps the session and can be finished`() = runTest {
        signedInAs(AccountRole.DOCTOR)
        server.deleteAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        assertEquals(CaregiverResult.Failed(SyncErrorKind.DELETE_UNFINISHED), repo.deleteAccount(again))
        assertNothingForgotten()

        // The entry went before the login did, so there is no role left to read.
        server.entry = null
        assertTrue(repo.accountToDelete() is CaregiverResult.Ok)
        server.deleteAnswer = ApiResult.Ok(Unit)
        assertEquals(CaregiverResult.Ok(Unit), repo.deleteAccount(again))
        assertNull(repo.caregiverSession())
    }

    @Test
    fun `an account that turns out to be gone already is only forgotten here`() = runTest {
        signedInAs(AccountRole.DOCTOR)
        server.identityAnswer = ApiResult.Ok(false)

        assertEquals(CaregiverResult.Ok(Unit), repo.deleteAccount(again))
        assertTrue(server.calls.none { it.startsWith("deleteAccount") })
        assertNull(repo.caregiverSession())
        assertTrue(repo.cachedPatients().isEmpty())
    }

    @Test
    fun `a patient's own account is never deleted from the family side`() = runTest {
        val refused = CaregiverResult.Failed(SyncErrorKind.ACCOUNT_IS_A_PATIENTS)
        signedInAs(AccountRole.PATIENT)
        assertEquals(refused, repo.accountToDelete())
        assertEquals(refused, repo.deleteAccount(again))

        // Marked as family, from before there were roles, but with somebody's records in it.
        signedInAs(AccountRole.FAMILY)
        server.savedAnswer = ApiResult.Ok(1_800_000_000_000)
        assertEquals(refused, repo.accountToDelete())
        assertEquals(refused, repo.deleteAccount(again))

        // Not knowing is not a yes.
        server.savedAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        assertEquals(CaregiverResult.Failed(SyncErrorKind.OFFLINE), repo.deleteAccount(again))

        assertTrue(server.calls.none { it.startsWith("deleteAccount") })
        assertNothingForgotten()
    }

    @Test
    fun `leaving the page half way does not leave their copies behind`() = runTest {
        signedInAs(AccountRole.FAMILY)
        val answer = CompletableDeferred<Unit>()
        server.whileDeleting = { answer.await() }
        val page = launch { repo.deleteAccount(again) }
        runCurrent()
        assertTrue(server.calls.contains("deleteAccount:server-token"))
        page.cancel()
        answer.complete(Unit)
        page.join()

        assertNull(repo.caregiverSession())
        assertTrue(repo.cachedPatients().isEmpty())
    }
}

/** The cloud, answering from a script. Answers not scripted default to "it worked". */
private fun request(declinedAt: Long? = null) = LinkRequest(
    doctorUid = "doctor-uid",
    doctorShareId = "DR-2222-2222",
    doctorName = "Dr Rao",
    doctorEmail = "rao@example.com",
    patientUid = "patient-uid",
    patientShareId = ShareId.EXAMPLE,
    sentAtMillis = 1_000,
    declinedAtMillis = declinedAt,
)

private class FakeCaregiverServer : CaregiverServer {
    val calls = mutableListOf<String>()

    /** The Firebase sign-in being held, which is what the patient side goes by. */
    var session: String? = null
    override fun liveSession(): String? = session

    var entry: AccountEntry? = null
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
        return signInAnswer.also { if (it is ApiResult.Ok) session = it.value }
    }

    override suspend fun accountEntry(token: String): ApiResult<AccountEntry?> = ApiResult.Ok(entry)
    override suspend fun saveAccountEntry(token: String, role: AccountRole, name: String): ApiResult<Unit> {
        entry = AccountEntry(role, name)
        return ApiResult.Ok(Unit)
    }
    override suspend fun sendPasswordReset(email: String): ApiResult<Unit> = ApiResult.Ok(Unit)
    override suspend fun changePassword(token: String, current: String, new: String): ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun signInWithGoogle(idToken: String): ApiResult<String> {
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

    var savedAnswer: ApiResult<Long?> = ApiResult.Ok(null)
    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> = savedAnswer
    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> = ApiResult.Ok(0)
    override suspend fun download(token: String): ApiResult<JSONObject> =
        ApiResult.Failed(SyncErrorKind.NO_BACKUP_THERE)
    override suspend fun deleteBackup(token: String): ApiResult<Unit> = ApiResult.Ok(Unit)

    var deleteAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    override suspend fun deleteAccount(token: String): ApiResult<Unit> {
        calls += "deleteAccount:$token"
        whileDeleting()
        return deleteAnswer.also { if (it is ApiResult.Ok) session = null }
    }
    var whileDeleting: suspend () -> Unit = {}

    override fun hasPassword(token: String): Boolean = true
    var identityAnswer: ApiResult<Boolean> = ApiResult.Ok(true)
    override suspend fun confirmIdentity(token: String, credential: ServerCredential): ApiResult<Boolean> {
        calls += "confirm:$token:$credential"
        return identityAnswer
    }

    override suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite> {
        calls += "invite:$token:$role"
        return ApiResult.Ok(CaregiverInvite("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-23", expiresAtMillis = 1_800_000_000_000, role = role))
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

    var planAnswer: ApiResult<StoredPlan?> = ApiResult.Ok(null)

    override suspend fun patientPlan(token: String, patientEmail: String): ApiResult<StoredPlan?> {
        calls += "patientPlan:$patientEmail"
        return planAnswer
    }

    override suspend fun sendPlan(
        token: String, patientEmail: String, plan: DoctorPlan, afterRev: Int,
    ): ApiResult<StoredPlan> {
        calls += "sendPlan:$patientEmail:$afterRev"
        return ApiResult.Ok(StoredPlan(afterRev + 1, plan))
    }

    override suspend fun ownPlan(token: String): ApiResult<StoredPlan?> {
        calls += "ownPlan:$token"
        return planAnswer
    }

    override suspend fun confirmPlan(token: String, rev: Int): ApiResult<Unit> {
        calls += "confirmPlan:$rev"
        return ApiResult.Ok(Unit)
    }

    var shareIdAnswer: ApiResult<String?> = ApiResult.Ok(null)
    var sendAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var sentRequestsAnswer: ApiResult<List<LinkRequest>> = ApiResult.Ok(emptyList())
    var withdrawAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var waitingAnswer: ApiResult<List<LinkRequest>> = ApiResult.Ok(emptyList())
    var acceptRequestAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)
    var declineRequestAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    override suspend fun shareId(token: String): ApiResult<String?> {
        calls += "shareId:$token"; return shareIdAnswer
    }

    var listEmailAnswer: ApiResult<Unit> = ApiResult.Ok(Unit)

    /** What a search finds, or null for the one patient there is, found by whatever was typed. */
    var findAnswer: ApiResult<FoundPatient>? = null

    override suspend fun listEmail(token: String): ApiResult<Unit> {
        calls += "listEmail:$token"; return listEmailAnswer
    }

    override suspend fun findPatient(token: String, query: PatientQuery): ApiResult<FoundPatient> {
        calls += "findPatient:$query"
        return findAnswer
            ?: ApiResult.Ok(FoundPatient(ShareId.EXAMPLE, (query as? PatientQuery.ByEmail)?.email))
    }

    override suspend fun sendRequest(token: String, patient: FoundPatient): ApiResult<Unit> {
        calls += "sendRequest:${patient.shareId}:${patient.email}"; return sendAnswer
    }

    override suspend fun sentRequests(token: String): ApiResult<List<LinkRequest>> {
        calls += "sentRequests:$token"; return sentRequestsAnswer
    }

    override suspend fun withdrawRequest(token: String, patientUid: String): ApiResult<Unit> {
        calls += "withdraw:$patientUid"; return withdrawAnswer
    }

    override suspend fun waitingRequests(token: String): ApiResult<List<LinkRequest>> {
        calls += "waitingRequests:$token"; return waitingAnswer
    }

    override suspend fun acceptRequest(token: String, doctorUid: String): ApiResult<Unit> {
        calls += "acceptRequest:$doctorUid"; return acceptRequestAnswer
    }

    override suspend fun declineRequest(token: String, doctorUid: String): ApiResult<Unit> {
        calls += "declineRequest:$doctorUid"; return declineRequestAnswer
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
