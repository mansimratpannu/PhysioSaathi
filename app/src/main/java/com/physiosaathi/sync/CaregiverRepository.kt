package com.physiosaathi.sync

import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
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
                    .put("role", patient.role.name)
                    .put("name", patient.name ?: JSONObject.NULL)
                    .put("shareId", patient.shareId ?: JSONObject.NULL),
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
                            name = if (row.isNull("name")) null else row.getString("name"),
                            shareId = if (row.isNull("shareId")) null else row.getString("shareId"),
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
 *  - **The patient** inviting family is the person signed in to the app, so the live
 *    Firebase sign-in is used and nothing is stored for this role. Only if that sign-in
 *    has ended are they asked for their password or Google again.
 *  - **The family member**, or a doctor, has their own cloud account and their own session:
 *    their own email and Keystore-encrypted session marker, in settings keys of their
 *    own, on a Firebase app of their own, so this phone can never start saving its
 *    records into the family member's account.
 *
 * Tokens run out. When the server refuses a held token, it is refreshed once and the
 * call retried once, the same courtesy automatic backup gets; if that fails too, the
 * screen is told [CaregiverResult.NeedsSignIn] rather than shown a bare refusal.
 */
class CaregiverRepository(
    private val settings: SettingsRepository,
    private val cache: CaregiverCache,
    private val apiFactory: (CloudRole) -> CaregiverServer,
    private val encryptToken: (String) -> String? = TokenCipher::encrypt,
    private val decryptToken: (String) -> String? = TokenCipher::decrypt,
) {

    /** The family member's token, in memory; the stored copy is in their own settings keys. */
    private var caregiverToken: String? = null

    // ----- the patient side ---------------------------------------------------------------

    /** What the Family screen needs to know before it can offer anything. */
    data class PatientConnection(
        /** Whether cloud backup has been connected on this phone at least once. */
        val connected: Boolean,
        /** The patient allows records to leave this phone at all. */
        val backupAllowed: Boolean,
        /** When this phone last backed up, or null if it never has. */
        val lastSyncedAtMillis: Long?,
        /** A token is already held, so no password or Google sheet is needed to look. */
        val hasToken: Boolean,
    ) {
        /** Inviting family only makes sense once backup is connected and allowed. */
        val canInvite: Boolean get() = connected && backupAllowed
    }

    suspend fun patientConnection(): PatientConnection = PatientConnection(
        connected = settings.cloudConnectedEffective(
            apiFactory(CloudRole.PATIENT).hasLiveSession(),
        ),
        backupAllowed = settings.backupAllowed(),
        lastSyncedAtMillis = settings.lastSyncedAt(),
        hasToken = apiFactory(CloudRole.PATIENT).hasLiveSession(),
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
        if (!settings.backupAllowed() ||
            !settings.cloudConnectedEffective(apiFactory(CloudRole.PATIENT).hasLiveSession())
        ) {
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

    /** The plan this patient's doctor gave them, or null when there is none. */
    suspend fun doctorPlan(): CaregiverResult<StoredPlan?> =
        patientCall(null) { api, token -> api.ownPlan(token) }

    /** Tells the doctor that this phone now follows version [rev] of their plan. */
    suspend fun confirmPlan(rev: Int): CaregiverResult<Unit> =
        patientCall(null) { api, token -> api.confirmPlan(token, rev) }

    // ----- IDs, and doctors asking to be linked -----------------------------------------------

    /**
     * This patient's own ID. Kept on the phone once known, because the place it is needed is a
     * clinic with no signal; fetched, and made if it has to be, the first time.
     */
    suspend fun patientShareId(): CaregiverResult<String?> {
        settings.shareId.first()?.let { return CaregiverResult.Ok(it) }
        val result = patientCall(null) { api, token -> api.shareId(token) }
        if (result is CaregiverResult.Ok) result.value?.let { settings.setShareId(it) }
        return result
    }

    /** The same for the doctor signed in on this phone. */
    suspend fun doctorShareId(): CaregiverResult<String?> {
        settings.caregiverShareId()?.let { return CaregiverResult.Ok(it) }
        val result = caregiverCall { api, token -> api.shareId(token) }
        if (result is CaregiverResult.Ok) result.value?.let { settings.setCaregiverShareId(it) }
        return result
    }

    /**
     * Lets a doctor find this patient by email address. Done once for each account; until the
     * address is verified it fails quietly, and is tried again the next time.
     */
    suspend fun listEmail(): CaregiverResult<Unit> {
        if (settings.emailListed()) return CaregiverResult.Ok(Unit)
        val result = patientCall(null) { api, token -> api.listEmail(token) }
        if (result is CaregiverResult.Ok) settings.setEmailListed()
        return result
    }

    /** Doctors waiting for this patient's answer. */
    suspend fun waitingRequests(): CaregiverResult<List<LinkRequest>> =
        patientCall(null) { api, token -> api.waitingRequests(token) }

    /**
     * Links the doctor who sent [request]. With backup turned off the patient has said their
     * records stay on this phone, so it is refused here, as an invite would be.
     */
    suspend fun acceptRequest(
        request: LinkRequest,
        credential: ServerCredential? = null,
    ): CaregiverResult<Unit> {
        if (!settings.backupAllowed()) return CaregiverResult.NotConnected
        return patientCall(credential) { api, token -> api.acceptRequest(token, request.doctorUid) }
    }

    /** Says no. Always possible, and a request that has since gone is as good as declined. */
    suspend fun declineRequest(
        request: LinkRequest,
        credential: ServerCredential? = null,
    ): CaregiverResult<Unit> =
        patientCall(credential) { api, token -> api.declineRequest(token, request.doctorUid) }
            .alreadyGoneIsFine(SyncErrorKind.REQUEST_GONE)

    /** Doctor: looks up a patient by email address or ID. */
    suspend fun findPatient(query: PatientQuery): CaregiverResult<FoundPatient> =
        caregiverCall { api, token -> api.findPatient(token, query) }

    /** Doctor: asks a patient they have found. */
    suspend fun sendRequest(patient: FoundPatient): CaregiverResult<Unit> =
        caregiverCall { api, token -> api.sendRequest(token, patient) }

    /** Doctor: requests that have not become a link, newest first. */
    suspend fun sentRequests(): CaregiverResult<List<LinkRequest>> =
        caregiverCall { api, token -> api.sentRequests(token) }

    /**
     * Doctor: takes back a request. Failed with REQUEST_GONE when the patient answered first,
     * which the doctor has to be told: a yes means they now have a patient.
     */
    suspend fun withdrawRequest(request: LinkRequest): CaregiverResult<Unit> =
        caregiverCall { api, token -> api.withdrawRequest(token, request.patientUid) }

    private fun CaregiverResult<Unit>.alreadyGoneIsFine(
        gone: SyncErrorKind = SyncErrorKind.NO_BACKUP_THERE,
    ): CaregiverResult<Unit> =
        if (this is CaregiverResult.Failed && kind == gone) {
            CaregiverResult.Ok(Unit)
        } else {
            this
        }

    // ----- the family member side -----------------------------------------------------------

    /** The family member signed in on this phone, if any. */
    data class CaregiverSession(val email: String)

    suspend fun caregiverSession(): CaregiverSession? =
        settings.caregiverEmail()?.let { CaregiverSession(it) }

    /**
     * Signs the family member in to their own server account.
     *
     * A password sign-in never registers quietly: a mistyped email must come back as a
     * refusal, not manufacture an empty account and then blame the invite code.
     * Creating an account is asked for explicitly ([createAccount]). Google sign-in
     * makes the account the first time; if a password account already holds that email and
     * Firebase will not join them, they are told to sign in with that password instead.
     *
     * @param email the address the account belongs to (from the form, or from Google).
     * @return the email signed in as.
     */
    suspend fun signInCaregiver(
        email: String,
        credential: ServerCredential,
        createAccount: Boolean = false,
    ): CaregiverResult<String> {
        val api = apiFactory(CloudRole.CAREGIVER)
        return when (val result = api.authenticate(credential, createAccount)) {
            is ApiResult.Ok -> {
                adoptSession(email.trim(), result.value)
                // A new account gets its entry here too. Somebody who is already a patient or a
                // doctor keeps the entry they have. Best effort: following a patient needs
                // only the invite code, and the next sign-in tries again.
                val entry = api.accountEntry(result.value)
                if (entry is ApiResult.Ok && entry.value?.role == null) {
                    api.saveAccountEntry(result.value, AccountRole.FAMILY, entry.value?.name.orEmpty())
                }
                CaregiverResult.Ok(email.trim())
            }
            is ApiResult.Failed -> CaregiverResult.Failed(result.kind)
        }
    }

    /**
     * Follows patients as whoever just signed in: a family member here, or a doctor from
     * the login page. Copies saved for a different account are deleted first.
     */
    suspend fun adoptSession(email: String, token: String) {
        if (settings.caregiverEmail() != email) cache.clear()
        caregiverToken = token
        settings.setCaregiverSession(email, encryptToken(token))
    }

    /** Redeems an invite code, linking this family member to the patient who made it. */
    suspend fun redeem(code: String): CaregiverResult<RedeemResult> {
        if (!InviteCode.isValid(code)) return CaregiverResult.Failed(SyncErrorKind.INVITE_INVALID)
        return caregiverCall { api, token -> api.redeemInvite(token, InviteCode.normalize(code)) }
    }

    /** Doctor: the plan this patient has from a doctor, or null when nobody has sent one. */
    suspend fun patientPlan(patientEmail: String): CaregiverResult<StoredPlan?> =
        caregiverCall { api, token -> api.patientPlan(token, patientEmail) }

    /**
     * Doctor: gives the patient [plan], in the place of version [afterRev]. It starts on their
     * phone by itself, so one that does not make sense is refused before it leaves this one.
     */
    suspend fun sendPlan(patientEmail: String, plan: DoctorPlan, afterRev: Int): CaregiverResult<StoredPlan> {
        require(plan.problem() == null) { "Checked by the screen: ${plan.problem()}" }
        return caregiverCall { api, token -> api.sendPlan(token, patientEmail, plan, afterRev) }
    }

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
        caregiverToken = null
        settings.clearCaregiverSession()
        cache.clear()
        // Sign out of the cloud too, best-effort, so the session ends there and not
        // just on this phone. Local sign-out above does not wait on it succeeding.
        val api = apiFactory(CloudRole.CAREGIVER)
        (held ?: api.liveSession())?.let { api.logout(it) }
    }

    /** The account signed in here, as far as a question about deleting it needs to know. */
    data class AccountToDelete(val role: AccountRole, val hasPassword: Boolean)

    /**
     * Whose account would go. [SyncErrorKind.ACCOUNT_IS_A_PATIENTS] when it is a patient's as
     * well: anybody may follow a relative with the account they already have, and nobody deleting
     * "the family account" means their own exercise history.
     */
    suspend fun accountToDelete(): CaregiverResult<AccountToDelete> = caregiverCall { api, token ->
        when (val role = roleToDelete(api, token)) {
            is ApiResult.Ok -> ApiResult.Ok(AccountToDelete(role.value, api.hasPassword(token)))
            is ApiResult.Failed -> role
        }
    }

    private suspend fun roleToDelete(api: CaregiverServer, token: String): ApiResult<AccountRole> {
        val role = when (val entry = api.accountEntry(token)) {
            // No entry is what a deletion that stopped just before the end leaves behind.
            is ApiResult.Ok -> entry.value?.role ?: AccountRole.FAMILY
            is ApiResult.Failed -> return entry
        }
        if (role == AccountRole.PATIENT) return ApiResult.Failed(SyncErrorKind.ACCOUNT_IS_A_PATIENTS)
        // Accounts from before there were roles are marked as family when they first sign in
        // here, whatever is saved in them.
        return when (val saved = api.backupUpdatedAt(token)) {
            is ApiResult.Ok ->
                if (saved.value == null) ApiResult.Ok(role)
                else ApiResult.Failed(SyncErrorKind.ACCOUNT_IS_A_PATIENTS)
            is ApiResult.Failed -> saved
        }
    }

    /**
     * Deletes the account signed in here, for good: its login, entry and ID, its links to
     * patients and its requests to them. The saved copies on this phone go last. A plan a doctor
     * sent is the patient's and stays with them; the rules let nobody else delete it.
     *
     * [credential] is asked for again, as for a patient (see [SyncRepository.deleteAccount]).
     * Until the deletion has gone all the way through the session is kept, because only the
     * account itself may delete what is left of it: after
     * [SyncErrorKind.DELETE_UNFINISHED], calling this again finishes it.
     */
    suspend fun deleteAccount(credential: ServerCredential): CaregiverResult<Unit> {
        val api = apiFactory(CloudRole.CAREGIVER)
        val uid = api.liveSession() ?: return CaregiverResult.NeedsSignIn
        val stillThere = when (val proof = api.confirmIdentity(uid, credential)) {
            is ApiResult.Ok -> proof.value
            is ApiResult.Failed -> return CaregiverResult.Failed(proof.kind)
        }
        if (stillThere) {
            // Again, because it may have become a patient's since the question was put.
            val role = roleToDelete(api, uid)
            if (role is ApiResult.Failed) return CaregiverResult.Failed(role.kind)
        }
        // Leaving the page must not stop it between the last deletion there and the one here.
        return withContext(NonCancellable) {
            if (stillThere && api.deleteAccount(uid) is ApiResult.Failed) {
                CaregiverResult.Failed(SyncErrorKind.DELETE_UNFINISHED)
            } else {
                clearLocal()
                CaregiverResult.Ok(Unit)
            }
        }
    }

    /**
     * Everything family-related held in memory or in the cache, forgotten.
     * For the app's own sign-out and clear-all-data: a phone changing hands must not
     * keep following somebody's recovery. (Settings keys are the caller's to clear
     * there; [signOutCaregiver] clears the family ones itself.)
     */
    suspend fun clearLocal() {
        val heldCaregiver = caregiverToken ?: settings.caregiverToken()?.let(decryptToken)
        caregiverToken = null
        settings.clearCaregiverSession()
        cache.clear()
        // As in signOutCaregiver, best-effort. The patient's own sign-in is
        // SyncRepository.signOut's to end.
        val api = apiFactory(CloudRole.CAREGIVER)
        (heldCaregiver ?: api.liveSession())?.let { api.logout(it) }
    }

    // ----- getting a token, and keeping it alive --------------------------------------------

    /**
     * Runs [call] as the patient signed in to the app.
     *
     * If that sign-in has ended, [credential] starts it again; without one the screen is
     * told to ask. Never registers: accounts are made on the login page and nowhere else.
     */
    private suspend fun <T> patientCall(
        credential: ServerCredential?,
        call: suspend (CaregiverServer, String) -> ApiResult<T>,
    ): CaregiverResult<T> {
        val api = apiFactory(CloudRole.PATIENT)
        if (!settings.cloudConnectedEffective(api.hasLiveSession())) return CaregiverResult.NotConnected

        val token = api.liveSession() ?: run {
            if (credential == null) return CaregiverResult.NeedsSignIn
            when (val auth = api.authenticate(credential)) {
                is ApiResult.Ok -> auth.value
                is ApiResult.Failed -> return CaregiverResult.Failed(auth.kind)
            }
        }
        // These records are somebody's. An invite made as anybody else would share the
        // wrong person's.
        val owner = settings.ownerUid()
        if (owner != null && owner != token) return CaregiverResult.Failed(SyncErrorKind.SIGNED_OUT)

        val first = call(api, token)
        if (first is ApiResult.Ok) return CaregiverResult.Ok(first.value)
        val kind = (first as ApiResult.Failed).kind
        if (kind != SyncErrorKind.SIGN_IN_REFUSED) return CaregiverResult.Failed(kind)

        // The sign-in may only be stale: refresh it once and try once more.
        if (api.refreshToken(token) is ApiResult.Failed) return CaregiverResult.NeedsSignIn
        return when (val second = call(api, token)) {
            is ApiResult.Ok -> CaregiverResult.Ok(second.value)
            is ApiResult.Failed ->
                if (second.kind == SyncErrorKind.SIGN_IN_REFUSED) CaregiverResult.NeedsSignIn
                else CaregiverResult.Failed(second.kind)
        }
    }

    /** Runs [call] as the family member, with the same refresh-once courtesy. */
    private suspend fun <T> caregiverCall(
        call: suspend (CaregiverServer, String) -> ApiResult<T>,
    ): CaregiverResult<T> {
        caregiverSession() ?: return CaregiverResult.NeedsSignIn
        val api = apiFactory(CloudRole.CAREGIVER)
        val token = caregiverToken ?: settings.caregiverToken()?.let(decryptToken) ?: api.liveSession()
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
