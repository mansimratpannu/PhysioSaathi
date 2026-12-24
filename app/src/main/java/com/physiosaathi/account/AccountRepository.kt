package com.physiosaathi.account

import com.physiosaathi.data.db.AccountDao
import com.physiosaathi.data.db.AccountEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupServer
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.authenticate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** How a login or a sign-up went. */
sealed interface EnterResult {
    /** Firebase accepted them and `users/{uid}` agrees who they are. Nothing on this phone has changed yet. */
    data class Entered(
        val uid: String,
        val role: AccountRole,
        val email: String,
        val name: String,
        val googleSubject: String?,
    ) : EnterResult

    /** The account is real, but it is an [actual] account and the other choice was selected. */
    data class WrongRole(val actual: AccountRole) : EnterResult

    data class Failed(val kind: SyncErrorKind) : EnterResult
}

/** How changing a password went. */
sealed interface PasswordResult {
    data object Changed : PasswordResult
    data class Invalid(val problems: List<CredentialProblem>) : PasswordResult
    data class Failed(val kind: SyncErrorKind) : PasswordResult
}

/**
 * The account: logging in and signing up, who is signed in, and changing the password.
 *
 * Firebase Auth is the only thing that checks a password or a Google sign-in. What is kept
 * on the phone is a note of who is here -- one row with a name and an email, the Firebase id
 * the records on this phone belong to, and which half of the app they use -- so the app
 * opens without a connection. It holds no password, and no way to check one.
 */
class AccountRepository(
    private val dao: AccountDao,
    private val settings: SettingsRepository,
    private val cloud: (AccountRole) -> BackupServer,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    /** The patient whose records this phone holds, signed in or not. */
    val account: Flow<AccountEntity?> = dao.observe()

    /** The name to greet them by, when there is an account. */
    val displayName: Flow<String?> = dao.observe().map { it?.displayName }

    suspend fun hasAccount(): Boolean = dao.count() > 0

    /**
     * Who is signed in, or null when the login page has to be shown.
     *
     * Both halves must agree: this phone's note that somebody logged in, and a sign-in that
     * Firebase is still holding. A phone from before Firebase was the login has only the
     * first, and goes to the login page once.
     */
    suspend fun session(): AccountRole? = withContext(Dispatchers.IO) {
        if (!settings.isSignedIn()) return@withContext null
        val role = settings.accountRole() ?: AccountRole.PATIENT
        val uid = cloud(role).liveSession() ?: return@withContext null
        if (role == AccountRole.PATIENT) {
            when (settings.ownerUid()) {
                uid -> Unit
                null -> settings.setOwnerUid(uid)
                else -> return@withContext null
            }
        }
        role
    }

    /**
     * Logs in, or with [createAccount] signs up, as [role].
     *
     * An account with no entry in Firestore gets one here. One that has an entry just logs
     * in, provided the entry is for the same role: a doctor who left the selector on Patient
     * is told so, rather than being walked through setting up as a patient. A family member's
     * account may still become either.
     */
    suspend fun enter(
        role: AccountRole,
        credential: ServerCredential,
        email: String,
        name: String = "",
        createAccount: Boolean = false,
        googleSubject: String? = null,
    ): EnterResult = withContext(Dispatchers.IO) {
        // Until this finishes nobody is signed in, so no automatic save can run as one person
        // over records that turn out to be another's.
        settings.setSignedIn(false)
        val server = cloud(role)
        val uid = when (val auth = server.authenticate(credential, createAccount)) {
            is ApiResult.Ok -> auth.value
            is ApiResult.Failed -> return@withContext EnterResult.Failed(auth.kind)
        }
        val entry = when (val found = server.accountEntry(uid)) {
            is ApiResult.Ok -> found.value
            is ApiResult.Failed -> {
                server.logout(uid)
                return@withContext EnterResult.Failed(found.kind)
            }
        }
        val address = Credentials.normalise(email)
        val knownAs = entry?.name.orEmpty().ifBlank { name.trim() }
            .ifBlank { dao.get()?.takeIf { it.email == address }?.displayName.orEmpty() }
            .ifBlank { address.substringBefore('@') }
        val existing = entry?.role
        if (existing == null || existing == AccountRole.FAMILY) {
            val saved = server.saveAccountEntry(uid, role, knownAs)
            if (saved is ApiResult.Failed) {
                server.logout(uid)
                return@withContext EnterResult.Failed(saved.kind)
            }
        } else if (existing != role) {
            server.logout(uid)
            return@withContext EnterResult.WrongRole(existing)
        }
        // Everybody has their ID from the first login. Not being able to make it is no reason to
        // keep them out: the screens that show it ask again.
        server.shareId(uid)
        EnterResult.Entered(uid, role, address, knownAs, googleSubject)
    }

    /**
     * The email of the person whose records are on this phone, when that is somebody other
     * than [entered]. Null when the phone is theirs, or nobody's yet.
     */
    suspend fun otherOwner(entered: EnterResult.Entered): String? {
        val here = dao.get()
        val owner = settings.ownerUid()
        val theirs = if (owner != null) owner == entered.uid else here == null || here.email == entered.email
        return if (theirs) null else here?.email.orEmpty()
    }

    /** Records that this phone's plan and history belong to [entered] from now on. */
    suspend fun claimPhone(entered: EnterResult.Entered) {
        dao.put(
            AccountEntity(
                email = entered.email,
                displayName = entered.name,
                // Columns from when the phone checked the password itself. Nothing reads them.
                passwordHash = "",
                passwordSalt = "",
                passwordIterations = 0,
                securityQuestion = "",
                securityAnswerHash = "",
                securityAnswerSalt = "",
                createdAtMillis = now(),
                googleSubject = entered.googleSubject,
            ),
        )
        settings.setOwnerUid(entered.uid)
    }

    /** The last step of logging in: from here the app opens as [role]. */
    suspend fun open(role: AccountRole) = settings.setSession(role)

    /** Backs out of a login that got as far as Firebase but was not finished. */
    suspend fun abandon(entered: EnterResult.Entered) {
        cloud(entered.role).logout(entered.uid)
    }

    /**
     * Notes that nobody is signed in. Nothing is deleted: the plan and the history stay on
     * the phone, still marked as this person's, for when they log in again.
     */
    suspend fun signOut() = settings.setSession(null)

    /**
     * After the account itself is deleted. The records still on this phone keep their owner's
     * email: signing up with it again picks them up, and anybody else is asked before they
     * are removed, instead of quietly inheriting them.
     */
    suspend fun forgetOwner() {
        settings.setSession(null)
        settings.setOwnerUid(null)
    }

    /** Emails a link to set a new password. Says the same whether or not the account exists. */
    suspend fun sendPasswordReset(email: String): ApiResult<Unit> =
        cloud(AccountRole.PATIENT).sendPasswordReset(Credentials.normalise(email))

    suspend fun changePassword(current: String, new: String, repeat: String): PasswordResult =
        withContext(Dispatchers.IO) {
            val server = cloud(AccountRole.PATIENT)
            val uid = server.liveSession() ?: return@withContext PasswordResult.Failed(SyncErrorKind.SIGNED_OUT)
            val problems = listOfNotNull(
                Credentials.checkPassword(new, dao.get()?.email.orEmpty()),
                Credentials.checkRepeat(new, repeat),
            )
            if (problems.isNotEmpty()) return@withContext PasswordResult.Invalid(problems)
            when (val result = server.changePassword(uid, current, new)) {
                is ApiResult.Ok -> PasswordResult.Changed
                is ApiResult.Failed -> PasswordResult.Failed(result.kind)
            }
        }
}
