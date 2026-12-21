package com.physiosaathi.sync

import com.physiosaathi.domain.Walking

import com.physiosaathi.domain.PatientProfile

/**
 * What a backup is, and what it is not.
 *
 * A backup is **one JSON snapshot of everything the patient has entered**: their plan, their
 * finished sessions, their medicines and doses, their walks, their daily step totals and
 * their weighings. It is sent whole and restored whole.
 *
 * This is on purpose, and the reason is the shape of the problem rather than laziness. One
 * person uses this app on one phone. The thing being guarded against is a lost, broken or
 * replaced phone, not two devices disagreeing. A per-row merge would buy nothing here and
 * would bring a question nobody can answer offline: if this phone says the knee exercise was
 * done on Tuesday and the server says it was not, which is right? With whole snapshots there
 * is never a half-merged history.
 *
 * It also carries [BackupProfile]: who the patient is and what the app knows about their body,
 * without which a restored plan would be exercises with nobody to do them.
 *
 * What a backup does NOT contain:
 * - The password, or its hash. A backup is not a way to sign in.
 * - The security answer, or its hash.
 * - Camera frames or anything derived from them beyond the angles already stored.
 * - Anything about THIS PHONE rather than this patient: language, sound and voice, which
 *   camera, reminder times, the server address. A backup restores a person, not a handset.
 *   A new phone has its own volume, its own notification habits and possibly its own
 *   language, and overwriting those would be the backup making decisions it was not asked to.
 *
 * The rule when both sides have changed is in [SyncDecision].
 */
object Backup {

    /** The format version, so a newer phone can read an older backup. */
    const val FORMAT = 1

    /** Keys of the snapshot, kept here so the app and the server cannot drift apart. */
    object Keys {
        const val FORMAT_VERSION = "formatVersion"
        const val UPDATED_AT = "updatedAt"
        const val PROFILE = "profile"
        const val PLAN = "plan"
        const val MEDICINES = "medicines"
        const val SESSIONS = "sessions"
        const val DOSES = "doses"
        const val WALKS = "walks"
        const val DAY_STEPS = "daySteps"
        const val WEIGHTS = "weights"
    }
}

/** What the app knows about the state of the backup. */
data class SyncStatus(
    val enabled: Boolean = false,
    val lastSyncedAtMillis: Long? = null,
    val lastErrorKind: SyncErrorKind? = null,
    val inProgress: Boolean = false,
)

/**
 * Why a sync did not work, as a kind rather than a message.
 *
 * The app has to say this in three languages, and "the server said 500" helps nobody holding
 * a phone in a clinic.
 */
enum class SyncErrorKind {
    /** No network, or the server could not be reached at all. */
    OFFLINE,

    /** The address is not reachable or is not a Physio Saathi server. */
    CANNOT_REACH_SERVER,

    /** The email or password was refused by the server. */
    SIGN_IN_REFUSED,

    /**
     * Too many wrong passwords for this email lately, so the server is refusing sign-ins for a
     * while, the right password included. Its own case so the patient is told to wait rather
     * than that their password is wrong or that the server is broken.
     */
    TOO_MANY_TRIES,

    /** The server is there but something went wrong on it. */
    SERVER_PROBLEM,

    /** The backup on the server was written by a newer version of the app. */
    BACKUP_TOO_NEW,

    /** The address is not https, and the app refuses to send health data in the clear. */
    INSECURE_ADDRESS,

    /**
     * The sign-in worked and there is no backup under that email.
     *
     * Worth its own case rather than folding into SERVER_PROBLEM: somebody recovering a lost
     * phone needs to know the difference between "the server is broken", "your password is
     * wrong" and "you are signed in, but nothing was ever backed up". The last one is not a
     * fault and must not be reported as one.
     */
    NO_BACKUP_THERE,

    /**
     * Signing in with Google found a backup account under the same email that was made with a
     * password. The server will not join the two on the email alone, because registering never
     * proved the address belonged to whoever registered it. The patient chooses: type that
     * account's password to join it (its backup is kept), or start fresh (its backup is deleted).
     */
    PASSWORD_ACCOUNT_EXISTS,

    /** The server did not accept the Google sign-in: an expired token, or another Google account. */
    GOOGLE_REFUSED,

    /** The server has no Google client id set up, so it cannot check a Google sign-in at all. */
    GOOGLE_NOT_SET_UP,

    /**
     * The Google account picked in the sheet is not the one this phone's account belongs to.
     * Checked on the phone, before anything is sent: backing this patient's records up under
     * somebody else's Google account is never what was meant.
     */
    DIFFERENT_GOOGLE_ACCOUNT,

    /**
     * An invite code was refused: wrong, expired, or already used. The server does not
     * say which, on purpose -- telling a guesser "that code existed but expired" helps
     * the guessing. The family member is told to ask for a new code.
     */
    INVITE_INVALID,

    /** Redeeming an invite for somebody this family member is already linked to. */
    ALREADY_LINKED,

    /**
     * Registering met an account that already holds this email. Its own case so a family
     * member creating an account is told to sign in instead, rather than that the server
     * is broken (which is what a bare 409 used to become).
     */
    ACCOUNT_EXISTS_ON_SERVER,
}

/** What to do when the phone and the server disagree. */
enum class SyncDecision {
    /** The phone has newer work: send it up. */
    UPLOAD,

    /** The server has newer work and the phone has none of its own since: bring it down. */
    DOWNLOAD,

    /** Both sides are at the same point. */
    NOTHING_TO_DO,

    /**
     * Both have changed since they last agreed.
     *
     * Not resolved automatically: the patient is asked. Silently picking a side here means
     * silently deleting somebody's exercise history, and a wrong guess is invisible until
     * they go looking for a month that is no longer there.
     */
    ASK_THE_PATIENT,
}

