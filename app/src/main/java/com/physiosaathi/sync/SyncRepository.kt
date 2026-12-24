package com.physiosaathi.sync

import com.physiosaathi.data.db.BackupDao
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What happened when a backup or a restore was asked for. */
sealed interface SyncOutcome {
    data class UploadedAt(val millis: Long) : SyncOutcome
    data object Restored : SyncOutcome
    data object AlreadyUpToDate : SyncOutcome

    /** Both sides have changed since they last agreed: the patient has to choose. */
    data class BothChanged(val serverUpdatedAt: Long, val localChangedAt: Long) : SyncOutcome

    /** The cloud backup is gone. The account and this phone's data are untouched. */
    data object BackupDeleted : SyncOutcome

    /** The cloud account is gone, backup and all. This phone's data is untouched. */
    data object AccountDeleted : SyncOutcome

    data class Failed(val kind: SyncErrorKind) : SyncOutcome

    /** The patient turned backup off in Settings. Nothing was sent, fetched or deleted. */
    data object NotAllowed : SyncOutcome
}

/**
 * Keeping the patient's records in Firestore, and getting them back.
 *
 * The phone's own database is the working copy, so every screen opens and every exercise is
 * recorded without a connection. This class makes the cloud agree with it: a few seconds
 * after a change ([autoBackup]), when somebody logs in ([openRecords]), and when they press
 * the button in Settings ([sync]).
 *
 * Who is signed in is Firebase's to say. Nothing here holds a password or a token; every call
 * asks for the live sign-in and checks it is the person this phone's records belong to, so
 * one person's history can never be saved into another's account.
 */
