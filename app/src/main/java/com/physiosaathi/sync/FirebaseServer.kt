package com.physiosaathi.sync

import android.content.Context
import android.util.Log
import android.os.SystemClock
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.Timestamp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.physiosaathi.BuildConfig
import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRole
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Accounts, the patient's records and family/doctor sharing, on Firebase Auth + Firestore.
 *
 * This replaces the backup server the project used to run itself. There is no
 * server of ours now: authorisation is `firestore.rules` in the repository root,
 * and that file -- not this one -- is the security boundary. Everything here is
 * written as if the rules will refuse anything it should not do, because a
 * modified copy of the app could ask for anything.
 *
 * Two Firebase apps, one per [CloudRole]: Firebase Auth holds one signed-in user
 * per app, and the patient and a family member must be able to be signed in on
 * the same phone as different people without either session becoming the other.
 * The patient uses the default app; the family member or doctor a second app named
 * "caregiver", with its own Auth and Firestore instances over the same project.
 *
 * The "token" in every signature is the Firebase user id, a session marker. Each
 * call checks it still names this role's signed-in user; the rules do the rest.
 *
 * Data model (see firestore.rules for who may do what):
 *   users/{uid}                              {email, name, role, shareId, createdAt, updatedAt}
 *   shareIds/{PT-… or DR-…}                  {uid, role, createdAt}   see ShareId
 *   patientEmails/{email in small letters}   {uid, shareId, createdAt}   see PatientQuery
 *   users/{uid}/records/{profile|plan|day_…} the patient's records, see CloudRecords
 *   users/{uid}/backup/current               {updatedAt, formatVersion, encoding, hashes}
 *                                             what [records] holds and when it last changed
 *   users/{uid}/backup/current/chunks/{n}    {data: Blob}   gzipped snapshot, the layout
 *                                             before records: still read, never written
 *   users/{uid}/members/{memberUid}          {role, inviteHash, memberEmail, createdAt}
 *   users/{uid}/patients/{patientUid}        {role, inviteHash, patientEmail, createdAt}
 *                                             both with a name and shareId instead of the
 *                                             inviteHash when a request was accepted
 *   users/{uid}/requests/{doctorUid}         {doctorUid, doctorShareId, doctorName,
 *                                             doctorEmail, patientUid, patientShareId,
 *                                             status, createdAt, decidedAt}, and patientEmail
 *                                             when that is what the doctor searched for
 *   users/{uid}/plan/current                 {rev, planJson, doctorUid, doctorName,
 *                                             updatedAt, receivedRev, receivedAt}
 *                                             the doctor's plan, see PlanJson
 *   users/{uid}/proposals/{id}               from older versions of the app: only deleted
 *   users/{uid}/throttle/{kind}              {at}
 *   invites/{sha256(code)}                   {patientUid, patientEmail, role,
 *                                             createdAt, expiresAt, usedBy, usedAt}
 *
 * A build without google-services.json has no Firebase project: every call then
 * answers [SyncErrorKind.CLOUD_NOT_SET_UP] and the rest of the app works as
 * before. See FIREBASE_SETUP.md.
 */
