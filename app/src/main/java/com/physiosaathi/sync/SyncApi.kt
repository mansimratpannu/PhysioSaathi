package com.physiosaathi.sync

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection

/** What came back, or why nothing did. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Failed(val kind: SyncErrorKind) : ApiResult<Nothing>
}

/**
 * Talks to the backup server.
 *
 * Written on java.net.HttpURLConnection and org.json, both of which are in Android itself.
 * That is deliberate: Retrofit, OkHttp and a JSON library would add megabytes to an APK that
 * is already 93 MB and is downloaded over village mobile data, to do what forty lines of
 * platform code do. There is one endpoint shape and four calls; it does not need a framework.
 *
 * The contract these calls expect is written out in `server/API_CONTRACT.md`, so a server can
 * be built against it without reading this file.
 */
class SyncApi(private val baseUrl: String) : BackupServer {

    /** Registers the account on the server. The password is sent once, over https, and hashed there. */
    override suspend fun register(email: String, password: String): ApiResult<String> =
        post("/v1/register", JSONObject().put("email", email).put("password", password)) {
            it.getString("token")
        }

    /** Exchanges the password for a token. Only this call and [register] ever send it. */
    override suspend fun signIn(email: String, password: String): ApiResult<String> =
        post("/v1/signin", JSONObject().put("email", email).put("password", password)) {
            it.getString("token")
        }

    /**
     * Exchanges a Google id token for the same kind of token [signIn] returns.
     *
     * The server checks Google's signature on it; nothing the phone read out of it is taken on
     * trust there. Creates the account on the server the first time, so there is no register
     * step for Google. See `server/API_CONTRACT.md` for [accountPassword] and [replaceExisting].
     */
    override suspend fun signInWithGoogle(
        idToken: String,
        accountPassword: String?,
        replaceExisting: Boolean,
    ): ApiResult<String> {
        val body = JSONObject().put("id_token", idToken)
        if (accountPassword != null) body.put("password", accountPassword)
        if (replaceExisting) body.put("replace_existing", true)
        return call(
            "/v1/signin/google",
            body,
            token = null,
            errorFor = { code, detail -> Sync.googleSignInErrorFor(code, detail, accountPassword != null) },
        ) { it.getString("token") }
    }

    /** A fresh token in exchange for a valid one; keeps automatic backup signed in. */
    override suspend fun refreshToken(token: String): ApiResult<String> =
        post("/v1/token/refresh", JSONObject(), token) { it.getString("token") }

    /** When the stored backup was last written, or null if the account has none yet. */
    override suspend fun backupUpdatedAt(token: String): ApiResult<Long?> =
        get("/v1/backup/meta", token) {
            if (it.isNull("updatedAt")) null else it.getLong("updatedAt")
        }

    override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> =
        post("/v1/backup", snapshot, token) { it.getLong("updatedAt") }

    override suspend fun download(token: String): ApiResult<JSONObject> =
        get("/v1/backup", token) { it }

    /** Throws the backup away and leaves the account. */
    override suspend fun deleteBackup(token: String): ApiResult<Unit> =
        call("/v1/backup", null, token, method = "DELETE") { }

    /** Deletes the account, its backup and its tokens. Nothing of it is left on the server. */
    override suspend fun deleteAccount(token: String): ApiResult<Unit> =
        call("/v1/account", null, token, method = "DELETE") { }

    // ----- the plumbing ------------------------------------------------------------------

    private suspend fun <T> get(path: String, token: String?, read: (JSONObject) -> T): ApiResult<T> =
        call(path, null, token, read = read)

    private suspend fun <T> post(
        path: String,
        body: JSONObject,
        token: String? = null,
        read: (JSONObject) -> T,
    ): ApiResult<T> = call(path, body, token, read = read)

    private suspend fun <T> call(
        path: String,
        body: JSONObject?,
        token: String?,
        method: String? = null,
        errorFor: (code: Int, detail: String?) -> SyncErrorKind = { code, _ -> Sync.errorFor(code) },
        read: (JSONObject) -> T,
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        if (!Sync.isAddressSafe(baseUrl)) return@withContext ApiResult.Failed(SyncErrorKind.INSECURE_ADDRESS)

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method ?: if (body == null) "GET" else "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                // No cookies, no redirects to somewhere else: a redirect to plain http would
                // defeat the whole point of refusing plain http in the first place.
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                // Deliberately generic. The patient's name is not anybody's business, and a
                // header is the easiest place for it to leak into a server log.
                setRequestProperty("User-Agent", "PhysioSaathi")
                token?.let { setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (connection !is HttpsURLConnection && !Sync.isAddressSafe(baseUrl)) {
                return@withContext ApiResult.Failed(SyncErrorKind.INSECURE_ADDRESS)
            }

            body?.let {
                connection.outputStream.use { out -> out.write(it.toString().toByteArray(Charsets.UTF_8)) }
            }

            when (val code = connection.responseCode) {
                in 200..299 -> {
                    // A DELETE answers 204 with no body at all. Reading that as JSON would
                    // throw and report a server problem for a request that in fact succeeded.
                    val text = if (code == 204) "" else
                        connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    ApiResult.Ok(read(if (text.isBlank()) JSONObject() else JSONObject(text)))
                }
                else -> {
                    // The body only matters for its "detail", which tells two meanings of one
                    // status apart. Never logged: it is the server's words, not the app's.
                    val detail = Sync.errorDetail(
                        try {
                            connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        } catch (e: IOException) {
                            null
                        },
                    )
                    val kind = errorFor(code, detail)
                    if (kind == SyncErrorKind.SERVER_PROBLEM) Log.w(TAG, "Server answered $code for $path")
                    ApiResult.Failed(kind)
                }
            }
        } catch (e: UnknownHostException) {
            ApiResult.Failed(SyncErrorKind.OFFLINE)
        } catch (e: SocketTimeoutException) {
            ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)
        } catch (e: IOException) {
            Log.w(TAG, "Could not reach the server", e)
            ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)
        } catch (e: org.json.JSONException) {
            // Something answered, but it was not one of our servers.
            ApiResult.Failed(SyncErrorKind.CANNOT_REACH_SERVER)
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val TAG = "PhysioSync"

        /** Short: a patient on a slow connection should be told, not left watching a spinner. */
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
