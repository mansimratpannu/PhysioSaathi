package com.physiosaathi.sync

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.Source
import com.physiosaathi.BuildConfig
import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.StoredProposal
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Cloud backup and family/doctor sharing on Firebase Auth + Firestore.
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
 * The patient uses the default app; the family member a second app named
 * "caregiver", with its own Auth and Firestore instances over the same project.
 *
 * The "token" in every signature is the Firebase user id, a session marker. Each
 * call checks it still names this role's signed-in user; the rules do the rest.
 *
 * Data model (see firestore.rules for who may do what):
 *   users/{uid}                              {email, updatedAt}
 *   users/{uid}/backup/current               {updatedAt, formatVersion, encoding,
 *                                             chunkCount, plainBytes}
 *   users/{uid}/backup/current/chunks/{n}    {data: Blob}   gzipped snapshot
 *   users/{uid}/members/{memberUid}          {role, inviteHash, memberEmail, createdAt}
 *   users/{uid}/patients/{patientUid}        {role, inviteHash, patientEmail, createdAt}
 *   users/{uid}/proposals/{id}               {doctorUid, doctorEmail, patientUid,
 *                                             patientEmail, proposalJson, status,
 *                                             createdAt, decidedAt}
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

    private fun auth(): FirebaseAuth? = firebaseApp()?.let { FirebaseAuth.getInstance(it) }

    private fun firestore(): FirebaseFirestore? = firebaseApp()?.let { app ->
        FirebaseFirestore.getInstance(app).also { db ->
            // No offline cache: a backup snapshot must not linger in Firestore's
            // own on-device cache after sign-out or revocation. The app keeps
            // its own caregiver cache, which it knows how to clear.
            synchronized(configuredApps) {
                if (configuredApps.add(app.name)) {
                    runCatching {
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

    override fun hasLiveSession(): Boolean = auth()?.currentUser != null

    override suspend fun register(email: String, password: String): ApiResult<String> {
        val auth = auth() ?: return notSetUp()
        return try {
            val user = auth.createUserWithEmailAndPassword(email.trim(), password).await().user
                ?: return failed(SyncErrorKind.SERVER_PROBLEM)
            // Sharing needs a verified address (see firestore.rules); ask now so the
            // email is waiting when they first invite somebody. Best-effort.
            runCatching { user.sendEmailVerification().await() }
            ensureMeta(user)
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
            ensureMeta(user)
            ApiResult.Ok(user.uid)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SIGN_IN_REFUSED))
        }
    }

    override suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String?,
        replaceExisting: Boolean,
    ): ApiResult<String> {
        val auth = auth() ?: return notSetUp()
        val googleCredential = GoogleAuthProvider.getCredential(idToken, null)
        return try {
            val user = auth.signInWithCredential(googleCredential).await().user
                ?: return failed(SyncErrorKind.GOOGLE_REFUSED)
            ensureMeta(user)
            ApiResult.Ok(user.uid)
        } catch (e: FirebaseAuthUserCollisionException) {
            // An account made with a password already holds this email. Joining it
            // needs that password; starting fresh deletes it. Neither happens
            // without the patient choosing, which is what the two parameters are.
            val email = e.email ?: return failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
            when {
                accountPassword != null && replaceExisting ->
                    replacePasswordAccount(auth, email, accountPassword, googleCredential)
                accountPassword != null ->
                    joinPasswordAccount(auth, email, accountPassword, googleCredential)
                else -> failed(SyncErrorKind.PASSWORD_ACCOUNT_EXISTS)
            }
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.GOOGLE_REFUSED))
        }
    }

    /** Signs in with the password, then links Google to that same account. Backup kept. */
    private suspend fun joinPasswordAccount(
        auth: FirebaseAuth,
        email: String,
        password: String,
        googleCredential: com.google.firebase.auth.AuthCredential,
    ): ApiResult<String> = try {
        val user = auth.signInWithEmailAndPassword(email, password).await().user
            ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        try {
            user.linkWithCredential(googleCredential).await()
        } catch (e: FirebaseAuthUserCollisionException) {
            // Already linked to THIS account is the joined state the patient asked
            // for. Linked to a different account is not, and must not pass as success.
            if (user.providerData.none { it.providerId == GoogleAuthProvider.PROVIDER_ID }) {
                return failed(SyncErrorKind.GOOGLE_REFUSED)
            }
        }
        ensureMeta(user)
        ApiResult.Ok(user.uid)
    } catch (e: Exception) {
        failed(e.toKind(SyncErrorKind.SIGN_IN_REFUSED))
    }

    /** Deletes the password account and its backup, then signs in with Google. */
    private suspend fun replacePasswordAccount(
        auth: FirebaseAuth,
        email: String,
        password: String,
        googleCredential: com.google.firebase.auth.AuthCredential,
    ): ApiResult<String> = try {
        val old = auth.signInWithEmailAndPassword(email, password).await().user
            ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        deleteAllData(old.uid)
        old.delete().await()
        val user = auth.signInWithCredential(googleCredential).await().user
            ?: return failed(SyncErrorKind.GOOGLE_REFUSED)
        ensureMeta(user)
        ApiResult.Ok(user.uid)
    } catch (e: Exception) {
        failed(e.toKind(SyncErrorKind.SIGN_IN_REFUSED))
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

    /** The user's own meta document, so links and invites can name them. */
    private suspend fun ensureMeta(user: FirebaseUser) {
        val db = firestore() ?: return
        val email = user.email?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            db.collection(USERS).document(user.uid).set(
                mapOf(
                    "email" to email,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
                com.google.firebase.firestore.SetOptions.merge(),
            ).await()
        }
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
            val json = snapshot.toString()
            val chunks = SnapshotCodec.encode(json)
            val metaRef = backupMeta(db, token)
            val existing = metaRef.collection(CHUNKS).get(Source.SERVER).await()
            val batch = db.batch()
            batch.set(
                metaRef,
                mapOf(
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "formatVersion" to snapshot.optInt(Backup.Keys.FORMAT_VERSION, Backup.FORMAT),
                    "encoding" to SnapshotCodec.ENCODING,
                    "chunkCount" to chunks.size,
                    "plainBytes" to json.toByteArray(Charsets.UTF_8).size,
                ),
            )
            chunks.forEachIndexed { index, bytes ->
                batch.set(
                    metaRef.collection(CHUNKS).document(chunkId(index)),
                    mapOf("data" to Blob.fromBytes(bytes)),
                )
            }
            // Chunks from a larger earlier backup must not linger and be read back
            // as part of this one.
            existing.documents
                .filter { doc -> doc.id !in chunks.indices.map { chunkId(it) }.toSet() }
                .forEach { batch.delete(it.reference) }
            batch.set(throttle(db, token, "backup"), mapOf("at" to FieldValue.serverTimestamp()))
            batch.commit().await()
            // The server stamps the time, not the phone: read it back so the
            // comparison in Sync.decide is against Firestore's clock. Falling
            // back to the phone clock only if that read fails.
            val stamped = runCatching {
                metaRef.get(Source.SERVER).await().getTimestamp("updatedAt")?.toDate()?.time
            }.getOrNull()
            ApiResult.Ok(stamped ?: System.currentTimeMillis())
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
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
            deleteAllData(token)
            user.delete().await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    private suspend fun deleteBackupData(db: FirebaseFirestore, uid: String) {
        val metaRef = backupMeta(db, uid)
        val refs = metaRef.collection(CHUNKS).get(Source.SERVER).await()
            .documents.map { it.reference } + metaRef
        refs.chunked(400).forEach { part ->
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
        refs += metaRef
        // People linked to me: their mirror goes too, or their dashboard would
        // keep naming a patient who is gone.
        db.collection(USERS).document(uid).collection(MEMBERS).get(Source.SERVER).await()
            .documents.forEach { member ->
                refs += member.reference
                refs += db.collection(USERS).document(member.id)
                    .collection(PATIENTS).document(uid)
            }
        // Patients I follow: my mirror and their member document.
        db.collection(USERS).document(uid).collection(PATIENTS).get(Source.SERVER).await()
            .documents.forEach { patient ->
                refs += patient.reference
                refs += db.collection(USERS).document(patient.id)
                    .collection(MEMBERS).document(uid)
            }
        db.collection(INVITES).whereEqualTo("patientUid", uid).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        db.collection(USERS).document(uid).collection(PROPOSALS).get(Source.SERVER).await()
            .documents.forEach { refs += it.reference }
        db.collectionGroup(PROPOSALS).whereEqualTo("doctorUid", uid).get(Source.SERVER).await()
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
        last += db.collection(USERS).document(uid)
        val earlier = refs.distinctBy { it.path }.filterNot { ref -> last.any { it.path == ref.path } }
        (earlier.chunked(400) + listOf(last.distinctBy { it.path })).forEach { part ->
            if (part.isEmpty()) return@forEach
            val batch = db.batch()
            part.forEach { batch.delete(it) }
            batch.commit().await()
        }
    }

    /**
     * Sharing needs a verified email. Reload first (they may have just tapped the
     * link), and if still unverified send a fresh verification email so the error
     * message's "open the email we sent" is true again.
     */
    private suspend fun verified(user: FirebaseUser): Boolean {
        runCatching { user.reload().await() }
        if (user.isEmailVerified) return true
        runCatching { user.sendEmailVerification().await() }
        return false
    }

    // ----- invites and links --------------------------------------------------------------

    override suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        if (!verified(user)) return failed(SyncErrorKind.EMAIL_NOT_VERIFIED)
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
        if (!verified(user)) return failed(SyncErrorKind.EMAIL_NOT_VERIFIED)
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

    // ----- doctor proposals -----------------------------------------------------------------

    override suspend fun sendProposal(
        token: String,
        patientEmail: String,
        proposal: DoctorProposal,
    ): ApiResult<String> {
        val db = firestore() ?: return notSetUp()
        val user = userFor(token) ?: return failed(SyncErrorKind.SIGN_IN_REFUSED)
        if (!verified(user)) return failed(SyncErrorKind.EMAIL_NOT_VERIFIED)
        val patientUid = patientUidFor(db, token, patientEmail)
            ?: return failed(SyncErrorKind.LINK_GONE)
        return try {
            val ref = db.collection(USERS).document(patientUid).collection(PROPOSALS).document()
            val batch = db.batch()
            batch.set(
                ref,
                mapOf(
                    "doctorUid" to token,
                    "doctorEmail" to (user.email ?: ""),
                    "patientUid" to patientUid,
                    "patientEmail" to patientEmail,
                    "proposalJson" to ProposalJson.write(proposal).toString(),
                    "status" to StoredProposal.STATUS_PENDING,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "decidedAt" to null,
                ),
            )
            batch.set(throttle(db, token, "proposal"), mapOf("at" to FieldValue.serverTimestamp()))
            batch.commit().await()
            ApiResult.Ok(ref.id)
        } catch (e: Exception) {
            failed(
                when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> SyncErrorKind.LINK_GONE
                    else -> e.toKind(SyncErrorKind.SERVER_PROBLEM)
                },
            )
        }
    }

    override suspend fun sentProposals(
        token: String,
        patientEmail: String,
    ): ApiResult<List<StoredProposal>> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val docs = db.collectionGroup(PROPOSALS)
                .whereEqualTo("doctorUid", token)
                .get(Source.SERVER).await().documents
                .filter { it.getString("patientEmail") == patientEmail }
            ApiResult.Ok(docs.mapNotNull { it.toStoredProposal() }
                .sortedByDescending { it.createdAtMillis })
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun pendingProposals(token: String): ApiResult<List<StoredProposal>> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            val docs = db.collection(USERS).document(token).collection(PROPOSALS)
                .whereEqualTo("status", StoredProposal.STATUS_PENDING)
                .get(Source.SERVER).await().documents
            ApiResult.Ok(docs.mapNotNull { it.toStoredProposal() }
                .sortedByDescending { it.createdAtMillis })
        } catch (e: Exception) {
            failed(e.toKind(SyncErrorKind.SERVER_PROBLEM))
        }
    }

    override suspend fun acceptProposal(token: String, proposalId: String): ApiResult<Unit> =
        decideProposal(token, proposalId, StoredProposal.STATUS_ACCEPTED)

    override suspend fun declineProposal(token: String, proposalId: String): ApiResult<Unit> =
        decideProposal(token, proposalId, StoredProposal.STATUS_DECLINED)

    private suspend fun decideProposal(
        token: String,
        proposalId: String,
        status: String,
    ): ApiResult<Unit> {
        val db = firestore() ?: return notSetUp()
        if (userFor(token) == null) return failed(SyncErrorKind.SIGN_IN_REFUSED)
        return try {
            // The rules refuse this if the doctor's link has been removed, so a
            // proposal from a removed doctor can never be accepted into the plan.
            db.collection(USERS).document(token).collection(PROPOSALS).document(proposalId)
                .update(
                    mapOf(
                        "status" to status,
                        "decidedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            ApiResult.Ok(Unit)
        } catch (e: Exception) {
            failed(
                when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    FirebaseFirestoreException.Code.NOT_FOUND,
                    -> SyncErrorKind.LINK_GONE
                    else -> e.toKind(SyncErrorKind.SERVER_PROBLEM)
                },
            )
        }
    }

    private fun com.google.firebase.firestore.DocumentSnapshot.toStoredProposal(): StoredProposal? {
        val json = getString("proposalJson") ?: return null
        val proposal = runCatching { ProposalJson.read(JSONObject(json)) }.getOrNull()
            ?: return null
        return StoredProposal(
            id = id,
            doctorEmail = getString("doctorEmail"),
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            proposal = proposal,
            status = getString("status") ?: StoredProposal.STATUS_PENDING,
        )
    }

    // ----- plumbing ---------------------------------------------------------------------------

    private fun backupMeta(db: FirebaseFirestore, uid: String): DocumentReference =
        db.collection(USERS).document(uid).collection(BACKUP).document(CURRENT)

    private fun throttle(db: FirebaseFirestore, uid: String, kind: String): DocumentReference =
        db.collection(USERS).document(uid).collection(THROTTLE).document(kind)

    private fun chunkId(index: Int): String = "%04d".format(index)

    private fun <T> notSetUp(): ApiResult<T> = ApiResult.Failed(SyncErrorKind.CLOUD_NOT_SET_UP)

    private fun <T> failed(kind: SyncErrorKind): ApiResult<T> = ApiResult.Failed(kind)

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
        const val CAREGIVER_APP = "caregiver"
        const val USERS = "users"
        const val BACKUP = "backup"
        const val CURRENT = "current"
        const val CHUNKS = "chunks"
        const val MEMBERS = "members"
        const val PATIENTS = "patients"
        const val PROPOSALS = "proposals"
        const val THROTTLE = "throttle"
        const val INVITES = "invites"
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
