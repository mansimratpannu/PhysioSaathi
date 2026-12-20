package com.physiosaathi.account

import android.content.Context
import android.util.Base64
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.physiosaathi.BuildConfig
import org.json.JSONObject

/**
 * What came back from the Google account sheet.
 *
 * [idToken] is the signed thing; the rest is read out of it for the sake of the screen, and
 * is not evidence of anything on its own. Only the server's check of the signature makes any
 * of it true, which is why nothing here is written to the account row before that check.
 */
data class GoogleIdentity(
    val idToken: String,
    val subject: String,
    val email: String,
    val displayName: String,
)

/** Why the sheet did not end in an identity. Each one is shown differently. */
sealed interface GoogleSignInResult {
    data class Ok(val identity: GoogleIdentity) : GoogleSignInResult

    /** They closed the sheet. Not an error, and must not be shown as one. */
    data object Cancelled : GoogleSignInResult

    /** No Google account on the phone, or no Play services to ask. */
    data object NoAccountOnPhone : GoogleSignInResult

    /** Anything else: no network, Play services out of date, a misconfigured client id. */
    data class Failed(val reason: String?) : GoogleSignInResult
}

/**
 * Signing in with Google, through Credential Manager.
 *
 * Credential Manager replaced the old Google Sign-In SDK, which is deprecated. It needs Google
 * Play services on the phone, which most but not all Android phones in India have -- hence
 * [isAvailable], and hence the email-and-password account staying exactly where it was. This
 * is another way in, not a replacement.
 */
// Open so the tests can stand in for the Google sheet, which only a real phone with Google Play
// services can show. Nothing in the app overrides it.
open class GoogleAccounts(private val appContext: Context) {

    /**
     * Whether to offer the button at all.
     *
     * False when the build has no client id, which is every checkout that has not put one in
     * local.properties. Offering a button that cannot work is worse than not offering it.
     */
    open fun isConfigured(): Boolean = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    /**
     * Opens the account sheet.
     *
     * Must be called with an Activity context, not the application one: the sheet is a piece
     * of UI and needs something to show itself over.
     */
    open suspend fun signIn(activityContext: Context): GoogleSignInResult {
        if (!isConfigured()) return GoogleSignInResult.Failed("no client id in this build")

        val option = GetGoogleIdOption.Builder()
            // false, so somebody signing in on a new phone is offered every Google account on
            // it, not only ones that have used this app before. Filtering to authorised
            // accounts shows an empty sheet to exactly the people who most need this to work.
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .build()

        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()

        return try {
            val response = CredentialManager.create(appContext)
                .getCredential(activityContext, request)
            val credential = response.credential
            if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                return GoogleSignInResult.Failed("unexpected credential type")
            }
            val google = GoogleIdTokenCredential.createFrom(credential.data)
            val claims = readClaims(google.idToken)
                ?: return GoogleSignInResult.Failed("could not read the token")
            GoogleSignInResult.Ok(
                GoogleIdentity(
                    idToken = google.idToken,
                    subject = claims.first,
                    email = claims.second,
                    displayName = google.displayName ?: claims.second.substringBefore('@'),
                ),
            )
        } catch (e: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            GoogleSignInResult.NoAccountOnPhone
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Failed(e.message)
        }
    }

    /**
     * Pulls the subject and email out of the token's middle section.
     *
     * This does NOT verify the signature, and it is not pretending to. The token was handed
     * over by Google Play services on this phone, which is as good a source as the app has
     * locally; the signature is checked by the server before any of it is believed there.
     */
    private fun readClaims(idToken: String): Pair<String, String>? = try {
        val payload = idToken.split('.').getOrNull(1)
        if (payload == null) {
            null
        } else {
            val json = JSONObject(
                String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)),
            )
            val subject = json.optString("sub")
            val email = json.optString("email")
            if (subject.isBlank() || email.isBlank()) null else subject to email
        }
    } catch (e: Exception) {
        null
    }
}