class FirebaseServer(
    private val appContext: Context,
    private val role: CloudRole,
) : CaregiverServer {

    private val secureRandom = SecureRandom()

    /** The Firebase app for this role, or null when this build has no project. */
    private fun firebaseApp(): FirebaseApp? {
        if (!BuildConfig.FIREBASE_CONFIGURED) return null
        val options = FirebaseOptions.fromResource(appContext) ?: return null
        return try {
            when (role) {
                CloudRole.PATIENT ->
                    FirebaseApp.getApps(appContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
                        ?: FirebaseApp.initializeApp(appContext, options)
                CloudRole.CAREGIVER ->
                    FirebaseApp.getApps(appContext).firstOrNull { it.name == CAREGIVER_APP }
                        ?: FirebaseApp.initializeApp(appContext, options, CAREGIVER_APP)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun auth(): FirebaseAuth? = firebaseApp()?.let { app ->
        FirebaseAuth.getInstance(app).also { auth ->
            if (BuildConfig.FIREBASE_EMULATOR_HOST.isNotEmpty()) synchronized(emulatedAuth) {
                if (emulatedAuth.add(app.name)) auth.useEmulator(BuildConfig.FIREBASE_EMULATOR_HOST, 9099)
            }
        }
    }

    private fun firestore(): FirebaseFirestore? = firebaseApp()?.let { app ->
        FirebaseFirestore.getInstance(app).also { db ->
            // No offline cache: a backup snapshot must not linger in Firestore's
            // own on-device cache after sign-out or revocation. The app keeps
            // its own caregiver cache, which it knows how to clear.
            synchronized(configuredApps) {
                if (configuredApps.add(app.name)) {
                    runCatching {
                        if (BuildConfig.FIREBASE_EMULATOR_HOST.isNotEmpty()) {
                            db.useEmulator(BuildConfig.FIREBASE_EMULATOR_HOST, 8080)
                        }
                        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
                            .setPersistenceEnabled(false)
                            .build()
                    }
                }
            }
        }
    }

    /** The signed-in user, if [token] still names them. */
    private fun userFor(token: String): FirebaseUser? =
        auth()?.currentUser?.takeIf { it.uid == token }

    // ----- accounts -------------------------------------------------------------------

    override fun liveSession(): String? = auth()?.currentUser?.uid

    override suspend fun register(email: String, password: String): ApiResult<String> {
        val auth = auth() ?: return notSetUp()
        return try {
            val user = auth.createUserWithEmailAndPassword(email.trim(), password).await().user
                ?: return failed(SyncErrorKind.SERVER_PROBLEM)
            // Sharing needs a verified address (see firestore.rules); ask now so the
            // email is waiting when they first invite somebody.
            // Best-effort: emailProblem tries again, and says so, when it is needed.
            sendVerification(user)
            ApiResult.Ok(user.uid)
        } catch (e: Exception) {
            failed(
                when (e) {
                    is FirebaseAuthUserCollisionException -> SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER
                    else -> e.toKind(SyncErrorKind.SIGN_IN_REFUSED)
                },
            )
        }
    }

    override suspend fun signIn(email: String, password: String): ApiResult<String> {
        val auth = auth() ?: return notSetUp()
        return try {
            val user = auth.signInWithEmailAndPassword(email.trim(), password).await().user
                ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
            ApiResult.Ok(user.uid)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SIGN_IN_REFUSED))
        }
    }

    override suspend fun signInWithGoogle(idToken: String): ApiResult<String> {
        val auth = auth() ?: return notSetUp()
        return try {
            val user = auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await().user
                ?: return failed(SyncErrorKind.GOOGLE_REFUSED)
            ApiResult.Ok(user.uid)
        } catch (e: FirebaseAuthUserCollisionException) {
            // Firebase would not join Google to the password account holding this email.
            failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.GOOGLE_REFUSED))
        }
    }

    override suspend fun accountEntry(token: String): ApiResult<AccountEntry?> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val entry = db.collection(USERS).document(token).get(Source.SERVER).await()
            ApiResult.Ok(
                if (!entry.exists()) null
                else AccountEntry(AccountRole.fromWire(entry.getString("role")), entry.getString("name").orEmpty()),
            )
        } catch (e: Exception) {
            failed(e.toEntryKind())
        }
    }

    override suspend fun saveAccountEntry(token: String, role: AccountRole, name: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val ref = db.collection(USERS).document(token)
            val existing = ref.get(Source.SERVER).await()
            val entry = mutableMapOf<String, Any>(
                "email" to user.email.orEmpty(),
                "name" to name.trim().take(MAX_NAME),
                "role" to role.name,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (existing.getTimestamp("createdAt") == null) entry["createdAt"] = FieldValue.serverTimestamp()
            ref.set(entry, SetOptions.merge()).await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toEntryKind())
        }
    }

    override suspend fun shareId(token: String): ApiResult<String?> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        val entryRef = db.collection(USERS).document(token)
        var problem = SyncErrorKind.SERVER_PROBLEM
        repeat(SHARE_ID_TRIES) {
            try {
                val entry = entryRef.get(Source.SERVER).await()
                entry.getString("shareId")?.let { return ApiResult.Ok(it) }
                val role = AccountRole.fromWire(entry.getString("role")) ?: return ApiResult.Ok(null)
                val id = ShareId.generate(role, secureRandom::nextInt) ?: return ApiResult.Ok(null)
                val batch = db.batch()
                batch.set(
                    db.collection(SHARE_IDS).document(id),
                    mapOf("uid" to token, "role" to role.name, "createdAt" to FieldValue.serverTimestamp()),
                )
                batch.update(
                    entryRef,
                    mapOf(
                        "shareId" to id,
                        "email" to user.email.orEmpty(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
                batch.commit().await()
                return ApiResult.Ok(id)
            } catch (e: Exception) {
                problem = e.toEntryKind()
                // Refused means that ID is somebody's, or another phone has just made this
                // account's. Looking again settles which.
                val refused = (e as? FirebaseFirestoreException)?.code ==
                    FirebaseFirestoreException.Code.PERMISSION_DENIED
                if (!refused) return failed(problem)
            }
        }
        return failed(problem)
    }

    override suspend fun sendPasswordReset(email: String): ApiResult<Unit> {
        val auth = auth() ?: return notSetUp()
        return try {
            auth.sendPasswordResetEmail(email.trim()).await()
            ApiResult.Ok(Unit)
        } catch (e: FirebaseAuthInvalidUserException) {
            // Not said: it would tell a stranger which emails have accounts here.
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun changePassword(token: String, current: String, new: String): ApiResult<Unit> {
        if (auth() == null) return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            user.reauthenticate(EmailAuthProvider.getCredential(user.email.orEmpty(), current)).await()
            user.updatePassword(new).await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override fun hasPassword(token: String): Boolean =
        userFor(token)?.providerData.orEmpty().any { it.providerId == EmailAuthProvider.PROVIDER_ID }

    override suspend fun confirmIdentity(token: String, credential: ServerCredential): ApiResult<Boolean> {
        if (auth() == null) return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            user.reauthenticate(
                when (credential) {
                    is ServerCredential.Password ->
                        EmailAuthProvider.getCredential(credential.email.trim(), credential.password)
                    is ServerCredential.Google -> GoogleAuthProvider.getCredential(credential.idToken, null)
                },
            ).await()
            ApiResult.Ok(true)
        } catch (e: Exception) {
            val refused = e.toKind(
                if (credential is ServerCredential.Google) SyncErrorKind.GOOGLE_REFUSED
                else SyncErrorKind.SERVER_PROBLEM,
            )
            when {
                refused != SyncErrorKind.SIGN_IN_REFUSED -> failed(refused)
                // Firebase refuses a wrong password and an account that is gone alike.
                isGone(user) -> ApiResult.Ok(false)
                credential is ServerCredential.Google -> failed(
                    if (e.isOtherAccount()) SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT
                    else SyncErrorKind.GOOGLE_REFUSED,
                )
                else -> failed(refused)
            }
        }
    }

    /** Whether Firebase says outright that this account does not exist. Anything less is a no. */
    private suspend fun isGone(user: FirebaseUser): Boolean = try {
        user.reload().await()
        false
    } catch (e: FirebaseAuthInvalidUserException) {
        e.errorCode == "ERROR_USER_NOT_FOUND"
    } catch (e: Exception) {
        false
    }

    /** A sign-in that is good, but somebody else's: one with an account here, or one without. */
    private fun Exception.isOtherAccount(): Boolean = when (this) {
        is FirebaseAuthInvalidCredentialsException -> errorCode == "ERROR_USER_MISMATCH"
        is FirebaseAuthInvalidUserException -> errorCode == "ERROR_USER_NOT_FOUND"
        else -> false
    }

    override suspend fun refreshToken(token: String): ApiResult<String> {
        if (auth() == null) return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            user.getIdToken(true).await()
            runCatching { user.reload().await() }
            ApiResult.Ok(user.uid)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SIGN_IN_REFUSED))
        }
    }

    override suspend fun logout(token: String): ApiResult<Unit> {
        val auth = auth() ?: return notSetUp()
        if (auth.currentUser?.uid == token) auth.signOut()
        return ApiResult.Ok(Unit)
    }

    // ----- the patient's own backup -----------------------------------------------------

    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val meta = backupMeta(db, token).get(Source.SERVER).await()
            if (!meta.exists()) ApiResult.Ok(null)
            else ApiResult.Ok(meta.getTimestamp("updatedAt")?.toDate()?.time)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val documents = CloudRecords.split(snapshot)
            val hashes = CloudRecords.hashes(documents)
            val metaRef = backupMeta(db, token)
            val meta = metaRef.get(Source.SERVER).await()
            val stored = storedHashes(meta)
            val records = db.collection(USERS).document(token).collection(RECORDS)

            val changed = documents.filterKeys { stored[it] != hashes[it] }.entries.toList()
            // The last batch carries the meta document, so the new list of records only
            // appears once every record on it has been written. Earlier batches exist only
            // for a phone's first upload of a long history.
            val batches = changed.chunked(BATCH).ifEmpty { listOf(emptyList()) }
            batches.forEachIndexed { index, part ->
                val batch = db.batch()
                part.forEach { (id, json) -> batch.set(records.document(id), CloudRecords.toFirestore(json)) }
                if (index == batches.lastIndex) {
                    batch.set(throttle(db, token, "backup"), mapOf("at" to FieldValue.serverTimestamp()))
                    (stored.keys - documents.keys).forEach { batch.delete(records.document(it)) }
                    batch.set(
                        metaRef,
                        mapOf(
                            "updatedAt" to FieldValue.serverTimestamp(),
                            "formatVersion" to snapshot.optInt(Backup.Keys.FORMAT_VERSION, Backup.FORMAT),
                            "encoding" to CloudRecords.ENCODING,
                            "hashes" to hashes,
                        ),
                    )
                }
                batch.commit().await()
            }
            // The one-lump layout this replaces. Best-effort: nothing reads it any more.
            if (meta.getString("encoding") == SnapshotCodec.ENCODING) runCatching {
                metaRef.collection(CHUNKS).get(Source.SERVER).await().documents.forEach { it.reference.delete().await() }
            }
            // The server stamps the time, not the phone: read it back so the
            // comparison in Sync.decide is against Firestore's clock. Falling
            // back to the phone clock only if that read fails.
            val stamped = runCatching {
                metaRef.get(Source.SERVER).await().getTimestamp("updatedAt")?.toDate()?.time
            }.getOrNull()
            ApiResult.Ok(stamped ?: System.currentTimeMillis())
        } catch (e: Exception) {
            failed(
                // The rules allow one upload every 20 seconds, and refuse a second the same
                // way they refuse a stranger. The session was checked above, so it is this.
                when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> SyncErrorKind.TOO_SOON
                    else -> e.toKind(SyncErrorKind.SERVER_PROBLEM)
                },
            )
        }
    }

    /** What the last upload left in the cloud, by record. Empty for the older layout. */
    private fun storedHashes(meta: DocumentSnapshot): Map<String, String> =
        (meta.get("hashes") as? Map<*, *>).orEmpty()
            .entries.associate { (id, hash) -> id.toString() to hash.toString() }

    /** The records [meta] lists, put back together, or null if some are missing. */
    private suspend fun downloadRecords(db: FirebaseFirestore, patientUid: String, meta: DocumentSnapshot): JSONObject? {
        val listed = storedHashes(meta).keys
        val documents = db.collection(USERS).document(patientUid).collection(RECORDS)
            .get(Source.SERVER).await().documents
            .filter { it.id in listed }
            .associate { it.id to CloudRecords.fromFirestore(it.data.orEmpty()) }
        if (documents.keys != listed) return null
        return CloudRecords.join(
            documents,
            formatVersion = meta.getLong("formatVersion")?.toInt() ?: Backup.FORMAT,
            updatedAtMillis = meta.getTimestamp("updatedAt")?.toDate()?.time ?: 0L,
        )
    }

    override suspend fun download(token: String): ApiResult<JSONObject> {
        if (firestore() == null) return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return downloadFor(token)
    }

    private suspend fun downloadFor(patientUid: String): ApiResult<JSONObject> {
        val db = firestore() ?: return notSetUp()
        return try {
            val metaRef = backupMeta(db, patientUid)
            val meta = metaRef.get(Source.SERVER).await()
            if (!meta.exists()) return failed(SyncErrorKind.NO_BACKUP_THERE)
            if (meta.getString("encoding") == CloudRecords.ENCODING) {
                val records = downloadRecords(db, patientUid, meta)
                    // Another phone was writing at that moment: look once more.
                    ?: downloadRecords(db, patientUid, metaRef.get(Source.SERVER).await())
                    ?: return failed(SyncErrorKind.SERVER_PROBLEM)
                return ApiResult.Ok(records)
            }
            if (meta.getString("encoding") != SnapshotCodec.ENCODING) {
                return failed(SyncErrorKind.BACKUP_TOO_NEW)
            }
            val chunkCount = meta.getLong("chunkCount")?.toInt() ?: 0
            if (chunkCount !in 1..500) return failed(SyncErrorKind.BACKUP_TOO_NEW)
            val chunkDocs = metaRef.collection(CHUNKS).get(Source.SERVER).await()
                .documents.sortedBy { it.id }
            if (chunkDocs.map { it.id } != (0 until chunkCount).map { chunkId(it) }) {
                return failed(SyncErrorKind.BACKUP_TOO_NEW)
            }
            val bytes = chunkDocs.map { it.getBlob("data")?.toBytes() }
            if (bytes.any { it == null }) return failed(SyncErrorKind.BACKUP_TOO_NEW)
            val json = SnapshotCodec.decode(bytes.filterNotNull())
                ?: return failed(SyncErrorKind.BACKUP_TOO_NEW)
            val plainBytes = meta.getLong("plainBytes")
            if (plainBytes != null && plainBytes != json.toByteArray(Charsets.UTF_8).size.toLong()) {
                return failed(SyncErrorKind.BACKUP_TOO_NEW)
            }
            ApiResult.Ok(JSONObject(json))
        } catch (e: Exception) {
            failed(
                when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    FirebaseFirestoreException.Code.NOT_FOUND,
                    -> SyncErrorKind.NO_BACKUP_THERE
                    else -> e.toKind(SyncErrorKind.SERVER_PROBLEM)
                },
            )
        }
    }

    override suspend fun deleteBackup(token: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            deleteBackupData(db, token)
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun deleteAccount(token: String): ApiResult<Unit> {
        if (firestore() == null) return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            // Data first, account last: deleting the account first would strand
            // the data with nobody able to delete it under the rules.
            unlistEmail(user)
            deleteAllData(token)
            user.delete().await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    /**
     * Refused means the address is not listed as theirs, or the rules are from before addresses
     * were listed. Neither leaves anything of theirs behind, so neither may stop the deletion.
     */
    private suspend fun unlistEmail(user: FirebaseUser) {
        val db = firestore() ?: return
        try {
            patientEmailRef(db, user.email.orEmpty())?.let { db.batch().delete(it).commitOrGiveUp() }
        } catch (e: FirebaseFirestoreException) {
            if (!e.isRefusal()) throw e
        }
    }

    private suspend fun deleteBackupData(db: FirebaseFirestore, uid: String) {
        val metaRef = backupMeta(db, uid)
        val refs = metaRef.collection(CHUNKS).get(Source.SERVER).await().documents.map { it.reference } +
            db.collection(USERS).document(uid).collection(RECORDS).get(Source.SERVER).await()
                .documents.map { it.reference } +
            metaRef
        refs.chunked(BATCH).forEach { part ->
            val batch = db.batch()
            part.forEach { batch.delete(it) }
            batch.commit().await()
        }
    }

    /** Everything this user owns or is part of, deleted in batches. Idempotent. */
    private suspend fun deleteAllData(uid: String) {
        val db = firestore() ?: return
        val refs = mutableListOf<DocumentReference>()
        val metaRef = backupMeta(db, uid)
        metaRef.collection(CHUNKS).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        db.collection(USERS).document(uid).collection(RECORDS).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        refs += metaRef
        // In each pair below the other person's document goes first. My own is how it was
        // found, so if a later batch fails, trying again still finds what is left.
        //
        // People linked to me: their mirror goes too, or their dashboard would
        // keep naming a patient who is gone.
        db.collection(USERS).document(uid).collection(MEMBERS).get(Source.SERVER).await()
            .documents.forEach { member ->
                refs += db.collection(USERS).document(member.id)
                    .collection(PATIENTS).document(uid)
                refs += member.reference
            }
        // Patients I follow: my mirror and their member document. A plan I sent them stays:
        // it is theirs, and the rules would refuse.
        db.collection(USERS).document(uid).collection(PATIENTS).get(Source.SERVER).await()
            .documents.forEach { patient ->
                refs += db.collection(USERS).document(patient.id)
                    .collection(MEMBERS).document(uid)
                refs += patient.reference
            }
        refs += planRef(db, uid)
        db.collection(INVITES).whereEqualTo("patientUid", uid).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        // Left by older versions of the app, which sent suggestions instead of a plan.
        db.collection(USERS).document(uid).collection(PROPOSALS).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        db.collectionGroup(PROPOSALS).whereEqualTo("doctorUid", uid).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        db.collection(USERS).document(uid).collection(REQUESTS).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        // The throttle documents and the user document go together, in one last
        // batch of their own. The rules only allow a throttle document to be
        // deleted by a commit that also removes the user document -- otherwise
        // deleting and recreating it would reset the rate limit it exists to
        // impose. Chunking these in with everything else could put them in
        // separate commits, and the throttle deletes would then be refused.
        val last = mutableListOf<DocumentReference>()
        db.collection(USERS).document(uid).collection(THROTTLE).get(Source.SERVER).await()
            .documents.forEach { last += it.reference }
        // The same goes for the ID, and for a request a patient has just declined.
        db.collectionGroup(REQUESTS).whereEqualTo("doctorUid", uid).get(Source.SERVER).await()
            .documents.forEach { sent ->
                if (sent.getString("status") == PENDING) refs += sent.reference else last += sent.reference
            }
        db.collection(USERS).document(uid).get(Source.SERVER).await().getString("shareId")
            ?.let { last += db.collection(SHARE_IDS).document(it) }
        last += db.collection(USERS).document(uid)
        val earlier = refs.distinctBy { it.path }.filterNot { ref -> last.any { it.path == ref.path } }
        (earlier.chunked(BATCH) + listOf(last.distinctBy { it.path })).forEach { part ->
            if (part.isEmpty()) return@forEach
            val batch = db.batch()
            part.forEach { batch.delete(it) }
            batch.commitOrGiveUp()
        }
    }

    /**
     * Without a connection Firestore keeps a write and says nothing, for as long as that lasts.
     * Somebody watching their account being deleted has to be told. If the write does go out
     * later no harm is done: deleting twice is the same as once.
     */
    private suspend fun WriteBatch.commitOrGiveUp() {
        withTimeoutOrNull(COMMIT_MILLIS) { commit().await(); true }
            ?: throw FirebaseNetworkException("No answer to the deletion")
    }

    /**
     * Sharing needs a verified email: null when it is, otherwise what to tell them.
     *
     * Reloads first, since they may have just tapped the link. If the address is still
     * unverified a fresh email goes out, and only an email that really went out is called sent:
     * telling somebody to open one that never left would have them looking for it for ever.
     */
    private suspend fun emailProblem(user: FirebaseUser): SyncErrorKind? {
        val reloadFailed = try {
            user.reload().await()
            null
        } catch (e: Exception) {
            e
        }
        if (user.isEmailVerified) {
            // The rules read "verified" from the id token, and the one in hand may be from
            // before they tapped the link. Without a fresh one a valid invite code is refused.
            runCatching { user.getIdToken(true).await() }
            return null
        }
        // Without a connection nobody knows whether they have tapped it.
        if (reloadFailed is FirebaseNetworkException) return SyncErrorKind.OFFLINE
        return when (val problem = sendVerification(user)) {
            null -> SyncErrorKind.EMAIL_NOT_VERIFIED
            is FirebaseNetworkException -> SyncErrorKind.OFFLINE
            else -> {
                // The reason only, never the address.
                Log.w(TAG, "Verification email not sent: ${problem.javaClass.simpleName}")
                SyncErrorKind.VERIFY_EMAIL_NOT_SENT
            }
        }
    }

    /**
     * Sends the verification email, or returns why it could not. One a minute at most: Firebase
     * stops sending to an account that asks too often, and then no email comes at all.
     */
    private suspend fun sendVerification(user: FirebaseUser): Exception? {
        val now = SystemClock.elapsedRealtime()
        verificationSentAt[user.uid]?.let { if (now - it < VERIFICATION_GAP_MILLIS) return null }
        return try {
            user.sendEmailVerification().await()
            verificationSentAt[user.uid] = now
            null
        } catch (e: Exception) {
            e
        }
    }

    // ----- invites and links --------------------------------------------------------------

    override suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        return try {
            // One waiting invite per role: earlier unused codes stop working.
            // Deleted in the same batch as the new invite is created, so a
            // refused create (throttle, offline) cannot burn the old code and
            // leave nothing in its place.
            val oldInvites = pendingInvites(db, token, role)
            val code = InviteCode.generate { count ->
                ByteArray(count).also { secureRandom.nextBytes(it) }
            }
            val expiresAt = Timestamp(java.util.Date(System.currentTimeMillis() + INVITE_LIFETIME_MILLIS))
            val batch = db.batch()
            oldInvites.forEach { batch.delete(it.reference) }
            batch.set(
                db.collection(INVITES).document(InviteCode.hash(code)),
                mapOf(
                    "patientUid" to token,
                    "patientEmail" to (user.email ?: ""),
                    "role" to role.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "expiresAt" to expiresAt,
                    "usedBy" to null,
                    "usedAt" to null,
                ),
            )
            batch.set(throttle(db, token, "invite"), mapOf("at" to FieldValue.serverTimestamp()))
            batch.commit().await()
            ApiResult.Ok(
                CaregiverInvite(
                    code = code,
                    expiresAtMillis = expiresAt.toDate().time,
                    role = role,
                ),
            )
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun cancelInvite(token: String, role: LinkRole): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val batch = db.batch()
            pendingInvites(db, token, role).forEach { batch.delete(it.reference) }
            batch.commit().await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    private suspend fun pendingInvites(
        db: FirebaseFirestore,
        patientUid: String,
        role: LinkRole? = null,
    ) = db.collection(INVITES)
        .whereEqualTo("patientUid", patientUid)
        .whereEqualTo("usedBy", null)
        .get(Source.SERVER).await().documents
        .filter { role == null || it.getString("role") == role.name }

    override suspend fun redeemInvite(token: String, code: String): ApiResult<RedeemResult> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        val hash = InviteCode.hash(code)
        return try {
            val inviteRef = db.collection(INVITES).document(hash)
            val invite = inviteRef.get(Source.SERVER).await()
            if (!invite.exists()) return failed(SyncErrorKind.INVITE_INVALID)
            val patientUid = invite.getString("patientUid")
                ?: return failed(SyncErrorKind.INVITE_INVALID)
            val patientEmail = invite.getString("patientEmail") ?: ""
            val role = LinkRole.fromWire(invite.getString("role"))
            val expiresAt = invite.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
            if (invite.getString("usedBy") != null ||
                expiresAt <= System.currentTimeMillis() ||
                patientUid == token
            ) {
                return failed(SyncErrorKind.INVITE_INVALID)
            }
            val memberRef = db.collection(USERS).document(patientUid)
                .collection(MEMBERS).document(token)
            if (memberRef.get(Source.SERVER).await().exists()) {
                return failed(SyncErrorKind.ALREADY_LINKED)
            }
            // One batch: consume the invite and create both link documents. The
            // rules cross-check all three writes against each other, so a code
            // cannot be burned without linking, nor a link made without the code,
            // and a second redeemer racing this one is refused whole.
            val batch = db.batch()
            batch.update(
                inviteRef,
                mapOf(
                    "usedBy" to token,
                    "usedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.set(
                memberRef,
                mapOf(
                    "role" to role.name,
                    "inviteHash" to hash,
                    "memberEmail" to (user.email ?: ""),
                    "createdAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.set(
                db.collection(USERS).document(token).collection(PATIENTS).document(patientUid),
                mapOf(
                    "role" to role.name,
                    "inviteHash" to hash,
                    "patientEmail" to patientEmail,
                    "createdAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.commit().await()
            // A request they had also sent has nothing left to ask for.
            runCatching { requestRef(db, patientUid, token).delete().await() }
            ApiResult.Ok(
                RedeemResult(
                    patientEmail = patientEmail,
                    linkedAtMillis = System.currentTimeMillis(),
                    role = role,
                ),
            )
        } catch (e: Exception) {
            failed(
                when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    FirebaseFirestoreException.Code.NOT_FOUND,
                    -> SyncErrorKind.INVITE_INVALID
                    else -> e.toKind(SyncErrorKind.SERVER_PROBLEM)
                },
            )
        }
    }

    override suspend fun linkedPatients(token: String): ApiResult<List<LinkedPatient>> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val mirrors = db.collection(USERS).document(token).collection(PATIENTS)
                .get(Source.SERVER).await().documents
            ApiResult.Ok(
                mirrors.map { mirror ->
                    val backupAt = runCatching {
                        backupMeta(db, mirror.id).get(Source.SERVER).await()
                            .getTimestamp("updatedAt")?.toDate()?.time
                    }.getOrNull()
                    LinkedPatient(
                        email = mirror.getString("patientEmail") ?: "",
                        linkedAtMillis = mirror.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                        backupUpdatedAtMillis = backupAt,
                        role = LinkRole.fromWire(mirror.getString("role")),
                        name = mirror.getString("patientName")?.ifBlank { null },
                        shareId = mirror.getString("patientShareId"),
                    )
                },
            )
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun patientBackup(token: String, patientEmail: String): ApiResult<JSONObject> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        val patientUid = patientUidFor(db, token, patientEmail)
            ?: return failed(SyncErrorKind.NO_BACKUP_THERE)
        return downloadFor(patientUid)
    }

    /** The patient uid behind an email this family member is linked to, if any. */
    private suspend fun patientUidFor(
        db: FirebaseFirestore,
        memberUid: String,
        patientEmail: String,
    ): String? = try {
        db.collection(USERS).document(memberUid).collection(PATIENTS)
            .whereEqualTo("patientEmail", patientEmail)
            .get(Source.SERVER).await().documents.firstOrNull()?.id
    } catch (e: Exception) {
        null
    }

    override suspend fun caregiverLinks(token: String): ApiResult<CaregiverLinks> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val members = db.collection(USERS).document(token).collection(MEMBERS)
                .get(Source.SERVER).await().documents
            val now = System.currentTimeMillis()
            val pending = pendingInvites(db, token)
                .mapNotNull { invite ->
                    val expiresAt = invite.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
                    if (expiresAt <= now) null
                    else PendingInvite(
                        role = LinkRole.fromWire(invite.getString("role")),
                        expiresAtMillis = expiresAt,
                    )
                }
            ApiResult.Ok(
                CaregiverLinks(
                    links = members.map { member ->
                        LinkedViewer(
                            email = member.getString("memberEmail") ?: "",
                            linkedAtMillis = member.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                            role = LinkRole.fromWire(member.getString("role")),
                            name = member.getString("memberName")?.ifBlank { null },
                            shareId = member.getString("memberShareId"),
                        )
                    },
                    pendingInvites = pending,
                ),
            )
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun revokeCaregiver(token: String, email: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val members = db.collection(USERS).document(token).collection(MEMBERS)
                .whereEqualTo("memberEmail", email)
                .get(Source.SERVER).await().documents
            if (members.isEmpty()) return failed(SyncErrorKind.NO_BACKUP_THERE)
            val batch = db.batch()
            members.forEach { member ->
                batch.delete(member.reference)
                batch.delete(
                    db.collection(USERS).document(member.id)
                        .collection(PATIENTS).document(token),
                )
            }
            batch.commit().await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    // ----- doctors asking to be linked --------------------------------------------------------

    /**
     * Quiet about an address that is not verified: this runs when Home opens, and must not send
     * emails nobody asked for, as [emailProblem] would.
     */
    override suspend fun listEmail(token: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            user.reload().await()
            if (!user.isEmailVerified) return failed(SyncErrorKind.EMAIL_NOT_VERIFIED)
            // The rules read "verified" from the id token, which may be from before it was.
            user.getIdToken(true).await()
            val id = when (val mine = shareId(token)) {
                is ApiResult.Ok -> mine.value ?: return failed(SyncErrorKind.SERVER_PROBLEM)
                is ApiResult.Failed -> return mine
            }
            val ref = patientEmailRef(db, user.email.orEmpty()) ?: return failed(SyncErrorKind.SERVER_PROBLEM)
            ref.set(mapOf("uid" to token, "shareId" to id, "createdAt" to FieldValue.serverTimestamp())).await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toEntryKind())
        }
    }

    override suspend fun findPatient(token: String, query: PatientQuery): ApiResult<FoundPatient> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        return try {
            when (query) {
                is PatientQuery.ById ->
                    if (db.collection(SHARE_IDS).document(query.shareId).get(Source.SERVER).await().exists()) {
                        ApiResult.Ok(FoundPatient(query.shareId))
                    } else {
                        failed(SyncErrorKind.SHARE_ID_NOT_FOUND)
                    }
                is PatientQuery.ByEmail ->
                    patientEmailRef(db, query.email)?.get(Source.SERVER)?.await()?.getString("shareId")
                        ?.let { ApiResult.Ok(FoundPatient(it, query.email)) }
                        ?: failed(SyncErrorKind.PATIENT_EMAIL_NOT_FOUND)
            }
        } catch (e: Exception) {
            failed(e.toEntryKind())
        }
    }

    /** Where an address is listed, or null for the rare one with a slash, which cannot be a name here. */
    private fun patientEmailRef(db: FirebaseFirestore, email: String): DocumentReference? =
        email.trim().lowercase().takeUnless { it.isEmpty() || '/' in it }
            ?.let { db.collection(PATIENT_EMAILS).document(it) }

    override suspend fun sendRequest(token: String, patient: FoundPatient): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        val doctorShareId = when (val mine = shareId(token)) {
            is ApiResult.Ok -> mine.value ?: return failed(SyncErrorKind.SERVER_PROBLEM)
            is ApiResult.Failed -> return mine
        }
        return try {
            val patientUid = db.collection(SHARE_IDS).document(patient.shareId).get(Source.SERVER).await()
                .getString("uid") ?: return failed(SyncErrorKind.SHARE_ID_NOT_FOUND)
            val member = db.collection(USERS).document(patientUid).collection(MEMBERS).document(token)
            if (member.get(Source.SERVER).await().exists()) return failed(SyncErrorKind.ALREADY_LINKED)
            val ref = requestRef(db, patientUid, token)
            val earlier = ref.get(Source.SERVER).await()
            if (earlier.getString("status") == PENDING) return failed(SyncErrorKind.REQUEST_WAITING)
            val declinedAt = earlier.getTimestamp("decidedAt")?.toDate()?.time
            if (declinedAt != null && System.currentTimeMillis() - declinedAt < ASK_AGAIN_MILLIS) {
                return failed(SyncErrorKind.REQUEST_DECLINED)
            }
            val name = db.collection(USERS).document(token).get(Source.SERVER).await().getString("name").orEmpty()
            val batch = db.batch()
            batch.set(
                ref,
                mapOf(
                    "doctorUid" to token,
                    "doctorShareId" to doctorShareId,
                    "doctorName" to name.ifBlank { user.email.orEmpty() }.take(MAX_NAME),
                    "doctorEmail" to user.email.orEmpty(),
                    "patientUid" to patientUid,
                    "patientShareId" to patient.shareId,
                    "status" to PENDING,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "decidedAt" to null,
                ) + patient.email?.let { mapOf("patientEmail" to it) }.orEmpty(),
            )
            batch.set(throttle(db, token, "request"), mapOf("at" to FieldValue.serverTimestamp()))
            try {
                batch.commit().await()
            } catch (e: FirebaseFirestoreException) {
                // Everything else the rules check was looked at above, which leaves the wait
                // between one request and the next.
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                return failed(SyncErrorKind.REQUEST_TOO_SOON)
            }
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toEntryKind())
        }
    }

    override suspend fun sentRequests(token: String): ApiResult<List<LinkRequest>> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return requests(db.collectionGroup(REQUESTS).whereEqualTo("doctorUid", token))
    }

    override suspend fun waitingRequests(token: String): ApiResult<List<LinkRequest>> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return requests(
            db.collection(USERS).document(token).collection(REQUESTS).whereEqualTo("status", PENDING),
        )
    }

    private suspend fun requests(query: Query): ApiResult<List<LinkRequest>> = try {
        ApiResult.Ok(
            query.get(Source.SERVER).await().documents
                .mapNotNull { it.toLinkRequest() }
                .sortedByDescending { it.sentAtMillis },
        )
    } catch (e: Exception) {
        failed(e.toEntryKind())
    }

    override suspend fun withdrawRequest(token: String, patientUid: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            requestRef(db, patientUid, token).delete().await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toRequestKind())
        }
    }

    override suspend fun acceptRequest(token: String, doctorUid: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        return try {
            val ref = requestRef(db, token, doctorUid)
            val request = ref.get(Source.SERVER).await()
            if (request.getString("status") != PENDING) return failed(SyncErrorKind.REQUEST_GONE)
            val me = db.collection(USERS).document(token)
            val member = me.collection(MEMBERS).document(doctorUid)
            if (member.get(Source.SERVER).await().exists()) {
                // They used an invite code in the meantime, so there is nothing left to grant.
                ref.delete().await()
                return ApiResult.Ok(Unit)
            }
            // One batch, as for an invite: the rules let neither link be made without the
            // other, nor without a request from this doctor that is used up by it.
            val batch = db.batch()
            batch.delete(ref)
            batch.set(
                member,
                mapOf(
                    "role" to LinkRole.DOCTOR.name,
                    "memberEmail" to request.getString("doctorEmail"),
                    "memberName" to request.getString("doctorName"),
                    "memberShareId" to request.getString("doctorShareId"),
                    "createdAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.set(
                db.collection(USERS).document(doctorUid).collection(PATIENTS).document(token),
                mapOf(
                    "role" to LinkRole.DOCTOR.name,
                    "patientEmail" to user.email.orEmpty(),
                    "patientName" to me.get(Source.SERVER).await().getString("name").orEmpty(),
                    "patientShareId" to request.getString("patientShareId"),
                    "createdAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.commit().await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toRequestKind())
        }
    }

    override suspend fun declineRequest(token: String, doctorUid: String): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            requestRef(db, token, doctorUid)
                .update(mapOf("status" to DECLINED, "decidedAt" to FieldValue.serverTimestamp())).await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toRequestKind())
        }
    }

    private fun requestRef(db: FirebaseFirestore, patientUid: String, doctorUid: String): DocumentReference =
        db.collection(USERS).document(patientUid).collection(REQUESTS).document(doctorUid)

    private fun DocumentSnapshot.toLinkRequest(): LinkRequest? {
        return LinkRequest(
            doctorUid = getString("doctorUid") ?: return null,
            doctorShareId = getString("doctorShareId").orEmpty(),
            doctorName = getString("doctorName").orEmpty(),
            doctorEmail = getString("doctorEmail").orEmpty(),
            patientUid = getString("patientUid") ?: return null,
            patientShareId = getString("patientShareId").orEmpty(),
            sentAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            declinedAtMillis = getTimestamp("decidedAt")?.toDate()?.time,
            patientEmail = getString("patientEmail"),
        )
    }

    /** Refused or missing: the other person answered it, or took it back, first. */
    private fun Exception.toRequestKind(): SyncErrorKind =
        when ((this as? FirebaseFirestoreException)?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            FirebaseFirestoreException.Code.NOT_FOUND,
            -> SyncErrorKind.REQUEST_GONE
            else -> toKind(SyncErrorKind.SERVER_PROBLEM)
        }

    // ----- the doctor's plan ------------------------------------------------------------------

    override suspend fun patientPlan(token: String, patientEmail: String): ApiResult<StoredPlan?> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        return try {
            val patientUid = linkedPatientUid(db, token, patientEmail) ?: return failed(SyncErrorKind.LINK_GONE)
            ApiResult.Ok(planRef(db, patientUid).get(Source.SERVER).await().toStoredPlan())
        } catch (e: Exception) {
            failed(if (e.isRefusal()) SyncErrorKind.LINK_GONE else e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun sendPlan(
        token: String,
        patientEmail: String,
        plan: DoctorPlan,
        afterRev: Int,
    ): ApiResult<StoredPlan> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        emailProblem(user)?.let { return failed(it) }
        return try {
            val patientUid = linkedPatientUid(db, token, patientEmail) ?: return failed(SyncErrorKind.LINK_GONE)
            val ref = planRef(db, patientUid)
            // The rules hold the name to the one on the account, so that is where it comes from.
            val name = db.collection(USERS).document(token).get(Source.SERVER).await().getString("name").orEmpty()
            val fields = mapOf(
                "rev" to afterRev + 1,
                "planJson" to PlanJson.write(plan),
                "doctorUid" to token,
                "doctorName" to name,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            val batch = db.batch()
            if (afterRev == 0) {
                batch.set(ref, fields + mapOf("receivedRev" to 0, "receivedAt" to null))
            } else {
                batch.update(ref, fields)
            }
            batch.set(throttle(db, token, "plan"), mapOf("at" to FieldValue.serverTimestamp()))
            try {
                batch.commit().await()
            } catch (e: FirebaseFirestoreException) {
                val gone = e.code == FirebaseFirestoreException.Code.NOT_FOUND
                if (!gone && !e.isRefusal()) throw e
                // The rules do not say which of them refused, so look at how things stand.
                val latest = ref.get(Source.SERVER).await().toStoredPlan()?.rev ?: 0
                return failed(
                    if (latest != afterRev) SyncErrorKind.PLAN_CHANGED else SyncErrorKind.PLAN_TOO_SOON,
                )
            }
            ApiResult.Ok(StoredPlan(afterRev + 1, plan, name, System.currentTimeMillis()))
        } catch (e: Exception) {
            failed(if (e.isRefusal()) SyncErrorKind.LINK_GONE else e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun ownPlan(token: String): ApiResult<StoredPlan?> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            ApiResult.Ok(planRef(db, token).get(Source.SERVER).await().toStoredPlan())
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun confirmPlan(token: String, rev: Int): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            planRef(db, token)
                .update(mapOf("receivedRev" to rev, "receivedAt" to FieldValue.serverTimestamp())).await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            // Refused when the doctor has just sent another: that one is fetched next time.
            failed(if (e.isRefusal()) SyncErrorKind.PLAN_CHANGED else e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    /** Like [patientUidFor], but a lost connection is an error rather than a missing link. */
    private suspend fun linkedPatientUid(db: FirebaseFirestore, doctorUid: String, patientEmail: String): String? =
        db.collection(USERS).document(doctorUid).collection(PATIENTS)
            .whereEqualTo("patientEmail", patientEmail)
            .get(Source.SERVER).await().documents.firstOrNull()?.id

    private fun Exception.isRefusal(): Boolean =
        (this as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

    private fun DocumentSnapshot.toStoredPlan(): StoredPlan? {
        val rev = getLong("rev") ?: return null
        return StoredPlan(
            rev = rev.toInt(),
            plan = getString("planJson")?.let(PlanJson::read),
            doctorName = getString("doctorName").orEmpty(),
            updatedAtMillis = getTimestamp("updatedAt")?.toDate()?.time ?: 0L,
            receivedRev = getLong("receivedRev")?.toInt() ?: 0,
        )
    }

    // ----- plumbing ---------------------------------------------------------------------------

    private fun backupMeta(db: FirebaseFirestore, uid: String): DocumentReference =
        db.collection(USERS).document(uid).collection(BACKUP).document(CURRENT)

    private fun planRef(db: FirebaseFirestore, patientUid: String): DocumentReference =
        db.collection(USERS).document(patientUid).collection(PLAN).document(CURRENT)

    private fun throttle(db: FirebaseFirestore, uid: String, kind: String): DocumentReference =
        db.collection(USERS).document(uid).collection(THROTTLE).document(kind)

    private fun chunkId(index: Int): String = "%04d".format(index)

    private fun <T> notSetUp(): ApiResult<T> = ApiResult.Failed(SyncErrorKind.CLOUD_NOT_SET_UP)

    private fun <T> failed(kind: SyncErrorKind): ApiResult<T> = ApiResult.Failed(kind)

    /** Refused here means the rules, not the password: that was accepted a moment ago. */
    private fun Exception.toEntryKind(): SyncErrorKind =
        toKind(SyncErrorKind.SERVER_PROBLEM).let {
            if (it == SyncErrorKind.SIGN_IN_REFUSED) SyncErrorKind.SERVER_PROBLEM else it
        }

    private fun Exception.toKind(fallback: SyncErrorKind): SyncErrorKind = when (this) {
        is FirebaseNetworkException -> SyncErrorKind.OFFLINE
        is FirebaseTooManyRequestsException -> SyncErrorKind.TOO_MANY_TRIES
        is FirebaseAuthInvalidCredentialsException,
        is FirebaseAuthInvalidUserException,
        is FirebaseAuthRecentLoginRequiredException,
        -> SyncErrorKind.SIGN_IN_REFUSED
        is FirebaseFirestoreException -> when (code) {
            FirebaseFirestoreException.Code.UNAVAILABLE -> SyncErrorKind.OFFLINE
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> SyncErrorKind.TOO_MANY_TRIES
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> SyncErrorKind.SIGN_IN_REFUSED
            FirebaseFirestoreException.Code.NOT_FOUND -> SyncErrorKind.NO_BACKUP_THERE
            else -> fallback
        }
        else -> fallback
    }

    private companion object {
        val configuredApps = mutableSetOf<String>()
        val emulatedAuth = mutableSetOf<String>()

        const val TAG = "FirebaseServer"

        /** When each account was last sent a verification email, since the app started. */
        val verificationSentAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        const val VERIFICATION_GAP_MILLIS = 60_000L
        const val CAREGIVER_APP = "caregiver"
        const val USERS = "users"
        const val BACKUP = "backup"
        const val CURRENT = "current"
        const val CHUNKS = "chunks"
        const val MEMBERS = "members"
        const val PATIENTS = "patients"
        const val PROPOSALS = "proposals"
        const val PLAN = "plan"
        const val THROTTLE = "throttle"
        const val INVITES = "invites"
        const val SHARE_IDS = "shareIds"
        const val PATIENT_EMAILS = "patientEmails"
        const val REQUESTS = "requests"
        const val PENDING = "PENDING"
        const val DECLINED = "DECLINED"

        /** Of 27 billion IDs, meeting a taken one even once is not expected. */
        const val SHARE_ID_TRIES = 3

        /** How long a patient's "no" stands. The rules hold the same day. */
        const val ASK_AGAIN_MILLIS = 24L * 60 * 60 * 1000
        const val RECORDS = "records"
        const val MAX_NAME = 100

        /** Writes per batch, under Firestore's own limits. */
        const val BATCH = 400
        const val COMMIT_MILLIS = 30_000L
        const val INVITE_LIFETIME_MILLIS = 7L * 24 * 60 * 60 * 1000
    }
}

/** A Play services Task as a coroutine, without another dependency for one function. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (task.isSuccessful) {
            continuation.resume(task.result)
        } else {
            continuation.resumeWithException(
                task.exception ?: IllegalStateException("Firebase task failed"),
            )
        }
    }
}
