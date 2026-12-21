package com.physiosaathi.sync

import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** What a family-link call came back with, including the two answers that are not failures. */
sealed interface CaregiverResult<out T> {
    data class Ok<T>(val value: T) : CaregiverResult<T>
    data class Failed(val kind: SyncErrorKind) : CaregiverResult<Nothing>

    /** No usable token is held: the screen should ask for the password (or Google) and retry. */
    data object NeedsSignIn : CaregiverResult<Nothing>

    /** Backup is not connected on this phone, so there is nothing to share yet. */
    data object NotConnected : CaregiverResult<Nothing>
}

/**
 * A patient's backup, parsed in memory for a family member to look at.
 *
 * This type is the whole safety story of the feature, so it is worth saying plainly:
 * a snapshot fetched as a caregiver is NEVER written into this phone's database and
 * never touches this phone's settings. [SyncRepository.restore] is the only code that
 * imports a backup, it works on the patient's own account, and nothing here calls it.
 * The parsed rows live in memory; the raw JSON may be kept in the separate caregiver
 * cache (see [CaregiverCache]) so the dashboard still opens offline.
 */
data class PatientSnapshot(
    val snapshot: BackupSnapshot,
    val profile: BackupProfile?,
    /** When the backup was written, as the backup itself records it. Null if it does not say. */
    val backupUpdatedAtMillis: Long?,
)

/** A cached backup copy: the raw JSON and when this phone fetched it. */
data class CachedBackup(val rawJson: String, val fetchedAtMillis: Long)

/**
 * Where a family member's copies live on this phone.
 *
 * A directory of its own, apart from the database and settings, holding the patient list
 * and one raw backup JSON per linked patient. Apart on purpose: clearing it (signing
 * out as a family member, signing out of the app, clearing all data) must be one
 * delete that cannot take the patient's own records with it.
 */
interface CaregiverCache {
    suspend fun savePatients(patients: List<LinkedPatient>)
    suspend fun patients(): List<LinkedPatient>
    suspend fun saveBackup(patientEmail: String, rawJson: String)
    suspend fun backup(patientEmail: String): CachedBackup?
    suspend fun clear()
}

/** [CaregiverCache] as files under [directory] (the app's private files dir). */
class FileCaregiverCache(private val directory: File) : CaregiverCache {