class SyncRepository(
    private val backupDao: BackupDao,
    private val settings: SettingsRepository,
    private val apiFactory: (CloudRole) -> BackupServer,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    /** One at a time: an automatic save and a press of the button must not overlap. */
    private val turn = Mutex()

    private val api: BackupServer get() = apiFactory(CloudRole.PATIENT)

    /** The signed-in patient, or null when nobody is or when these records are not theirs. */
    private suspend fun session(): String? {
        val uid = api.liveSession() ?: return null
        val owner = settings.ownerUid()
        return uid.takeIf { owner == null || owner == uid }
    }

    /** Runs [action] as the signed-in patient, or says that they have to log in again. */
    private suspend fun asPatient(action: suspend (String) -> SyncOutcome): SyncOutcome =
        withContext(Dispatchers.IO) {
            turn.withLock {
                val uid = session() ?: return@withLock SyncOutcome.Failed(SyncErrorKind.SIGNED_OUT)
                action(uid)
            }
        }

    /** Works out what to do and does it, or reports that the patient must decide. */
    suspend fun sync(): SyncOutcome {
        if (!settings.backupAllowed()) return SyncOutcome.NotAllowed
        return asPatient { reconcile(it, mayUpload = true) }
    }

    /**
     * Straight after logging in: brings the account's records onto this phone, or sends up
     * what the phone already holds. A new account on a new phone has neither, and nothing
     * is sent for it.
     */
    suspend fun openRecords(): SyncOutcome {
        if (!settings.backupAllowed()) return SyncOutcome.NotAllowed
        return asPatient { reconcile(it, mayUpload = settings.autoBackupOn()) }
    }

    /**
     * Saves without being asked. Never settles a disagreement: if this phone and the cloud
     * have both changed, it is recorded for Settings and both copies are left alone.
     */
    suspend fun autoBackup(): SyncOutcome {
        val allowed = AutoBackup.shouldRun(
            enabled = settings.autoBackupOn(),
            backupAllowed = settings.backupAllowed(),
            signedIn = settings.isSignedIn() && session() != null,
        )
        if (!allowed) return SyncOutcome.NotAllowed
        val outcome = asPatient { reconcile(it, mayUpload = true) }
        settings.recordAutoBackup(now(), AutoBackup.isSuccess(outcome))
        return outcome
    }

    private suspend fun reconcile(uid: String, mayUpload: Boolean): SyncOutcome {
        val meta = api.backupUpdatedAt(uid)
        if (meta is ApiResult.Failed) return failed(meta.kind)
        val serverUpdatedAt = (meta as ApiResult.Ok).value

        val content = phoneContent()
        if (serverUpdatedAt == null && !content.hasRecords) return SyncOutcome.AlreadyUpToDate
        val lastSyncedAt = settings.lastSyncedAt()
        val localChangedAt = localChangedAt(content, lastSyncedAt)

        return when (Sync.decide(localChangedAt, serverUpdatedAt, lastSyncedAt)) {
            SyncDecision.UPLOAD -> if (mayUpload) upload(uid, content) else SyncOutcome.AlreadyUpToDate
            // The day's step total moves all day long. It is sent along, but on its own it is
            // never treated as a change that could disagree with another phone.
            SyncDecision.NOTHING_TO_DO ->
                if (mayUpload && content.hasRecords && settings.lastSyncedContent() != content.fingerprint) {
                    upload(uid, content)
                } else {
                    SyncOutcome.AlreadyUpToDate
                }
            SyncDecision.DOWNLOAD -> restore(uid, serverUpdatedAt ?: now())
            SyncDecision.ASK_THE_PATIENT -> SyncOutcome.BothChanged(
                serverUpdatedAt = serverUpdatedAt ?: 0L,
                localChangedAt = localChangedAt,
            )
        }
    }

    /**
     * When this phone last changed, or 0 when it has not changed since the two agreed.
     *
     * Told from the records themselves, not from the times written on them: an edited plan or
     * a removed medicine carries no time, and going by times alone would miss it.
     */
    private suspend fun localChangedAt(content: PhoneContent, lastSyncedAt: Long?): Long {
        // An empty phone has nothing to say. Calling it "changed" could replace years of
        // somebody's history in the cloud with nothing.
        if (!content.hasRecords) return 0L
        val synced = settings.lastSyncedContent()
        return when {
            synced != null && synced.substringBefore(':') == content.history -> 0L
            // Last synced by a version that kept no fingerprint: the times are all there is.
            synced == null && lastSyncedAt != null -> backupDao.lastRecordedAtMillis() ?: 0L
            else -> maxOf(now(), (lastSyncedAt ?: 0L) + 1)
        }
    }

    /** Whether there is anything on this phone that somebody would miss. */
    suspend fun phoneHasRecords(): Boolean = withContext(Dispatchers.IO) { phoneContent().hasRecords }

    /** Sends this phone's records up, whatever is in the cloud. Used after the patient chooses. */
    suspend fun forceUpload(): SyncOutcome = asPatient { upload(it, phoneContent()) }

    /** Brings the cloud records down, discarding what is on this phone. */
    suspend fun forceRestore(): SyncOutcome = asPatient { uid ->
        when (val meta = api.backupUpdatedAt(uid)) {
            is ApiResult.Ok -> restore(uid, meta.value ?: return@asPatient failed(SyncErrorKind.NO_BACKUP_THERE))
            is ApiResult.Failed -> failed(meta.kind)
        }
    }

    /** Turns saving by itself on or off. */
    suspend fun setAutoBackupOn(on: Boolean) = settings.setAutoBackupOn(on)

    /**
     * Deletes the records in the cloud and keeps the account and this phone's copy.
     *
     * Saving by itself goes off with it. Left on, it would put everything back within
     * seconds of somebody asking for it to be gone.
     */
    suspend fun deleteBackup(): SyncOutcome = asPatient { uid ->
        when (val result = api.deleteBackup(uid)) {
            is ApiResult.Ok -> {
                settings.setAutoBackupOn(false)
                settings.clearLastSyncedAt()
                SyncOutcome.BackupDeleted
            }
            is ApiResult.Failed -> failed(result.kind)
        }
    }

    /**
     * Deletes the whole account: the login, its entry and every record under it. This
     * phone's own copy is untouched.
     *
     * [credential] is asked for again because Firebase deletes an account only for somebody
     * who proved who they are in the last few minutes -- rightly, for something that cannot
     * be undone by whoever happens to pick the phone up.
     *
     * After [SyncErrorKind.DELETE_UNFINISHED] the login is still there, because only the account
     * itself may delete what is left of it: calling this again finishes it.
     */
    suspend fun deleteAccount(credential: ServerCredential): SyncOutcome = asPatient { uid ->
        val stillThere = when (val proof = api.confirmIdentity(uid, credential)) {
            is ApiResult.Ok -> proof.value
            is ApiResult.Failed -> return@asPatient SyncOutcome.Failed(proof.kind)
        }
        if (!stillThere) {
            api.logout(uid)
        } else if (api.deleteAccount(uid) is ApiResult.Failed) {
            return@asPatient SyncOutcome.Failed(SyncErrorKind.DELETE_UNFINISHED)
        }
        settings.clearLastSyncedAt()
        SyncOutcome.AccountDeleted
    }

    /** What this phone holds, ready to send, with a fingerprint to compare it by. */
    private class PhoneContent(val json: JSONObject, val hasRecords: Boolean) {
        private val steps = CloudRecords.hash(json.optJSONArray(Backup.Keys.DAY_STEPS)?.toString().orEmpty())

        /** Everything except the step totals and the moment it was read. */
        val history = CloudRecords.hash(
            json.keys().asSequence()
                .filter { it != Backup.Keys.UPDATED_AT && it != Backup.Keys.DAY_STEPS }
                .joinToString("\n") { key -> key + json.get(key) },
        )
        val fingerprint = "$history:$steps"
    }

    private suspend fun phoneContent(): PhoneContent {
        val json = JSONObject(snapshotJson())
        val anyRows = listOf(
            Backup.Keys.PLAN, Backup.Keys.MEDICINES, Backup.Keys.SESSIONS,
            Backup.Keys.DOSES, Backup.Keys.WALKS, Backup.Keys.WEIGHTS,
        ).any { (json.optJSONArray(it)?.length() ?: 0) > 0 }
        return PhoneContent(json, anyRows || settings.settings.first().patientName.isNotBlank())
    }

    /** The whole snapshot as JSON, exactly as the cloud backup stores it. */
    private suspend fun snapshotJson(): String {
        val snapshot = BackupSnapshot(
            planExercises = backupDao.planExercises(),
            medicines = backupDao.medicines(),
            sessions = backupDao.sessions(),
            doseLogs = backupDao.doseLogs(),
            walks = backupDao.walks(),
            daySteps = backupDao.daySteps(),
            weights = backupDao.weights(),
        )
        val me = settings.settings.first()
        val profile = BackupProfile(
            patientName = me.patientName,
            doctorName = me.doctorName,
            nextVisitEpochDay = me.nextVisit?.toEpochDay(),
            lastVisitEpochDay = me.lastVisit?.toEpochDay(),
            profile = me.profile,
            earnedAwards = settings.earnedAwards.first(),
        )
        return BackupJson.write(snapshot, profile, now()).toString()
    }

    /**
     * A locked copy of everything, as file text, for the patient to keep themselves.
     * No account and no server: the password they choose is the only key.
     */
    suspend fun exportEncrypted(password: CharArray): String =
        ExportCrypto.encrypt(snapshotJson(), password)

    /**
     * Restores from a locked export file. False if the password is wrong, the file
     * is not an export, or it was made by a newer version of the app. Replaces what
     * is on this phone, in one transaction, like a cloud restore.
     */
    suspend fun importEncrypted(text: String, password: CharArray): Boolean {
        val plain = ExportCrypto.decrypt(text, password) ?: return false
        val json = try {
            JSONObject(plain)
        } catch (e: Exception) {
            return false
        }
        return replacePhoneWith(json)
    }

    private suspend fun upload(uid: String, content: PhoneContent): SyncOutcome {
        // Asked again now that the records have been read: if somebody signed out and cleared
        // the phone in between, what was read may be half gone and must not be sent.
        if (session() != uid) return failed(SyncErrorKind.SIGNED_OUT)
        return when (val result = api.upload(uid, content.json)) {
            is ApiResult.Ok -> {
                settings.setSynced(result.value, content.fingerprint)
                SyncOutcome.UploadedAt(result.value)
            }
            is ApiResult.Failed -> failed(result.kind)
        }
    }

    private suspend fun restore(uid: String, serverUpdatedAt: Long): SyncOutcome =
        when (val result = api.download(uid)) {
            is ApiResult.Ok -> {
                if (replacePhoneWith(result.value)) {
                    settings.setSynced(serverUpdatedAt, phoneContent().fingerprint)
                    SyncOutcome.Restored
                } else {
                    failed(SyncErrorKind.BACKUP_TOO_NEW)
                }
            }
            is ApiResult.Failed -> failed(result.kind)
        }

    /** False, with nothing changed, if this version of the app cannot read [json]. */
    private suspend fun replacePhoneWith(json: JSONObject): Boolean {
        val snapshot = BackupJson.read(json) ?: return false
        // One transaction: a restore that stops halfway leaves the phone as it was.
        backupDao.replaceAll(snapshot)
        // Then the patient themselves. A backup from before the profile was included has
        // none, and that is fine: the plan and history come back and the details on this
        // phone are left alone rather than blanked.
        BackupJson.readProfile(json)?.let { p ->
            settings.restorePatientDetails(
                patientName = p.patientName,
                doctorName = p.doctorName,
                nextVisitEpochDay = p.nextVisitEpochDay,
                lastVisitEpochDay = p.lastVisitEpochDay,
                profile = p.profile,
            )
            if (p.earnedAwards.isNotEmpty()) settings.recordAwards(p.earnedAwards)
        }
        return true
    }

    /** The cloud refusing a sign-in it accepted before means it has ended: log in again. */
    private fun failed(kind: SyncErrorKind): SyncOutcome =
        SyncOutcome.Failed(if (kind == SyncErrorKind.SIGN_IN_REFUSED) SyncErrorKind.SIGNED_OUT else kind)

    /** Ends the cloud sign-in. The records stay, here and there. */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        api.liveSession()?.let { api.logout(it) }
        Unit
    }
}
