package com.physiosaathi.sync

import com.physiosaathi.account.GoogleIdentity
import com.physiosaathi.account.GoogleSignInResult

/** Where a Google backup, restore or deletion has got to. */
sealed interface GoogleBackupStep {

    /**
     * The cloud answered, well or badly.
     *
     * [identity] is who Google said signed in, when the sheet was opened for this; null when a
     * token was already held and no sheet was needed.
     */
    data class Done(val outcome: SyncOutcome, val identity: GoogleIdentity?) : GoogleBackupStep

    /** They closed the Google sheet. Nothing was sent, and nothing is to be said about it. */
    data object Cancelled : GoogleBackupStep

    /** The Google sheet itself did not work, before anything reached the cloud. */
    data class SheetFailed(val noAccountOnPhone: Boolean) : GoogleBackupStep

    /**
     * The cloud holds an account made with a password under this Google email, and will not
     * join the two on its own. The patient picks: that account's password, or start fresh.
     *
     * [error] is why the last password did not work (wrong, or too many tries), or null on the
     * first asking.
     */
    data class NeedsAccountPassword(val error: SyncErrorKind? = null) : GoogleBackupStep
}

/**
 * Backing up, restoring or deleting for an account signed in with Google.
 *
 * Kept apart from the screens because the steps have an order that is easy to get wrong:
 *
 *  1. If a token is already held, use it. No sheet, no Google round trip.
 *  2. Otherwise open the Google sheet for a fresh id token. One kept from sign-in would not do:
 *     they last about an hour, and a backup is pressed days later.
 *  3. On this phone, refuse a Google account other than the one the local account belongs to.
 *  4. Send the token. If the cloud says a password account already has this email, hold on
 *     to the token and the action, and ask; then [joinWithPassword] or [startFresh] finishes
 *     the same action without opening the sheet a second time.
 *
 * The pending token lives in memory until it is used or [cancel]led. (The cloud session marker
 * itself may be kept, Keystore-encrypted, for automatic backup -- see TokenCipher.)
 *
 * @param hasSession whether a cloud session is already held; [SyncRepository.hasSession].
 */
class GoogleBackup(private val hasSession: () -> Boolean) {

    private class Pending(
        val identity: GoogleIdentity,
        val action: suspend (ServerCredential) -> SyncOutcome,
    )

    private var pending: Pending? = null

    /** Whether the last attempt is waiting on the patient's choice about a password account. */
    val waitingForChoice: Boolean get() = pending != null

    /**
     * Runs [action] for a Google account.
     *
     * @param expectedSubject the Google subject of the account on this phone, or null when there
     *   is none yet (recovering on a new phone).
     * @param signIn opens the Google sheet.
     * @param action the backup, restore or deletion, given a credential to sign in with.
     */
    suspend fun start(
        expectedSubject: String?,
        signIn: suspend () -> GoogleSignInResult,
        action: suspend (ServerCredential) -> SyncOutcome,
    ): GoogleBackupStep {
        pending = null

        if (hasSession()) {
            val outcome = action(HELD_TOKEN)
            // A held session the cloud has refused (expired, or the account deleted elsewhere) has
            // just been dropped by the repository. Rather than report that, sign in afresh.
            val refused = outcome is SyncOutcome.Failed && outcome.kind == SyncErrorKind.SIGN_IN_REFUSED
            if (!refused || hasSession()) return GoogleBackupStep.Done(outcome, null)
        }

        val identity = when (val result = signIn()) {
            is GoogleSignInResult.Ok -> result.identity
            GoogleSignInResult.Cancelled -> return GoogleBackupStep.Cancelled
            GoogleSignInResult.NoAccountOnPhone -> return GoogleBackupStep.SheetFailed(noAccountOnPhone = true)
            is GoogleSignInResult.Failed -> return GoogleBackupStep.SheetFailed(noAccountOnPhone = false)
        }

        if (expectedSubject != null && identity.subject != expectedSubject) {
            return GoogleBackupStep.Done(
                SyncOutcome.Failed(SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT),
                identity,
            )
        }

        return send(identity, action, ServerCredential.Google(identity.idToken))
    }

    /** Joins the older password account, keeping its backup. Needs that account's password. */
    suspend fun joinWithPassword(password: String): GoogleBackupStep {
        val waiting = pending ?: return GoogleBackupStep.Cancelled
        return send(
            waiting.identity,
            waiting.action,
            ServerCredential.Google(waiting.identity.idToken, accountPassword = password),
        )
    }

    /**
     * Deletes the older password account and its cloud backup, and goes on with a fresh
     * Google account. Only ever called after the patient has confirmed it, because it cannot be
     * undone. The old account's [password] is required: Firebase's client SDK cannot delete
     * another account on the strength of a Google email alone.
     */
    suspend fun startFresh(password: String): GoogleBackupStep {
        val waiting = pending ?: return GoogleBackupStep.Cancelled
        return send(
            waiting.identity,
            waiting.action,
            ServerCredential.Google(
                waiting.identity.idToken,
                accountPassword = password,
                replaceExisting = true,
            ),
        )
    }

    /** Drops the held token. Nothing in the cloud or on the phone is changed. */
    fun cancel() {
        pending = null
    }

    private suspend fun send(
        identity: GoogleIdentity,
        action: suspend (ServerCredential) -> SyncOutcome,
        credential: ServerCredential.Google,
    ): GoogleBackupStep {
        val outcome = action(credential)
        val kind = (outcome as? SyncOutcome.Failed)?.kind

        if (kind == SyncErrorKind.PASSWORD_ACCOUNT_EXISTS) {
            pending = Pending(identity, action)
            return GoogleBackupStep.NeedsAccountPassword()
        }
        // A wrong password, or too many of them, leaves the choice open: they can try again
        // later or start fresh instead. The token is kept for that.
        val triedPassword = credential.accountPassword != null
        if (triedPassword && (kind == SyncErrorKind.SIGN_IN_REFUSED || kind == SyncErrorKind.TOO_MANY_TRIES)) {
            pending = Pending(identity, action)
            return GoogleBackupStep.NeedsAccountPassword(kind)
        }

        pending = null
        return GoogleBackupStep.Done(outcome, identity)
    }

    private companion object {
        /**
         * Stands in when a token is already held. [SyncRepository] uses the held token before it
         * looks at the credential, so this is never sent anywhere.
         */
        val HELD_TOKEN = ServerCredential.Google(idToken = "")
    }
}
