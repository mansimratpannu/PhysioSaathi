package com.physiosaathi.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseOptions
import com.physiosaathi.BuildConfig
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Patients, doctors and family members deleting their accounts, through the real Firebase libraries and
 * the real rules: what the libraries answer to a wrong password or another Google account is
 * not something a fake can vouch for.
 *
 * Only ever against Google's emulators on the developer's own computer, and skipped in a build
 * that does not name one. See "Trying the app without the live project" in FIREBASE_SETUP.md.
 */
@RunWith(AndroidJUnit4::class)
class DeleteAccountEmulatorTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val run = UUID.randomUUID().toString().take(8)
    private val folder = File(context.cacheDir, "caregiver-$run")
    private val cache = FileCaregiverCache(folder)
    private val settings = SettingsRepository(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("test-$run") },
    )
    private val patient = FirebaseServer(context, CloudRole.PATIENT)
    private val follower = FirebaseServer(context, CloudRole.CAREGIVER)
    private val repo = CaregiverRepository(
        settings,
        cache,
        apiFactory = { if (it == CloudRole.PATIENT) patient else follower },
        encryptToken = { it },
        decryptToken = { it },
    )

    private val database = Room.inMemoryDatabaseBuilder(context, PhysioDatabase::class.java).build()
    private val records = SyncRepository(database.backupDao(), settings, apiFactory = { patient })

    private val patientEmail = "patient-$run@example.com"
    private val doctorEmail = "doctor-$run@example.com"

    @Before
    fun onlyAgainstTheEmulators() = assumeTrue(BuildConfig.FIREBASE_EMULATOR_HOST.isNotEmpty())

    @After
    fun signOut() {
        if (BuildConfig.FIREBASE_EMULATOR_HOST.isEmpty()) return
        runBlocking { listOf(patient, follower).forEach { server -> server.liveSession()?.let { server.logout(it) } } }
        folder.deleteRecursively()
        database.close()
    }

    private fun <T> ApiResult<T>.ok(): T = if (this is ApiResult.Ok) value else throw AssertionError("$this")
    private fun <T> CaregiverResult<T>.good(): T = if (this is CaregiverResult.Ok) value else throw AssertionError("$this")
    private fun password(email: String, typed: String = PASSWORD) = ServerCredential.Password(email, typed)

    /** What the Google sheet would hand over. The Auth emulator takes the claims unsigned. */
    private fun google(name: String) = ServerCredential.Google(
        JSONObject().put("sub", "$name-$run").put("email", "$name-$run@gmail.com").put("email_verified", true).toString(),
    )

    /** The Auth emulator's own way in, for what a person does in their mailbox or on another phone. */
    private fun auth(call: String, body: JSONObject) {
        val project = FirebaseOptions.fromResource(context)!!.projectId
        val url = URL("http://${BuildConfig.FIREBASE_EMULATOR_HOST}:9099/identitytoolkit.googleapis.com/v1/projects/$project/$call")
        (url.openConnection() as HttpURLConnection).run {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer owner")
            setRequestProperty("Content-Type", "application/json")
            outputStream.use { it.write(body.toString().toByteArray()) }
            assertEquals(200, responseCode)
        }
    }

    private suspend fun signUpPatient(): String {
        val uid = patient.register(patientEmail, PASSWORD).ok()
        patient.saveAccountEntry(uid, AccountRole.PATIENT, "Mansi").ok()
        auth("accounts:update", JSONObject().put("localId", uid).put("emailVerified", true))
        settings.setOwnerUid(uid)
        return uid
    }

    /** A doctor the patient has accepted, who has sent a plan and has a copy of the patient here. */
    private suspend fun linkedDoctor(): String {
        val patientUid = signUpPatient()
        val uid = follower.register(doctorEmail, PASSWORD).ok()
        follower.saveAccountEntry(uid, AccountRole.DOCTOR, "Dr Rao").ok()
        auth("accounts:update", JSONObject().put("localId", uid).put("emailVerified", true))
        repo.adoptSession(doctorEmail, uid)
        repo.sendRequest(FoundPatient(patient.shareId(patientUid).ok()!!)).good()
        patient.acceptRequest(patientUid, uid).ok()
        assertEquals(1, repo.patients().good().size)
        repo.sendPlan(patientEmail, DoctorPlan(note = "Slowly"), afterRev = 0).good()
        repo.doctorShareId().good()
        return uid
    }

    @Test
    fun a_doctor_goes_and_the_patient_keeps_the_plan() = runBlocking {
        val uid = linkedDoctor()
        assertEquals(CaregiverRepository.AccountToDelete(AccountRole.DOCTOR, true), repo.accountToDelete().good())

        assertEquals(
            CaregiverResult.Failed(SyncErrorKind.SIGN_IN_REFUSED),
            repo.deleteAccount(password(doctorEmail, "not-the-password")),
        )
        assertEquals("a wrong password does not log them out", uid, follower.liveSession())
        assertEquals(1, repo.patients().good().size)

        repo.deleteAccount(password(doctorEmail)).good()

        assertNull(follower.liveSession())
        assertNull(repo.caregiverSession())
        assertTrue(repo.cachedPatients().isEmpty())
        assertFalse(folder.exists())
        assertEquals(ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), follower.signIn(doctorEmail, PASSWORD))

        assertTrue("nobody is linked any more", repo.links().good().links.isEmpty())
        val plan = repo.doctorPlan().good()
        assertEquals("Slowly", plan?.plan?.note)
        assertEquals("Dr Rao", plan?.doctorName)
        repo.confirmPlan(1).good()
    }

    @Test
    fun a_deletion_that_lost_only_the_login_is_finished_by_asking_again() = runBlocking {
        val uid = linkedDoctor()
        // Everything but the last step, as when the connection drops right before it.
        assertEquals(ApiResult.Ok(Unit), follower.deleteAccount(uid))
        follower.register(doctorEmail, PASSWORD).ok().let { repo.adoptSession(doctorEmail, it) }
        assertNull("a login with nothing behind it", follower.accountEntry(follower.liveSession()!!).ok())

        assertNotNull(repo.accountToDelete().good())
        repo.deleteAccount(password(doctorEmail)).good()
        assertNull(follower.liveSession())
        assertEquals(ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), follower.signIn(doctorEmail, PASSWORD))
    }

    @Test
    fun an_account_deleted_on_another_phone_is_forgotten_on_this_one() = runBlocking {
        val uid = linkedDoctor()
        auth("accounts:delete", JSONObject().put("localId", uid))

        repo.deleteAccount(password(doctorEmail)).good()
        assertNull(repo.caregiverSession())
        assertFalse(folder.exists())
    }

    @Test
    fun a_family_member_with_google_has_to_choose_the_same_account() = runBlocking {
        val patientUid = signUpPatient()
        val invite = patient.createInvite(patientUid, LinkRole.CAREGIVER).ok()
        repo.signInCaregiver("daughter-$run@gmail.com", google("daughter")).good()
        val uid = follower.liveSession()
        repo.redeem(invite.code).good()
        repo.patients().good()
        assertEquals(CaregiverRepository.AccountToDelete(AccountRole.FAMILY, false), repo.accountToDelete().good())

        val other = CaregiverResult.Failed(SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT)
        assertEquals("one nobody has used here", other, repo.deleteAccount(google("stranger")))
        patient.logout(patientUid)
        val sonUid = patient.signInWithGoogle(google("son").idToken).ok()
        assertEquals("one with an account of its own", other, repo.deleteAccount(google("son")))
        assertEquals("and they are still who they were", uid, follower.liveSession())
        assertEquals(1, repo.patients().good().size)

        repo.deleteAccount(google("daughter")).good()
        assertNull(follower.liveSession())
        assertTrue(repo.cachedPatients().isEmpty())

        assertEquals("the other account is untouched", sonUid, patient.refreshToken(sonUid).ok())
        patient.logout(sonUid)
        patient.signIn(patientEmail, PASSWORD).ok()
        assertTrue(repo.links().good().links.isEmpty())
    }

    @Test
    fun a_patient_with_a_password_and_a_doctor_goes() = runBlocking {
        val doctorUid = linkedDoctor()
        val uid = patient.liveSession()!!
        assertTrue(records.forceUpload() is SyncOutcome.UploadedAt)
        patient.listEmail(uid).ok()

        assertEquals(
            SyncOutcome.Failed(SyncErrorKind.SIGN_IN_REFUSED),
            records.deleteAccount(password(patientEmail, "not-the-password")),
        )
        assertEquals("a wrong password does not log them out", uid, patient.liveSession())
        assertNotNull(patient.backupUpdatedAt(uid).ok())

        assertEquals(SyncOutcome.AccountDeleted, records.deleteAccount(password(patientEmail)))
        assertNull(patient.liveSession())
        assertEquals(ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), patient.signIn(patientEmail, PASSWORD))
        assertEquals("the doctor is untouched", doctorUid, follower.liveSession())
        assertTrue("and no longer has them", repo.patients().good().isEmpty())
    }

    @Test
    fun a_patient_with_google_has_to_choose_the_same_account() = runBlocking {
        val uid = patient.signInWithGoogle(google("mansi").idToken).ok()
        patient.saveAccountEntry(uid, AccountRole.PATIENT, "Mansi").ok()
        settings.setOwnerUid(uid)

        val other = SyncOutcome.Failed(SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT)
        assertEquals("one nobody has used here", other, records.deleteAccount(google("stranger")))
        val sonUid = follower.signInWithGoogle(google("son").idToken).ok()
        assertEquals("one with an account of its own", other, records.deleteAccount(google("son")))
        assertEquals("and they are still who they were", uid, patient.liveSession())
        assertNotNull(patient.accountEntry(uid).ok())

        assertEquals(SyncOutcome.AccountDeleted, records.deleteAccount(google("mansi")))
        assertNull(patient.liveSession())
        assertEquals("the other account is untouched", sonUid, follower.refreshToken(sonUid).ok())
    }

    @Test
    fun a_patients_account_deleted_on_another_phone_is_forgotten_on_this_one() = runBlocking {
        val uid = signUpPatient()
        auth("accounts:delete", JSONObject().put("localId", uid))
        assertEquals(SyncOutcome.AccountDeleted, records.deleteAccount(password(patientEmail)))
        assertNull(patient.liveSession())
    }

    @Test
    fun a_patient_who_follows_somebody_cannot_lose_their_own_records_here() = runBlocking {
        val uid = signUpPatient()
        repo.signInCaregiver(patientEmail, password(patientEmail)).good()

        val refused = CaregiverResult.Failed(SyncErrorKind.ACCOUNT_IS_A_PATIENTS)
        assertEquals(refused, repo.accountToDelete())
        assertEquals(refused, repo.deleteAccount(password(patientEmail)))
        assertNotNull(patient.accountEntry(uid).ok())
    }

    private companion object {
        const val PASSWORD = "chardikala-7"
    }
}
