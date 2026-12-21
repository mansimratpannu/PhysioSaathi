package com.physiosaathi.sync

/**
 * What the app shows the backup server to get a token.
 *
 * Two kinds, because a patient's account on this phone is one of two kinds: made with an email
 * and password, or signed in with Google. Everything after the token is the same for both.
 *
 * Neither is ever written to disk. Each is built when needed and dropped after; only the
 * server token they produce may be stored, Keystore-encrypted, for automatic backup.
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
     * @param accountPassword only when the server has said an account made with a password
     *   already holds this email, and the patient has typed that password to join the two.
     * @param replaceExisting only when the patient has instead chosen to start fresh, which
     *   deletes that older account and its backup on the server. Never set without asking.
     */
    class Google(
        val idToken: String,
        val accountPassword: String? = null,
        val replaceExisting: Boolean = false,
    ) : ServerCredential {
        // Never the token: it signs in to the server for as long as it lasts.
        override fun toString() =
            "Google(withPassword=${accountPassword != null}, replaceExisting=$replaceExisting)"
    }
}

/**
 * The backup server, as [SyncRepository] sees it.
 *
 * An interface so the repository can be tested against a fake; [SyncApi] is the real one.
 */
interface BackupServer {
    suspend fun register(email: String, password: String): ApiResult<String>
    suspend fun signIn(email: String, password: String): ApiResult<String>
    suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String? = null,
        replaceExisting: Boolean = false,
    ): ApiResult<String>
    /**
     * Exchanges a still-valid token for a fresh one, so automatic daily backup can keep
     * its sign-in alive without storing a password. The exchange rotates: the token
     * presented stops working, so whoever refreshes must store the new token everywhere
     * the old one was kept and forget the old one. Servers that do not offer it answer
     * a failure, and automatic backup then asks for a manual sign-in in Settings.
     */
    suspend fun refreshToken(token: String): ApiResult<String> =
        ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)

    /**
     * Revokes [token] on the server, so signing out ends the session there too and not
     * just on this phone. Best-effort wherever it is called: a server that does not
     * offer it, or cannot be reached, answers a failure and signing out carries on --
     * the token still expires within a day either way.
     */
    suspend fun logout(token: String): ApiResult<Unit> =
        ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)

    suspend fun backupUpdatedAt(token: String): ApiResult<Long?>
    suspend fun upload(token: String, snapshot: org.json.JSONObject): ApiResult<Long>
    suspend fun download(token: String): ApiResult<org.json.JSONObject>
    suspend fun deleteBackup(token: String): ApiResult<Unit>
    suspend fun deleteAccount(token: String): ApiResult<Unit>
}
