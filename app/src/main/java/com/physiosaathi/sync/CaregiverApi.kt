package com.physiosaathi.sync

import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.StoredProposal
import org.json.JSONObject

/**
 * The linked family/doctor side of the backup server.
 *
 * A patient who already backs up can invite a family member or a doctor. They sign in
 * with their OWN account on the same server, redeem the invite code once, and can then
 * read the patient's backup. A family member is read-only. A doctor is read-only too,
 * with one addition: they may send plan-change proposals, which change nothing until
 * the patient accepts them on their own phone (see domain/DoctorProposal.kt).
 *
 * The endpoints (all need the usual server token, see [BackupServer]):
 *   POST   /v1/caregiver/invites {role}            -> {code, expiresAt, role}
 *   DELETE /v1/caregiver/invites?role=DOCTOR       -> 204
 *   POST   /v1/caregiver/redeem {code}             -> {patientEmail, linkedAt, role}
 *   GET    /v1/caregiver/patients                  -> {patients:[{email, linkedAt, backupUpdatedAt, role}]}
 *   GET    /v1/caregiver/patients/{email}/backup   -> the backup JSON (404: none / not linked)
 *   GET    /v1/caregiver/links                     -> {links:[{email, linkedAt, role}],
 *                                                      pendingInvites:[{role, expiresAt}]}
 *   DELETE /v1/caregiver/links/{email}             -> 204 (either role)
 *   POST   /v1/doctor/patients/{email}/proposals {proposal:{...}} -> {id, createdAt}
 *   GET    /v1/doctor/patients/{email}/proposals   -> {proposals:[...]} (the doctor's own)
 *   GET    /v1/doctor/proposals                    -> {proposals:[...]} (waiting for the patient)
 *   POST   /v1/doctor/proposals/{id}/accept        -> the patient accepts
 *   POST   /v1/doctor/proposals/{id}/decline       -> the patient declines
 *
 * One active invite per patient per role: inviting a doctor does not disturb a waiting
 * family invite, and the other way round.
 */

/** What a linked person is to the patient. Decided by the invite, never by the redeemer. */
enum class LinkRole {
    CAREGIVER,
    DOCTOR;

    companion object {
        /** Unknown or missing reads as CAREGIVER: the lesser access, never the greater. */
        fun fromWire(value: String?): LinkRole =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: CAREGIVER
    }
}

/** A fresh invite code, shown to the patient once. The server never returns it again. */
data class CaregiverInvite(
    val code: String,
    val expiresAtMillis: Long,
    val role: LinkRole = LinkRole.CAREGIVER,
)

/** Somebody the patient has linked, who can read their backup. */
data class LinkedViewer(
    val email: String,
    val linkedAtMillis: Long,
    val role: LinkRole = LinkRole.CAREGIVER,
)

/** An invite still waiting to be used. The code itself is not kept by the server. */
data class PendingInvite(val role: LinkRole, val expiresAtMillis: Long)

/** The patient's view: who is linked, and which invites are still waiting. */
data class CaregiverLinks(
    val links: List<LinkedViewer> = emptyList(),
    val pendingInvites: List<PendingInvite> = emptyList(),
) {
    fun linked(role: LinkRole): List<LinkedViewer> = links.filter { it.role == role }
    fun pending(role: LinkRole): PendingInvite? = pendingInvites.firstOrNull { it.role == role }
}

/** A patient this family member or doctor is linked to. */
data class LinkedPatient(
    val email: String,
    val linkedAtMillis: Long,
    /** When their backup was last written, or null if they have never backed up. */
    val backupUpdatedAtMillis: Long? = null,
    val role: LinkRole = LinkRole.CAREGIVER,
)

/** What redeeming an invite code did. */
data class RedeemResult(
    val patientEmail: String,
    val linkedAtMillis: Long,
    val role: LinkRole = LinkRole.CAREGIVER,
)

/**
 * The backup server, plus the family/doctor endpoints.
 *
 * A separate interface rather than more methods on [BackupServer], so the backup code and
 * its fakes are untouched: [SyncApi] implements both, and [CaregiverRepository] asks for
 * this one.
 */
interface CaregiverServer : BackupServer {
    suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite>
    suspend fun cancelInvite(token: String, role: LinkRole): ApiResult<Unit>
    suspend fun redeemInvite(token: String, code: String): ApiResult<RedeemResult>
    suspend fun linkedPatients(token: String): ApiResult<List<LinkedPatient>>
    /** The patient's backup JSON exactly as stored. [SyncErrorKind.NO_BACKUP_THERE] if none/not linked. */
    suspend fun patientBackup(token: String, patientEmail: String): ApiResult<JSONObject>
    suspend fun caregiverLinks(token: String): ApiResult<CaregiverLinks>
    suspend fun revokeCaregiver(token: String, email: String): ApiResult<Unit>

    /** Doctor: send a plan-change proposal to a linked patient. Returns its id. */
    suspend fun sendProposal(token: String, patientEmail: String, proposal: DoctorProposal): ApiResult<String>

    /** Doctor: proposals this doctor sent to one patient, with their status. */
    suspend fun sentProposals(token: String, patientEmail: String): ApiResult<List<StoredProposal>>

    /** Patient: proposals waiting for their decision. */
    suspend fun pendingProposals(token: String): ApiResult<List<StoredProposal>>

    /** Patient: accept a proposal. The plan change itself is made on the patient's phone. */
    suspend fun acceptProposal(token: String, proposalId: String): ApiResult<Unit>

    /** Patient: decline a proposal. Nothing changes. */
    suspend fun declineProposal(token: String, proposalId: String): ApiResult<Unit>
}

/**
 * Invite codes as typed by a person.
 *
 * The code arrives by message and is typed on another phone, possibly read aloud, so
 * spaces and letter case must not matter. Normalising is done here, once, so the screen,
 * the repository and the tests all agree on what will be sent. The server should apply
 * the same normalising to the code it issued (trim, upper-case, drop spaces) before
 * comparing; codes are expected to be upper-case letters, digits and dashes.
 */
object InviteCode {

    fun normalize(raw: String): String =
        raw.trim().uppercase().filter { !it.isWhitespace() }

    /**
     * Whether this could be a code at all, checked before bothering the server.
     * Deliberately loose about length and dashes: the server decides what it issued,
     * this only catches a half-typed code or a pasted sentence.
     */
    fun isValid(raw: String): Boolean {
        val code = normalize(raw)
        if (code.length !in 4..32) return false
        if (code.none { it.isLetterOrDigit() }) return false
        return code.all { (it in 'A'..'Z') || (it in '0'..'9') || it == '-' }
    }
}

/**
 * A server timestamp as milliseconds.
 *
 * The invite expiry is specified in epoch seconds; the older backup timestamps are
 * milliseconds. Rather than guess per field and be wrong by a factor of a thousand on
 * one of them, anything too small to be a plausible millisecond time is read as seconds.
 * (1e11 ms is 1973; 1e11 s is the year 5138, so no real timestamp sits near the line.)
 */
fun epochToMillis(value: Long): Long =
    if (value in 1 until 100_000_000_000L) value * 1_000L else value
