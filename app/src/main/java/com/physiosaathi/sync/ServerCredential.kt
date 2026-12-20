package com.physiosaathi.sync

/**
 * What the app shows the backup server to get a token.
 *
 * Two kinds, because a patient's account on this phone is one of two kinds: made with an email
 * and password, or signed in with Google. Everything after the token is the same for both.
 *
 * Neither is ever written to disk. Each is built when a button is pressed and dropped after.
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
    suspend fun backupUpdatedAt(token: String): ApiResult<Long?>
    suspend fun upload(token: String, snapshot: org.json.JSONObject): ApiResult<Long>
    suspend fun download(token: String): ApiResult<org.json.JSONObject>
    suspend fun deleteBackup(token: String): ApiResult<Unit>
    suspend fun deleteAccount(token: String): ApiResult<Unit>
}