object Sync {

    /**
     * Decides what, if anything, to do.
     *
     * @param localChangedAt when this phone last recorded anything.
     * @param serverUpdatedAt when the backup on the server was written, or null if there is none.
     * @param lastSyncedAt when the two last agreed, or null if they never have.
     */
    fun decide(localChangedAt: Long, serverUpdatedAt: Long?, lastSyncedAt: Long?): SyncDecision {
        if (serverUpdatedAt == null) return SyncDecision.UPLOAD
        // Never synced, and both sides hold something: nobody can say which is the real one.
        if (lastSyncedAt == null) {
            return if (localChangedAt > 0) SyncDecision.ASK_THE_PATIENT else SyncDecision.DOWNLOAD
        }
        val localAhead = localChangedAt > lastSyncedAt
        val serverAhead = serverUpdatedAt > lastSyncedAt
        return when {
            localAhead && serverAhead -> SyncDecision.ASK_THE_PATIENT
            localAhead -> SyncDecision.UPLOAD
            serverAhead -> SyncDecision.DOWNLOAD
            else -> SyncDecision.NOTHING_TO_DO
        }
    }

    /**
     * Whether an address is safe to send health data to.
     *
     * Plain http is refused outright rather than warned about. A warning somebody taps past
     * once sends their medical history across a village wi-fi in the clear, and there is no
     * taking it back. localhost is allowed so the server can be tried on a development machine.
     */
    fun isAddressSafe(baseUrl: String): Boolean {
        val url = baseUrl.trim().lowercase()
        if (url.startsWith("https://")) return true
        if (!url.startsWith("http://")) return false
        // The host is compared WHOLE, with only a port allowed after it. Checking that the
        // address merely begins with "http://localhost" would wave through
        // http://localhost.someone-elses-domain.com, which is somebody else's server and is
        // exactly the mistake this is here to prevent.
        val host = url.removePrefix("http://").substringBefore('/').substringBefore('?')
        val name = host.substringBeforeLast(':').ifEmpty { host }
        return name in LOCAL_HOSTS
    }

    /**
     * What an error status means on every endpoint except Google sign-in.
     *
     * Kept here rather than inside [SyncApi] so it can be tested without a network.
     */
    fun errorFor(code: Int): SyncErrorKind = when (code) {
        401, 403 -> SyncErrorKind.SIGN_IN_REFUSED
        409 -> SyncErrorKind.BACKUP_TOO_NEW
        429 -> SyncErrorKind.TOO_MANY_TRIES
        // "No backup yet" is an answer, not a failure of the server.
        404 -> SyncErrorKind.NO_BACKUP_THERE
        else -> SyncErrorKind.SERVER_PROBLEM
    }

    /**
     * What an error status means on `/v1/signin/google`, where some codes mean other things.
     *
     * @param detail the `detail` field of the server's error body, when there was one.
     * @param sentPassword whether this request carried a password account's password, in
     *   which case a 401 means that password was wrong rather than that Google was refused.
     */
    fun googleSignInErrorFor(code: Int, detail: String?, sentPassword: Boolean): SyncErrorKind = when (code) {
        401, 403 -> if (sentPassword) SyncErrorKind.SIGN_IN_REFUSED else SyncErrorKind.GOOGLE_REFUSED
        // On this endpoint 409 is not "backup too new". The detail is read rather than assumed,
        // so a server that one day answers 409 for some other reason is not mistaken for this.
        409 -> if (detail == PASSWORD_ACCOUNT_EXISTS) SyncErrorKind.PASSWORD_ACCOUNT_EXISTS else SyncErrorKind.SERVER_PROBLEM
        429 -> SyncErrorKind.TOO_MANY_TRIES
        503 -> SyncErrorKind.GOOGLE_NOT_SET_UP
        else -> SyncErrorKind.SERVER_PROBLEM
    }

    /**
     * Pulls `detail` out of an error body such as `{"detail":"password_account_exists"}`.
     *
     * A pattern rather than a JSON parser, on purpose: only a plain string detail is of any
     * interest, and this has to run in plain JVM tests where Android's org.json is a stub.
     */
    fun errorDetail(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return DETAIL.find(body)?.groupValues?.get(1)
    }

    /** What the server says when a Google sign-in meets a password account under the same email. */
    const val PASSWORD_ACCOUNT_EXISTS = "password_account_exists"

    private val DETAIL = Regex("\"detail\"\\s*:\\s*\"([^\"]*)\"")

    /** Addresses that never leave the desk, so plain http costs nothing. */
    private val LOCAL_HOSTS = setOf(
        "localhost",
        "127.0.0.1",
        "10.0.2.2",   // the development machine, as an emulator sees it
        "[::1]",
    )
}

/**
 * The patient themselves, as a backup carries them.
 *
 * Spelled out as its own type rather than reusing `UserSettings` precisely because
 * `UserSettings` holds device preferences too. Naming the fields here makes the boundary
 * visible: anything not in this class does not leave the phone, and adding a field is a
 * decision somebody has to make on purpose.
 *
 * Dates are epoch days, which is how they are already stored.
 */
data class BackupProfile(
    val patientName: String = "",
    val doctorName: String = "",
    val nextVisitEpochDay: Long? = null,
    val lastVisitEpochDay: Long? = null,
    val profile: PatientProfile = PatientProfile(),
    val stepGoal: Int = Walking.DEFAULT_STEP_GOAL,
    /** A stride the patient measured themselves, which beats the one estimated from height. */
    val strideCm: Float? = null,
)
