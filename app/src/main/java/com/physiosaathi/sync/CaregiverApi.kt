package com.physiosaathi.sync

import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.Credentials
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import org.json.JSONObject

/**
 * The linked family/doctor side of the cloud backup.
 *
 * A patient who already backs up can invite a family member or a doctor. They sign in
 * with their OWN Firebase account, redeem the invite code once, and can then read the
 * patient's backup. A family member can only read. A doctor also writes the patient's plan,
 * which the patient's phone picks up and follows by itself (see DoctorPlanSync).
 *
 * There is no server of ours any more: the data lives in Firestore and
 * `firestore.rules` in the repository root is the whole authorisation story. The
 * invite code is a bearer credential -- whoever presents it becomes linked -- so it
 * carries 130 bits of randomness (see [InviteCode]) and only its SHA-256 hash is
 * stored, as the invite document's id.
 *
 * One active invite per patient per role: inviting a doctor does not disturb a waiting
 * family invite, and the other way round.
 *
 * A doctor can also start it. They find the patient by email address or [ShareId] and send a
 * [LinkRequest], which shows them no records; the patient accepts or declines, and accepting makes the same
 * link an invite code does.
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

/** A fresh invite code, shown to the patient once. Only its hash is stored in the cloud. */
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
    /** Known for a doctor linked by request. An invite code records only the email. */
    val name: String? = null,
    val shareId: String? = null,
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
    /** Known for a patient who accepted a request. An invite code records only the email. */
    val name: String? = null,
    val shareId: String? = null,
)

/** What a doctor may type to find a patient. */
sealed interface PatientQuery {
    data class ById(val shareId: String) : PatientQuery

    /** In small letters, as addresses are listed. */
    data class ByEmail(val email: String) : PatientQuery

    companion object {
        /** Null for what can be neither, which is then said on the phone and never sent. */
        fun parse(typed: String): PatientQuery? =
            if ('@' in typed) {
                typed.trim().lowercase().takeIf { Credentials.checkEmail(it) == null }?.let(::ByEmail)
            } else {
                ShareId.parse(typed, AccountRole.PATIENT)?.let(::ById)
            }
    }
}

/** A patient a doctor has found and can ask to be linked. Their name comes only with a yes. */
data class FoundPatient(
    val shareId: String,
    /** The address they were found by. Null when it was the ID, which does not give it away. */
    val email: String? = null,
)

/**
 * A doctor asking a patient to be linked, as either of them sees it.
 *
 * It holds nothing about the patient but the ID, and the email if the doctor searched for that. There is no "accepted":
 * accepting replaces the request with the link itself.
 */
data class LinkRequest(
    val doctorUid: String,
    val doctorShareId: String,
    val doctorName: String,
    val doctorEmail: String,
    val patientUid: String,
    val patientShareId: String,
    val sentAtMillis: Long,
    /** When the patient said no, or null while it waits for an answer. */
    val declinedAtMillis: Long? = null,
    val patientEmail: String? = null,
) {
    val isPending: Boolean get() = declinedAtMillis == null
}

/** What redeeming an invite code did. */
data class RedeemResult(
    val patientEmail: String,
    val linkedAtMillis: Long,
    val role: LinkRole = LinkRole.CAREGIVER,
)

/**
 * The cloud backup, plus the family/doctor operations.
 *
 * A separate interface rather than more methods on [BackupServer], so the backup code and
 * its fakes are untouched: [FirebaseServer] implements both, and [CaregiverRepository]
 * asks for this one.
 */
interface CaregiverServer : BackupServer {
    /** Whether this account has a password to ask for. One made with Google alone has none. */
    fun hasPassword(token: String): Boolean

    suspend fun createInvite(token: String, role: LinkRole): ApiResult<CaregiverInvite>
    suspend fun cancelInvite(token: String, role: LinkRole): ApiResult<Unit>
    suspend fun redeemInvite(token: String, code: String): ApiResult<RedeemResult>
    suspend fun linkedPatients(token: String): ApiResult<List<LinkedPatient>>
    /** The patient's backup JSON exactly as stored. [SyncErrorKind.NO_BACKUP_THERE] if none/not linked. */
    suspend fun patientBackup(token: String, patientEmail: String): ApiResult<JSONObject>
    suspend fun caregiverLinks(token: String): ApiResult<CaregiverLinks>
    suspend fun revokeCaregiver(token: String, email: String): ApiResult<Unit>

    /**
     * Patient: lets a doctor find them by the email address they log in with.
     * [SyncErrorKind.EMAIL_NOT_VERIFIED] until they have shown that it is theirs.
     */
    suspend fun listEmail(token: String): ApiResult<Unit>

