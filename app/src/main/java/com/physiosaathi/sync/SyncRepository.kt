package com.physiosaathi.sync

import com.physiosaathi.data.db.BackupDao
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DemoMedicines
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What happened when a backup or a restore was asked for. */
sealed interface SyncOutcome {
    data class UploadedAt(val millis: Long) : SyncOutcome
    data object Restored : SyncOutcome
    data object AlreadyUpToDate : SyncOutcome

    /** Both sides have changed since they last agreed: the patient has to choose. */
    data class BothChanged(val serverUpdatedAt: Long, val localChangedAt: Long) : SyncOutcome

    /** The backup on the server is gone. The account and this phone's data are untouched. */
    data object BackupDeleted : SyncOutcome

    /** The account is gone from the server, backup and all. This phone's data is untouched. */
    data object AccountDeleted : SyncOutcome

    data class Failed(val kind: SyncErrorKind) : SyncOutcome

    /** The patient turned backup off in Settings. Nothing was sent, fetched or deleted. */
    data object NotAllowed : SyncOutcome
}

/**
 * Backing the patient's own data up, and getting it back.
 *
 * Nothing here runs by itself. There is no background sync, no sync-on-launch and no
 * sync-on-change: a backup happens when somebody presses the button in Settings, and at no
 * other time. For an app that holds medical history on a metered connection in rural Punjab,
 * data leaving the phone should be something a person did, not something that happened.
 *
 * The password is held nowhere. It is passed in when a token is needed and forgotten
 * afterwards; only the token is kept, and only until the app is closed.
 *
 * Every action takes a [ServerCredential], so an account made with a password and one signed
 * in with Google back up the same way. The email-and-password overloads are kept for the
 * screens that already call them.
 */