    override suspend fun savePatients(patients: List<LinkedPatient>) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val array = JSONArray()
        patients.forEach { patient ->
            array.put(
                JSONObject()
                    .put("email", patient.email)
                    .put("linkedAtMillis", patient.linkedAtMillis)
                    .put("backupUpdatedAtMillis", patient.backupUpdatedAtMillis ?: JSONObject.NULL)
                    .put("role", patient.role.name),
            )
        }
        File(directory, INDEX).writeText(array.toString(), Charsets.UTF_8)
        Unit
    }

    override suspend fun patients(): List<LinkedPatient> = withContext(Dispatchers.IO) {
        val file = File(directory, INDEX)
        if (!file.exists()) return@withContext emptyList()
        runCatching {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val row = array.getJSONObject(i)
                    add(
                        LinkedPatient(
                            email = row.getString("email"),
                            linkedAtMillis = row.optLong("linkedAtMillis"),
                            backupUpdatedAtMillis =
                                if (row.isNull("backupUpdatedAtMillis")) null
                                else row.getLong("backupUpdatedAtMillis"),
                            role = LinkRole.fromWire(row.optString("role")),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun saveBackup(patientEmail: String, rawJson: String) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        File(directory, fileNameFor(patientEmail)).writeText(rawJson, Charsets.UTF_8)
        Unit
    }

    override suspend fun backup(patientEmail: String): CachedBackup? = withContext(Dispatchers.IO) {
        val file = File(directory, fileNameFor(patientEmail))
        if (!file.exists()) return@withContext null
        runCatching { CachedBackup(file.readText(Charsets.UTF_8), file.lastModified()) }.getOrNull()
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        directory.deleteRecursively()
        Unit
    }

    /**
     * The patient's email hashed, not written: a file name is visible in places the
     * contents are not, and whose progress this phone is following is not public.
     */
    private fun fileNameFor(email: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(email.trim().lowercase().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".json"
    }

    private companion object {
        const val INDEX = "patients.json"
    }
}

/**
 * Family links, from both sides of them.
 *
 * Two roles, two sessions, kept apart:
 *
 *  - **The patient** inviting family uses the backup connection that already exists:
 *    the same server address, and the same account. A token already held for automatic
 *    backup is reused (and refreshed the same way automatic backup refreshes it);
 *    otherwise the patient proves who they are with their password or Google, exactly
 *    as in the Backup section. Nothing new is stored for this role.
 *  - **The family member** has their own account on the server and their own session:
 *    their own address, email and Keystore-encrypted token, in settings keys of their
 *    own. Their token must never land in the backup token's place, or this phone would
 *    start backing its records up into the family member's account.
 *
 * Tokens run out. When the server refuses a held token, it is refreshed once and the
 * call retried once, the same courtesy automatic backup gets; if that fails too, the
 * screen is told [CaregiverResult.NeedsSignIn] rather than shown a bare refusal.
 */
class CaregiverRepository(
    private val settings: SettingsRepository,
    private val cache: CaregiverCache,
    private val apiFactory: (String) -> CaregiverServer = { SyncApi(it) },
    private val encryptToken: (String) -> String? = TokenCipher::encrypt,
    private val decryptToken: (String) -> String? = TokenCipher::decrypt,
) {

    /** The patient's token, in memory only. The stored copy belongs to automatic backup. */
    private var patientToken: String? = null

    /** The family member's token, in memory; the stored copy is in their own settings keys. */
    private var caregiverToken: String? = null

    // ----- the patient side ---------------------------------------------------------------

    /** What the Family screen needs to know before it can offer anything. */
    data class PatientConnection(
        /** The backup server address, empty if backup was never connected. */
        val address: String,
        /** The patient allows records to leave this phone at all. */
        val backupAllowed: Boolean,
        /** When this phone last backed up, or null if it never has. */
        val lastSyncedAtMillis: Long?,
        /** A token is already held, so no password or Google sheet is needed to look. */
        val hasToken: Boolean,
    ) {
        /** A server address is set: backup has been connected at least once. */
        val hasAddress: Boolean get() = address.isNotBlank()

        /** Inviting family only makes sense once backup is connected and allowed. */
        val canInvite: Boolean get() = hasAddress && backupAllowed
    }

    suspend fun patientConnection(): PatientConnection = PatientConnection(
        address = settings.serverAddress(),
        backupAllowed = settings.backupAllowed(),
        lastSyncedAtMillis = settings.lastSyncedAt(),
        hasToken = patientToken != null || settings.storedBackupToken()?.let(decryptToken) != null,
    )

    /**
     * Who is linked, and whether an invite is waiting.
     *
     * Works even when backup is turned off or was never connected here beyond the
     * address: somebody who wants to see (and remove) who can read their records must
     * never be told to turn sharing back on first.
     */
    suspend fun links(credential: ServerCredential? = null): CaregiverResult<CaregiverLinks> =
        patientCall(credential) { api, token -> api.caregiverLinks(token) }

    /**
     * Makes a fresh invite code for [role]. Any earlier unused code for that role
     * stops working; a waiting invite for the other role is untouched.
     */
    suspend fun createInvite(
        role: LinkRole = LinkRole.CAREGIVER,
        credential: ServerCredential? = null,
    ): CaregiverResult<CaregiverInvite> {
        // Consent first, before any sign-in is sent anywhere: with backup turned off,
        // the patient has said their records stay on this phone, and an invite is a
        // promise that somebody else may read them.
        if (!settings.backupAllowed() || settings.serverAddress().isBlank()) {
            return CaregiverResult.NotConnected
        }
        return patientCall(credential) { api, token -> api.createInvite(token, role) }
    }

    /** Cancels the waiting invite for [role]. Cancelling one already gone is a success. */
    suspend fun cancelInvite(
        role: LinkRole = LinkRole.CAREGIVER,
        credential: ServerCredential? = null,
    ): CaregiverResult<Unit> =
        patientCall(credential) { api, token -> api.cancelInvite(token, role) }.alreadyGoneIsFine()

    /** Removes a family member's access. Removing somebody already gone is a success. */
    suspend fun revoke(email: String, credential: ServerCredential? = null): CaregiverResult<Unit> =
        patientCall(credential) { api, token -> api.revokeCaregiver(token, email) }.alreadyGoneIsFine()

    /** Proposals from linked doctors, waiting for the patient's decision. */
    suspend fun pendingProposals(
        credential: ServerCredential? = null,
    ): CaregiverResult<List<com.physiosaathi.domain.StoredProposal>> =
        patientCall(credential) { api, token -> api.pendingProposals(token) }

    /**
     * Accepts a proposal on the server. The plan change itself is made afterwards, on
     * this phone, by the caller -- server first, so a proposal from a doctor who has
     * since been removed is refused here and never applied.
     */
    suspend fun acceptProposal(
        proposalId: String,
        credential: ServerCredential? = null,
    ): CaregiverResult<Unit> =
        patientCall(credential) { api, token -> api.acceptProposal(token, proposalId) }

    /** Declines a proposal. Nothing on this phone changes. */
    suspend fun declineProposal(
        proposalId: String,
        credential: ServerCredential? = null,
    ): CaregiverResult<Unit> =
        patientCall(credential) { api, token -> api.declineProposal(token, proposalId) }

    private fun CaregiverResult<Unit>.alreadyGoneIsFine(): CaregiverResult<Unit> =
        if (this is CaregiverResult.Failed && kind == SyncErrorKind.NO_BACKUP_THERE) {
            CaregiverResult.Ok(Unit)
        } else {
            this
        }

    // ----- the family member side -----------------------------------------------------------

    /** The family member signed in on this phone, if any: their address and email. */
    data class CaregiverSession(val address: String, val email: String)

    suspend fun caregiverSession(): CaregiverSession? {
        val email = settings.caregiverEmail() ?: return null
        val address = settings.caregiverAddress()
        if (address.isBlank()) return null
        return CaregiverSession(address, email)
    }

    /** The address to pre-fill: theirs if they signed in before, else this phone's backup one. */
    suspend fun suggestedCaregiverAddress(): String =
        settings.caregiverAddress().ifBlank { settings.serverAddress() }

    /**
     * Signs the family member in to their own server account.
     *
     * A password sign-in never registers quietly: a mistyped email must come back as a
     * refusal, not manufacture an empty account and then blame the invite code.
     * Creating an account is asked for explicitly ([createAccount]). Google sign-in
     * makes the server account the first time, as it does for patients; if a password
     * account already holds that email the server says so
     * ([SyncErrorKind.PASSWORD_ACCOUNT_EXISTS]) and the screen tells them to sign in
     * with that password instead -- joining or deleting accounts is a patient decision
     * that belongs in Backup settings, not in a family member's first minute.
     *
     * @param email the address the account belongs to (from the form, or from Google).
     * @return the email signed in as.
     */
    suspend fun signInCaregiver(
        address: String,
        email: String,
        credential: ServerCredential,
        createAccount: Boolean = false,
    ): CaregiverResult<String> {
        val api = apiFactory(address.trim())
        val result = when (credential) {
            is ServerCredential.Google ->
                api.signInWithGoogle(credential.idToken, credential.accountPassword, credential.replaceExisting)
            is ServerCredential.Password ->
                if (createAccount) api.register(credential.email, credential.password)
                else api.signIn(credential.email, credential.password)
        }
        return when (result) {
            is ApiResult.Ok -> {
                caregiverToken = result.value
                settings.setCaregiverSession(address.trim(), email.trim(), encryptToken(result.value))
                CaregiverResult.Ok(email.trim())
            }
            is ApiResult.Failed -> CaregiverResult.Failed(result.kind)
        }
    }

    /** Redeems an invite code, linking this family member to the patient who made it. */
    suspend fun redeem(code: String): CaregiverResult<RedeemResult> {
        if (!InviteCode.isValid(code)) return CaregiverResult.Failed(SyncErrorKind.INVITE_INVALID)
        return caregiverCall { api, token -> api.redeemInvite(token, InviteCode.normalize(code)) }
    }

    /** Doctor: sends a plan-change proposal to a linked patient. Returns its id. */
    suspend fun sendProposal(
        patientEmail: String,
        proposal: com.physiosaathi.domain.DoctorProposal,
    ): CaregiverResult<String> =
        caregiverCall { api, token -> api.sendProposal(token, patientEmail, proposal) }

    /** Doctor: proposals already sent to one patient, and what became of them. */
    suspend fun sentProposals(
        patientEmail: String,
    ): CaregiverResult<List<com.physiosaathi.domain.StoredProposal>> =
        caregiverCall { api, token -> api.sentProposals(token, patientEmail) }

    /** Everyone this family member or doctor is linked to. Also refreshes the offline copy. */
    suspend fun patients(): CaregiverResult<List<LinkedPatient>> {
        val result = caregiverCall { api, token -> api.linkedPatients(token) }
        if (result is CaregiverResult.Ok) cache.savePatients(result.value)
        return result
    }

    /** The offline copy of the patient list, for a dashboard opened with no connection. */
    suspend fun cachedPatients(): List<LinkedPatient> = cache.patients()

    /**
     * One patient's progress, fetched and parsed in memory. See [PatientSnapshot] for
     * what must never happen to it. A copy is kept in the caregiver cache for offline
     * viewing; a backup this build cannot read is not cached.
     */
    suspend fun patientSnapshot(patient: LinkedPatient): CaregiverResult<PatientSnapshot> {
        val result = caregiverCall { api, token -> api.patientBackup(token, patient.email) }
        return when (result) {
            is CaregiverResult.Ok -> {
                val parsed = parseSnapshot(result.value, patient.backupUpdatedAtMillis)
                    ?: return CaregiverResult.Failed(SyncErrorKind.BACKUP_TOO_NEW)
                cache.saveBackup(patient.email, result.value.toString())
                CaregiverResult.Ok(parsed)
            }
            is CaregiverResult.Failed -> result
            CaregiverResult.NeedsSignIn -> CaregiverResult.NeedsSignIn
            CaregiverResult.NotConnected -> CaregiverResult.NotConnected
        }
    }

    /** The saved copy of a patient's progress, and when it was fetched. Null if none is saved. */
    suspend fun cachedSnapshot(patient: LinkedPatient): Pair<PatientSnapshot, Long>? {
        val cached = cache.backup(patient.email) ?: return null
        val json = runCatching { JSONObject(cached.rawJson) }.getOrNull() ?: return null
        val parsed = parseSnapshot(json, patient.backupUpdatedAtMillis) ?: return null
        return parsed to cached.fetchedAtMillis
    }

    private fun parseSnapshot(json: JSONObject, fallbackUpdatedAtMillis: Long?): PatientSnapshot? {
        val snapshot = BackupJson.read(json) ?: return null
        val recorded = json.optLong(Backup.Keys.UPDATED_AT, 0L)
        return PatientSnapshot(
            snapshot = snapshot,
            profile = BackupJson.readProfile(json),
            backupUpdatedAtMillis = when {
                recorded > 0 -> epochToMillis(recorded)
                else -> fallbackUpdatedAtMillis
            },
        )
    }

    /**
     * Signs the family member out on this phone and deletes their saved copies.
     * The link itself is untouched: signing in again brings the dashboard back.
     * Only the patient can end the link, from their own phone.
     */
    suspend fun signOutCaregiver() {
        val held = caregiverToken ?: settings.caregiverToken()?.let(decryptToken)
        val address = settings.caregiverAddress()
        caregiverToken = null
        settings.clearCaregiverSession()
        cache.clear()
        // Revoke on the server too, best-effort, so signing out ends the session there
        // and a token copied off this phone stops working at once. Local sign-out above
        // does not wait on it succeeding; an unrevoked token expires within a day.
        if (held != null && address.isNotBlank()) apiFactory(address).logout(held)
    }

    /**
     * Everything family-related held in memory or in the cache, forgotten.
     * For the app's own sign-out and clear-all-data: a phone changing hands must not
     * keep following somebody's recovery. (Settings keys are the caller's to clear
     * there; [signOutCaregiver] clears the family ones itself.)
     */
    suspend fun clearLocal() {
        val heldPatient = patientToken
        val patientAddress = settings.serverAddress()
        val heldCaregiver = caregiverToken ?: settings.caregiverToken()?.let(decryptToken)
        val caregiverAddress = settings.caregiverAddress()
        patientToken = null
        caregiverToken = null
        settings.clearCaregiverSession()
        cache.clear()
        // As in signOutCaregiver: revoke both tokens on the server, best-effort. The
        // patient's may already have been revoked by SyncRepository.forgetToken on the
        // same sign-out; asking again is a harmless 401.
        if (heldPatient != null && patientAddress.isNotBlank()) {
            apiFactory(patientAddress).logout(heldPatient)
        }
        if (heldCaregiver != null && caregiverAddress.isNotBlank() &&
            !(heldCaregiver == heldPatient && caregiverAddress == patientAddress)
        ) {
            apiFactory(caregiverAddress).logout(heldCaregiver)
        }
    }

    // ----- getting a token, and keeping it alive --------------------------------------------

    /**
     * Runs [call] as the patient, getting a token first if none is held.
     *
     * Token order: the one in memory, then the stored automatic-backup one, then a
     * fresh sign-in with [credential]. The patient's sign-in mirrors
     * [SyncRepository]'s: a password sign-in that is refused registers, because the
     * patient knows they have an account on this phone and should not have to know
     * whether the server has heard of them yet.
     */
    private suspend fun <T> patientCall(
        credential: ServerCredential?,
        call: suspend (CaregiverServer, String) -> ApiResult<T>,
    ): CaregiverResult<T> {
        val address = settings.serverAddress()
        if (address.isBlank()) return CaregiverResult.NotConnected
        val api = apiFactory(address)

        var fresh = false
        var token = patientToken ?: settings.storedBackupToken()?.let(decryptToken)
        if (token == null) {
            if (credential == null) return CaregiverResult.NeedsSignIn
            when (val auth = authenticatePatient(api, credential)) {
                is ApiResult.Ok -> {
                    token = auth.value
                    fresh = true
                    rememberPatientToken(auth.value)
                }
                is ApiResult.Failed -> return CaregiverResult.Failed(auth.kind)
            }
        }

        val first = call(api, token)
        if (first is ApiResult.Ok) {
            patientToken = token
            return CaregiverResult.Ok(first.value)
        }
        val kind = (first as ApiResult.Failed).kind
        if (kind != SyncErrorKind.SIGN_IN_REFUSED || fresh) return CaregiverResult.Failed(kind)

        // A held token the server refuses has run out (or the account went away).
        // Refresh once and retry once, as automatic backup does.
        val refreshed = api.refreshToken(token)
        if (refreshed is ApiResult.Failed) {
            patientToken = null
            // The stored copy is dead too; keeping it would fail automatic backup
            // every day until the patient happened to back up by hand. Unless it is a
            // different token from the one just refused: refreshing rotates, so another
            // part of the app may already have replaced the stored copy with a live
            // one, and clearing that would sign automatic backup out for no reason.
            // The next call picks the stored token up.
            if (settings.storedBackupToken()?.let(decryptToken) == token) {
                settings.setStoredBackupToken(null)
            }
            return if (credential == null) CaregiverResult.NeedsSignIn
            else CaregiverResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        }
        val freshToken = (refreshed as ApiResult.Ok).value
        rememberPatientToken(freshToken)
        return when (val second = call(api, freshToken)) {
            is ApiResult.Ok -> CaregiverResult.Ok(second.value)
            is ApiResult.Failed ->
                if (second.kind == SyncErrorKind.SIGN_IN_REFUSED && credential == null) {
                    CaregiverResult.NeedsSignIn
                } else {
                    CaregiverResult.Failed(second.kind)
                }
        }
    }

    private suspend fun authenticatePatient(
        api: CaregiverServer,
        credential: ServerCredential,
    ): ApiResult<String> = when (credential) {
        is ServerCredential.Google ->
            api.signInWithGoogle(credential.idToken, credential.accountPassword, credential.replaceExisting)
        is ServerCredential.Password -> {
            val signedIn = api.signIn(credential.email, credential.password)
            if (signedIn is ApiResult.Failed && signedIn.kind == SyncErrorKind.SIGN_IN_REFUSED) {
                // Registering can now answer ACCOUNT_EXISTS_ON_SERVER (the email is held
                // by an account with a different password). That is the honest answer
                // and the screen says it plainly.
                api.register(credential.email, credential.password)
            } else {
                signedIn
            }
        }
    }

    /**
     * Keeps a patient token the patient just proved is theirs.
     *
     * In memory always; in the automatic-backup slot only when automatic backup is on
     * and allowed, which is the same rule [SyncRepository] applies to a manual backup.
     * It is the patient's own token for the patient's own account, so this cannot point
     * backup at anybody else.
     */
    private suspend fun rememberPatientToken(fresh: String) {
        patientToken = fresh
        // The automatic-backup slot, under the same rule SyncRepository applies -- and
        // also when a token is already stored there: refreshing rotates, so leaving the
        // old token in the slot would leave a dead one for automatic backup to fail on.
        if ((settings.autoBackupOn() && settings.backupAllowed()) ||
            settings.storedBackupToken() != null
        ) {
            encryptToken(fresh)?.let { settings.setStoredBackupToken(it) }
        }
    }

    /** Runs [call] as the family member, with the same refresh-once courtesy. */
    private suspend fun <T> caregiverCall(
        call: suspend (CaregiverServer, String) -> ApiResult<T>,
    ): CaregiverResult<T> {
        val session = caregiverSession() ?: return CaregiverResult.NeedsSignIn
        val api = apiFactory(session.address)
        val token = caregiverToken ?: settings.caregiverToken()?.let(decryptToken)
            ?: return CaregiverResult.NeedsSignIn

        val first = call(api, token)
        if (first is ApiResult.Ok) {
            caregiverToken = token
            return CaregiverResult.Ok(first.value)
        }
        val kind = (first as ApiResult.Failed).kind
        if (kind != SyncErrorKind.SIGN_IN_REFUSED) return CaregiverResult.Failed(kind)

        val refreshed = api.refreshToken(token)
        if (refreshed is ApiResult.Failed) {
            caregiverToken = null
            // Only forget the stored copy if it is the token just refused. Refreshing
            // rotates, so a different stored token is a live replacement another call
            // already stored; the next call picks it up.
            if (settings.caregiverToken()?.let(decryptToken) == token) {
                settings.setCaregiverToken(null)
            }
            return CaregiverResult.NeedsSignIn
        }
        val freshToken = (refreshed as ApiResult.Ok).value
        caregiverToken = freshToken
        settings.setCaregiverToken(encryptToken(freshToken))
        return when (val second = call(api, freshToken)) {
            is ApiResult.Ok -> CaregiverResult.Ok(second.value)
            is ApiResult.Failed ->
                if (second.kind == SyncErrorKind.SIGN_IN_REFUSED) CaregiverResult.NeedsSignIn
                else CaregiverResult.Failed(second.kind)
        }
    }
}