    /** Doctor: look up a patient. Tells the patient nothing. */
    suspend fun findPatient(token: String, query: PatientQuery): ApiResult<FoundPatient>

    /** Doctor: ask this patient to be linked. */
    suspend fun sendRequest(token: String, patient: FoundPatient): ApiResult<Unit>

    /** Doctor: requests not accepted yet, declined ones included, newest first. */
    suspend fun sentRequests(token: String): ApiResult<List<LinkRequest>>

    /** Doctor: take back a request the patient has not answered. */
    suspend fun withdrawRequest(token: String, patientUid: String): ApiResult<Unit>

    /** Patient: doctors waiting for an answer. */
    suspend fun waitingRequests(token: String): ApiResult<List<LinkRequest>>

    /** Patient: link that doctor, who can read the backup from then on. */
    suspend fun acceptRequest(token: String, doctorUid: String): ApiResult<Unit>

    /** Patient: say no. The doctor may ask again after a day. */
    suspend fun declineRequest(token: String, doctorUid: String): ApiResult<Unit>

    /** Doctor: the plan a linked patient has, or null if no doctor has sent one yet. */
    suspend fun patientPlan(token: String, patientEmail: String): ApiResult<StoredPlan?>

    /**
     * Doctor: puts [plan] in the place of version [afterRev], the one it was written from (0 for
     * the first). [SyncErrorKind.PLAN_CHANGED] if there is a newer one by now.
     */
    suspend fun sendPlan(
        token: String,
        patientEmail: String,
        plan: DoctorPlan,
        afterRev: Int,
    ): ApiResult<StoredPlan>

    /** Patient: the plan their doctor gave them, or null if there is none. */
    suspend fun ownPlan(token: String): ApiResult<StoredPlan?>

    /** Patient: tells the doctor that this phone now follows version [rev]. */
    suspend fun confirmPlan(token: String, rev: Int): ApiResult<Unit>
}

/**
 * Invite codes as typed by a person.
 *
 * The code arrives by message and is typed on another phone, possibly read aloud, so
 * spaces, dashes and letter case must not matter. Normalising is done here, once, so
 * the screen, the repository and the tests all agree on what will be hashed.
 *
 * The code is long on purpose. There is no server to rate-limit guessing: Firestore
 * rules can only say yes or no to a document id, so the code itself must be
 * unguessable -- 26 base32 characters is 130 bits. It is shown in groups of four
 * and shared by message; nobody is expected to memorise it.
 */
object InviteCode {

    /** Base32 alphabet without look-alikes beyond what base32 already avoids. */
    const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** 26 characters x 5 bits = 130 bits of randomness. */
    const val LENGTH = 26

    /** The code as the share message writes it: six groups of four and one of two, with dashes. */
    private val GROUPED = Regex("""(?<![A-Z0-9])[A-Z0-9]{4}(?:\s*\p{Pd}\s*[A-Z0-9]{4}){5}\s*\p{Pd}\s*[A-Z0-9]{2}""")

    /**
     * The code in [raw], which may be the whole message it was sent in: copying a chat message
     * copies all of it. Without a code in it, just the letters and digits.
     */
    fun normalize(raw: String): String {
        val upper = raw.uppercase()
        val letters = upper.filter { it.isLetterOrDigit() }
        val typed = if (letters.length == LENGTH) letters else GROUPED.find(upper)?.value ?: return letters
        // A code never has these digits, so they can only be the letters they look like.
        return typed.filter { it.isLetterOrDigit() }.replace('0', 'O').replace('1', 'I').replace('8', 'B')
    }

    /** Whether this could be a code at all, checked before bothering the cloud. */
    fun isValid(raw: String): Boolean {
        val code = normalize(raw)
        return code.length == LENGTH && code.all { it in ALPHABET }
    }

    /** A fresh code from [random] bytes, grouped for reading aloud: XXXX-XXXX-... */
    fun generate(random: (Int) -> ByteArray): String {
        val bytes = random(LENGTH)
        val code = bytes.joinToString("") { ALPHABET[(it.toInt() and 0xFF) % ALPHABET.length].toString() }
        return code.chunked(4).joinToString("-")
    }

    /** The SHA-256 hex of the normalised code: the invite document's id. */
    fun hash(raw: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(normalize(raw).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * A stored timestamp as milliseconds.
 *
 * Older backups recorded seconds in some fields and milliseconds in others. Rather
 * than guess per field and be wrong by a factor of a thousand on one of them,
 * anything too small to be a plausible millisecond time is read as seconds.
 * (1e11 ms is 1973; 1e11 s is the year 5138, so no real timestamp sits near the line.)
 */
fun epochToMillis(value: Long): Long =
    if (value in 1 until 100_000_000_000L) value * 1_000L else value