class SyncRepository(
    private val backupDao: BackupDao,
    private val settings: SettingsRepository,
    private val apiFactory: (String) -> BackupServer = { SyncApi(it) },
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    /**
     * Deliberately in memory only.
     *
     * A token written to disk is a token somebody can lift off the phone. Signing in again
     * after the app restarts costs the patient a few seconds, once.
     */
    private var token: String? = null

    suspend fun serverAddress(): String = settings.serverAddress()

    suspend fun setServerAddress(url: String) = settings.setServerAddress(url.trim())

    suspend fun status(): SyncStatus = SyncStatus(
        enabled = settings.serverAddress().isNotBlank(),
        lastSyncedAtMillis = settings.lastSyncedAt(),
    )

    /** Whether a token is already held, so no credential is needed to talk to the server. */
    fun hasSession(): Boolean = token != null

    /**
     * Makes sure we hold a token, registering the account on the server the first time.
     *
     * Register-then-sign-in rather than asking which: the patient knows they have an account
     * on their phone and should not have to know whether the server has heard of them. A Google
     * sign-in needs no register step: the server makes the account the first time it sees one.
     */
    private suspend fun authenticate(credential: ServerCredential): ApiResult<String> {
        token?.let { return ApiResult.Ok(it) }
        val api = apiFactory(settings.serverAddress())
        val result = when (credential) {
            is ServerCredential.Google -> signInWithGoogle(api, credential)
            is ServerCredential.Password -> {
                val signedIn = api.signIn(credential.email, credential.password)
                if (signedIn is ApiResult.Failed && signedIn.kind == SyncErrorKind.SIGN_IN_REFUSED) {
                    api.register(credential.email, credential.password)
                } else {
                    signedIn
                }
            }
        }
        if (result is ApiResult.Ok) token = result.value
        return result
    }

    private suspend fun signInWithGoogle(api: BackupServer, credential: ServerCredential.Google) =
        api.signInWithGoogle(credential.idToken, credential.accountPassword, credential.replaceExisting)

    /**
     * Signs in, and never registers.
     *
     * [authenticate] registers when a sign-in is refused, which is right for a backup and wrong
     * for a deletion: it would create the account on the server purely in order to delete it,
     * and report success for an account that was never there. Somebody asking for their data to
     * be deleted deserves a straight answer about the account they actually have.
     */
    private suspend fun authenticateOnly(credential: ServerCredential): ApiResult<String> {
        token?.let { return ApiResult.Ok(it) }
        val api = apiFactory(settings.serverAddress())
        // A Google sign-in cannot be "sign in only": the server makes an account for a Google
        // identity it has not seen. That is harmless here, unlike a register with a mistyped
        // email -- Google has proved the address is this person's, so the empty account is
        // theirs, and recovering from it says plainly that nothing was backed up.
        val result = when (credential) {
            is ServerCredential.Google -> signInWithGoogle(api, credential)
            is ServerCredential.Password -> api.signIn(credential.email, credential.password)
        }
        if (result is ApiResult.Ok) token = result.value
        return result
    }

    /**
     * Brings an account's backup down onto a phone that has never seen it.
     *
     * This is the lost-phone path. It signs in and never registers, because registering here
     * would quietly manufacture an empty account for somebody who mistyped their email and then
     * tell them their records are gone. A wrong email has to come back as a refused sign-in.
     *
     * Takes the address as an argument rather than reading it from settings: on a new phone
     * there is nothing in settings yet, and the patient is typing it on the page that calls this.
     */
    suspend fun recoverOnThisDevice(address: String, email: String, password: String): SyncOutcome =
        recoverOnThisDevice(address, ServerCredential.Password(email, password))

    suspend fun recoverOnThisDevice(address: String, credential: ServerCredential): SyncOutcome =
        withContext(Dispatchers.IO) {
            setServerAddress(address)
            val auth = authenticateOnly(credential)
            if (auth is ApiResult.Failed) return@withContext failed(auth.kind)
            restore((auth as ApiResult.Ok).value)
        }

    /**
     * Deletes the backup from the server and keeps the account.
     *
     * The data on this phone is not touched. Somebody deleting the copy on a server has said
     * nothing about the copy in their hand.
     */
    suspend fun deleteBackup(email: String, password: String): SyncOutcome =
        deleteBackup(ServerCredential.Password(email, password))

    suspend fun deleteBackup(credential: ServerCredential): SyncOutcome =
        withContext(Dispatchers.IO) {
            val auth = authenticateOnly(credential)
            if (auth is ApiResult.Failed) return@withContext failed(auth.kind)
            when (val result = apiFactory(settings.serverAddress()).deleteBackup((auth as ApiResult.Ok).value)) {
                is ApiResult.Ok -> {
                    // There is no longer anything up there to have synced with.
                    settings.clearLastSyncedAt()
                    SyncOutcome.BackupDeleted
                }
                is ApiResult.Failed -> failed(result.kind)
            }
        }

    /**
     * Deletes the whole account from the server.
     *
     * Required by Google Play of any app that lets people make an account, and right in any
     * case for one holding somebody's medical history. The phone keeps its data and its local
     * sign-in: this removes what is on the server, which is the part the patient cannot see.
     */
    suspend fun deleteAccount(email: String, password: String): SyncOutcome =
        deleteAccount(ServerCredential.Password(email, password))

    suspend fun deleteAccount(credential: ServerCredential): SyncOutcome =
        withContext(Dispatchers.IO) {
            val auth = authenticateOnly(credential)
            if (auth is ApiResult.Failed) return@withContext failed(auth.kind)
            when (val result = apiFactory(settings.serverAddress()).deleteAccount((auth as ApiResult.Ok).value)) {
                is ApiResult.Ok -> {
                    settings.clearLastSyncedAt()
                    // The token names an account that no longer exists.
                    token = null
                    SyncOutcome.AccountDeleted
                }
                is ApiResult.Failed -> failed(result.kind)
            }
        }

    /** Sends this phone's data up, whatever is on the server. Used after the patient chooses. */
    suspend fun forceUpload(email: String, password: String): SyncOutcome =
        forceUpload(ServerCredential.Password(email, password))

    suspend fun forceUpload(credential: ServerCredential): SyncOutcome =
        withContext(Dispatchers.IO) {
            val auth = authenticate(credential)
            if (auth is ApiResult.Failed) return@withContext failed(auth.kind)
            val held = (auth as ApiResult.Ok).value
            upload(held)
        }

    /** Brings the server's data down, discarding what is on this phone. */
    suspend fun forceRestore(email: String, password: String): SyncOutcome =
        forceRestore(ServerCredential.Password(email, password))

    suspend fun forceRestore(credential: ServerCredential): SyncOutcome =
        withContext(Dispatchers.IO) {
            val auth = authenticate(credential)
            if (auth is ApiResult.Failed) return@withContext failed(auth.kind)
            val held = (auth as ApiResult.Ok).value
            restore(held)
        }

    /**
     * Works out what to do and does it, or reports that the patient must decide.
     */
    suspend fun sync(email: String, password: String): SyncOutcome =
        sync(ServerCredential.Password(email, password))

    suspend fun sync(credential: ServerCredential): SyncOutcome = withContext(Dispatchers.IO) {
        // Checked before authenticating, not after: somebody who has said their records may
        // not leave the phone should not have their address and password sent to a server
        // just to be told no.
        if (!settings.backupAllowed()) return@withContext SyncOutcome.NotAllowed

        val auth = authenticate(credential)
        if (auth is ApiResult.Failed) return@withContext failed(auth.kind)
        val held = (auth as ApiResult.Ok).value
        val api = apiFactory(settings.serverAddress())

        val meta = api.backupUpdatedAt(held)
        if (meta is ApiResult.Failed) return@withContext failed(meta.kind)
        val serverUpdatedAt = (meta as ApiResult.Ok).value

        val localChangedAt = backupDao.lastRecordedAtMillis() ?: 0L
        val lastSyncedAt = settings.lastSyncedAt()

        when (Sync.decide(localChangedAt, serverUpdatedAt, lastSyncedAt)) {
            SyncDecision.UPLOAD -> upload(held)
            SyncDecision.DOWNLOAD -> restore(held)
            SyncDecision.NOTHING_TO_DO -> SyncOutcome.AlreadyUpToDate
            SyncDecision.ASK_THE_PATIENT -> SyncOutcome.BothChanged(
                serverUpdatedAt = serverUpdatedAt ?: 0L,
                localChangedAt = localChangedAt,
            )
        }
    }

    /** The whole snapshot as JSON, exactly as the server backup sends it. */
    private suspend fun snapshotJson(): String {
        // Sample medicines loaded for a demo are left out: a demo is not anybody's history.
        val snapshot = DemoMedicines.withoutDemo(
            BackupSnapshot(
                planExercises = backupDao.planExercises(),
                medicines = backupDao.medicines(),
                sessions = backupDao.sessions(),
                doseLogs = backupDao.doseLogs(),
                walks = backupDao.walks(),
                daySteps = backupDao.daySteps(),
            ),
            settings.demoMedicineIds(),
        )
        val me = settings.settings.first()
        val profile = BackupProfile(
            patientName = me.patientName,
            doctorName = me.doctorName,
            nextVisitEpochDay = me.nextVisit?.toEpochDay(),
            lastVisitEpochDay = me.lastVisit?.toEpochDay(),
            profile = me.profile,
            stepGoal = me.stepGoal,
            strideCm = me.strideCm,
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
     * is on this phone, in one transaction, like a server restore.
     */
    suspend fun importEncrypted(text: String, password: CharArray): Boolean {
        val plain = ExportCrypto.decrypt(text, password) ?: return false
        val json = try {
            org.json.JSONObject(plain)
        } catch (e: Exception) {
            return false
        }
        val snapshot = BackupJson.read(json) ?: return false
        backupDao.replaceAll(snapshot)
        settings.setDemoMedicineIds(emptySet())
        BackupJson.readProfile(json)?.let { p ->
            settings.restorePatientDetails(
                patientName = p.patientName,
                doctorName = p.doctorName,
                nextVisitEpochDay = p.nextVisitEpochDay,
                lastVisitEpochDay = p.lastVisitEpochDay,
                profile = p.profile,
                stepGoal = p.stepGoal,
                strideCm = p.strideCm,
            )
        }
        return true
    }

    private suspend fun upload(held: String): SyncOutcome {
        val api = apiFactory(settings.serverAddress())
        return when (val result = api.upload(held, org.json.JSONObject(snapshotJson()))) {
            is ApiResult.Ok -> {
                settings.setLastSyncedAt(result.value)
                SyncOutcome.UploadedAt(result.value)
            }
            is ApiResult.Failed -> failed(result.kind)
        }
    }

    private suspend fun restore(held: String): SyncOutcome {
        val api = apiFactory(settings.serverAddress())
        return when (val result = api.download(held)) {
            is ApiResult.Ok -> {
                val snapshot = BackupJson.read(result.value)
                    ?: return failed(SyncErrorKind.BACKUP_TOO_NEW)
                // One transaction: a restore that stops halfway leaves the phone as it was.
                backupDao.replaceAll(snapshot)
                // The restore replaced every medicine, sample ones included. Forget their ids,
                // or a restored medicine that happens to reuse one would be taken for a sample.
                settings.setDemoMedicineIds(emptySet())
                // Then the patient themselves. A backup from before the profile was included
                // has none, and that is fine: the plan and history come back and the details
                // on this phone are left alone rather than blanked.
                BackupJson.readProfile(result.value)?.let { p ->
                    settings.restorePatientDetails(
                        patientName = p.patientName,
                        doctorName = p.doctorName,
                        nextVisitEpochDay = p.nextVisitEpochDay,
                        lastVisitEpochDay = p.lastVisitEpochDay,
                        profile = p.profile,
                        stepGoal = p.stepGoal,
                        strideCm = p.strideCm,
                    )
                }
                settings.setLastSyncedAt(result.value.optLong(Backup.Keys.UPDATED_AT, now()))
                SyncOutcome.Restored
            }
            is ApiResult.Failed -> failed(result.kind)
        }
    }

    /**
     * A failure, and if the server refused the token, the token is dropped too.
     *
     * Tokens run out (the reference server's last 24 hours) and accounts get deleted elsewhere.
     * Keeping a token the server has refused would fail every later press of the button until
     * the app was closed, with nothing the patient could do about it.
     */
    private fun failed(kind: SyncErrorKind): SyncOutcome {
        if (kind == SyncErrorKind.SIGN_IN_REFUSED) token = null
        return SyncOutcome.Failed(kind)
    }

    /** Forgets the token. Called on sign-out; the data itself is untouched. */
    fun forgetToken() {
        token = null
    }
}
