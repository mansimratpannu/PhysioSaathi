package com.physiosaathi.sync

import com.physiosaathi.account.AccountEntry
import com.physiosaathi.account.AccountRole

/**
 * Which cloud identity a call is made as.
 *
 * The patient and a family member can both be signed in on one phone, as different
 * people with different accounts, and neither session may ever be used for the
 * other. Firebase Auth holds one signed-in user per Firebase app, so the two roles
 * use two Firebase apps (see FirebaseServer); this enum is how the repositories ask
 * for the right one. A doctor uses the CAREGIVER one: they too follow somebody else.
 */
enum class CloudRole { PATIENT, CAREGIVER }

/** What came back from the cloud, or why nothing did. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Failed(val kind: SyncErrorKind) : ApiResult<Nothing>
}

/**
 * What the app shows Firebase Auth to sign in: an email and password, or Google.
 *
 * Neither is ever written to disk. Each is built when needed and dropped after. The
 * "token" the repositories hold afterwards is only the Firebase user id, a session
 * marker: Firebase Auth itself keeps the real session, and the security rules --
 * not anything on this phone -- decide what that user may read or write.
 */
sealed interface ServerCredential {

    /** The email and password the account was made with. */
    class Password(val email: String, val password: String) : ServerCredential {
        // Never the password, even in a log line or a crash report.
        override fun toString() = "Password(email=$email)"
    }

    /** A Google id token, fresh from the account sheet. */
    class Google(val idToken: String) : ServerCredential {
        // Never the token: it signs in to the cloud for as long as it lasts.
        override fun toString() = "Google"
    }
}

/**
 * The account and the patient's records in the cloud, as the repositories see them.
 *
 * An interface so they can be tested against a fake; [FirebaseServer] is the real one.
 * The String these calls return and take is the Firebase user id -- a session marker, not
 * a credential. Every call checks it still names the signed-in user for that role, and
 * Firestore's security rules do the real authorising.
 */
interface BackupServer {
    /** The session Firebase is holding for this role, or null when nobody is signed in. */
    fun liveSession(): String? = null

    /**
     * Whether this phone still holds a live cloud sign-in for this role,
     * whatever any settings flag says. The flag is a cache; the session is
     * the truth (a restore/import must never make a connected phone look
     * disconnected while its Firebase session is still there).
     */
    fun hasLiveSession(): Boolean = liveSession() != null

    suspend fun register(email: String, password: String): ApiResult<String>
    suspend fun signIn(email: String, password: String): ApiResult<String>
    suspend fun signInWithGoogle(idToken: String): ApiResult<String>

    /** What `users/{uid}` holds for this account, or null when it is new and has no entry yet. */
    suspend fun accountEntry(token: String): ApiResult<AccountEntry?>

    /** Writes the account's entry: made the first time, given a role if it had none. */
    suspend fun saveAccountEntry(token: String, role: AccountRole, name: String): ApiResult<Unit>

    /**
     * This account's [ShareId], made now if it has none yet. Null for a family member, who
     * has none. Its own call, not part of the entry: failing to make one must not stop a login.
     */
    suspend fun shareId(token: String): ApiResult<String?> =
        ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)

    /** Emails a link to set a new password. Succeeds whether or not the account exists. */
    suspend fun sendPasswordReset(email: String): ApiResult<Unit>

    /** Changes the password, after checking the current one. */
    suspend fun changePassword(token: String, current: String, new: String): ApiResult<Unit>

    /**
     * Checks the stored session marker still names a live sign-in, refreshing the
     * underlying Firebase session. Answers the same marker, or a failure when the
     * sign-in is gone and the patient must sign in again by hand.
     */
    suspend fun refreshToken(token: String): ApiResult<String> =
        ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)

    /**
     * Signs this role out of Firebase Auth, so signing out ends the cloud session
     * too and not just the local one. Best-effort wherever it is called.
     */
    suspend fun logout(token: String): ApiResult<Unit> =
        ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)

    /**
     * Checks that whoever holds the phone is the person signed in, before something that cannot
     * be undone. Unlike signing in again, a wrong answer changes nothing: the session stays, and
     * another Google account is refused ([SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT]), not made.
     *
     * False when the account no longer exists, as after a deletion whose answer never arrived.
     */
    suspend fun confirmIdentity(token: String, credential: ServerCredential): ApiResult<Boolean>

    suspend fun backupUpdatedAt(token: String): ApiResult<Long?>
    suspend fun upload(token: String, snapshot: org.json.JSONObject): ApiResult<Long>
    suspend fun download(token: String): ApiResult<org.json.JSONObject>
    suspend fun deleteBackup(token: String): ApiResult<Unit>
    suspend fun deleteAccount(token: String): ApiResult<Unit>
}

/**
 * Proves who somebody is, whichever way they chose.
 *
 * With [createAccount], an email that already has an account is signed in to it when the
 * password is right, rather than refused: somebody who presses Sign up twice, or forgot they
 * had signed up, should end up in their account and not at an error.
 */
suspend fun BackupServer.authenticate(
    credential: ServerCredential,
    createAccount: Boolean = false,
): ApiResult<String> = when (credential) {
    is ServerCredential.Google -> signInWithGoogle(credential.idToken)
    is ServerCredential.Password ->
        if (!createAccount) {
            signIn(credential.email, credential.password)
        } else {
            val made = register(credential.email, credential.password)
            if (made is ApiResult.Failed && made.kind == SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER) {
                val existing = signIn(credential.email, credential.password)
                if (existing is ApiResult.Failed && existing.kind == SyncErrorKind.SIGN_IN_REFUSED) made else existing
            } else {
                made
            }
        }
}
