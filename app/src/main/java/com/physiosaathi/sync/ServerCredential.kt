package com.physiosaathi.sync

/**
 * Which cloud identity a call is made as.
 *
 * The patient and a family member can both be signed in on one phone, as different
 * people with different accounts, and neither session may ever be used for the
 * other. Firebase Auth holds one signed-in user per Firebase app, so the two roles
 * use two Firebase apps (see FirebaseServer); this enum is how the repositories ask
 * for the right one.
 */
enum class CloudRole { PATIENT, CAREGIVER }

/** What came back from the cloud, or why nothing did. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Failed(val kind: SyncErrorKind) : ApiResult<Nothing>
}

/**
 * What the app shows Firebase Auth to sign in.
 *
 * Two kinds, because a patient's account on this phone is one of two kinds: made with an email
 * and password, or signed in with Google. Everything after sign-in is the same for both.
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

    /**
     * A Google id token, fresh from the account sheet.
     *
     * @param accountPassword only when an account made with a password already holds
     *   this email, and the patient has typed that password to join the two.
     * @param replaceExisting only when the patient has instead chosen to start fresh, which
     *   deletes that older account and its cloud backup. Never set without asking.
     */
    class Google(
        val idToken: String,
        val accountPassword: String? = null,
        val replaceExisting: Boolean = false,
    ) : ServerCredential {
        // Never the token: it signs in to the cloud for as long as it lasts.
        override fun toString() =
            "Google(withPassword=${accountPassword != null}, replaceExisting=$replaceExisting)"
    }
}

/**
 * The cloud backup, as [SyncRepository] sees it.
 *
 * An interface so the repository can be tested against a fake; [FirebaseServer] is
 * the real one. The String these calls return and take is the Firebase user id --
 * a session marker, not a credential. Every call checks it still names the signed-in
 * user for that role, and Firestore's security rules do the real authorising.
 */
interface BackupServer {
    /**
     * Whether this phone still holds a live cloud sign-in for this role,
     * whatever any settings flag says. The flag is a cache; the session is
     * the truth (a restore/import must never make a connected phone look
     * disconnected while its Firebase session is still there).
     */
    fun hasLiveSession(): Boolean = false

    suspend fun register(email: String, password: String): ApiResult<String>
    suspend fun signIn(email: String, password: String): ApiResult<String>
    suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String? = null,
        replaceExisting: Boolean = false,
    ): ApiResult<String>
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

    suspend fun backupUpdatedAt(token: String): ApiResult<Long?>
    suspend fun upload(token: String, snapshot: org.json.JSONObject): ApiResult<Long>
    suspend fun download(token: String): ApiResult<org.json.JSONObject>
    suspend fun deleteBackup(token: String): ApiResult<Unit>
    suspend fun deleteAccount(token: String): ApiResult<Unit>
}
