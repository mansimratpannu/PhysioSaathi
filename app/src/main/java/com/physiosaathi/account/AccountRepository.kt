package com.physiosaathi.account

import com.physiosaathi.data.db.AccountDao
import com.physiosaathi.data.db.AccountEntity
import com.physiosaathi.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Why a sign-in or a sign-up did not work. */
sealed interface AuthResult {
    data object Ok : AuthResult

    /** The fields themselves are wrong, before anything was looked up. */
    data class Invalid(val problems: List<CredentialProblem>) : AuthResult

    data object NoAccount : AuthResult
    data object AccountExists : AuthResult

    /**
     * The typed email is not the account on this phone.
     *
     * Said plainly, unlike a server login: there is exactly one account here, its email is
     * already filled in on the sign-in screen for whoever holds the phone, and the lockout
     * still limits guessing. Not saying which field was wrong locked the real owner out in
     * testing (2026-12-20) without protecting anything the screen does not already show.
     * The server backup sign-in keeps its vaguer errors; this is only the local unlock.
     */
    data object WrongEmail : AuthResult

    /** The email matches the account on this phone; the password does not. See [WrongEmail]. */
    data object WrongPassword : AuthResult

    /** Wrong answer/password where there is only one field to be wrong (reset, change). */
    data object WrongCredentials : AuthResult

    /** Signing in is refused for a while after too many wrong tries. */
    data class LockedOut(val secondsLeft: Long) : AuthResult
}

/**
 * The account: creating it, signing in and out, changing and recovering the password.
 *
 * Everything here happens on the phone. There IS a server now (M14), but this is not a client
 * for it: the account is created and checked against local storage, so a patient can unlock
 * the app on a bus with no signal. Talking to the cloud is [com.physiosaathi.sync.SyncRepository]'s
 * job, and it keeps its own credentials -- the two are deliberately separate, which is why
 * recovering an account on a new phone has to create the local one as well.
 *
 * Hashing runs on the IO dispatcher. 120,000 PBKDF2 rounds on a slow phone is long enough to
 * drop a frame, and a sign-in button that freezes the screen reads as a crash.
 */
class AccountRepository(
    private val dao: AccountDao,
    private val settings: SettingsRepository,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    val account: Flow<AccountEntity?> = dao.observe()

    /** The name to greet them by, when there is an account. */
    val displayName: Flow<String?> = dao.observe().map { it?.displayName }

    suspend fun hasAccount(): Boolean = dao.count() > 0

    /** Whether someone is signed in right now. Survives the app being closed. */
    suspend fun isSignedIn(): Boolean = settings.isSignedIn()

    val signedIn: Flow<Boolean> = settings.signedIn

    suspend fun signUp(
        name: String,
        email: String,
        password: String,
        repeatPassword: String,
        securityQuestion: String,
        securityAnswer: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        val problems = Credentials.checkSignUp(name, email, password, repeatPassword)
        if (problems.isNotEmpty()) return@withContext AuthResult.Invalid(problems)
        if (hasAccount()) return@withContext AuthResult.AccountExists

        // A question with no answer cannot be stored, and storing the question alone would
        // be worse than useless: the screens would offer a recovery that can never succeed.
        // Refused here as well as on the screen, so no caller can drop it in silence.
        if (securityQuestion.isNotBlank() && securityAnswer.isBlank()) {
            return@withContext AuthResult.Invalid(listOf(CredentialProblem.SECURITY_ANSWER_EMPTY))
        }

        val hashed = Passwords.hash(password)
        // The answer is hashed exactly like the password, because it IS a password: anyone
        // who knows it can take the account over.
        val answer = if (securityQuestion.isNotBlank() && securityAnswer.isNotBlank()) {
            Passwords.hash(normaliseAnswer(securityAnswer))
        } else null
        dao.put(
            AccountEntity(
                email = Credentials.normalise(email),
                displayName = name.trim(),
                passwordHash = hashed.hash,
                passwordSalt = hashed.salt,
                passwordIterations = hashed.iterations,
                securityQuestion = if (answer != null) securityQuestion.trim() else "",
                securityAnswerHash = answer?.hash.orEmpty(),
                securityAnswerSalt = answer?.salt.orEmpty(),
                createdAtMillis = now(),
            ),
        )
        settings.setSignedIn(true)
        settings.setFailedSignIns(0, 0L)
        AuthResult.Ok
    }

    suspend fun signIn(email: String, password: String): AuthResult = withContext(Dispatchers.IO) {
        val account = dao.get() ?: return@withContext AuthResult.NoAccount

        val lockedFor = lockoutSecondsLeft()
        if (lockedFor > 0) return@withContext AuthResult.LockedOut(lockedFor)

        val emailMatches = account.email == Credentials.normalise(email)
        val passwordMatches = Passwords.matches(password, account.stored())
        if (!emailMatches || !passwordMatches) {
            settings.setFailedSignIns(settings.failedSignIns() + 1, now())
            return@withContext if (!emailMatches) AuthResult.WrongEmail else AuthResult.WrongPassword
        }
        settings.setFailedSignIns(0, 0L)
        settings.setSignedIn(true)
        AuthResult.Ok
    }

    /**
     * Signs out. Nothing is deleted: the plan, the history and the measurements stay on the
     * phone, because they are the point of the app and losing them would be a far worse
     * outcome than an unwanted sign-out.
     */
    suspend fun signOut() = settings.setSignedIn(false)

    /**
     * Signs in, or creates the account, from a Google identity.
     *
     * One phone holds one account, so there are three cases and all three have to be right:
     *
     *  - No account yet: make one from the Google identity. Nothing is lost, because there was
     *    nothing there.
     *  - An account whose Google subject matches: sign in. This is the ordinary case, and the
     *    one that must work on a new phone after a reinstall.
     *  - An account that belongs to somebody else: refuse, and say so. Quietly replacing it
     *    would throw away a patient's plan and history, which is the worst thing this app
     *    could do. They can sign out of the other account first if it really is theirs.
     *
     * The id token is NOT verified here. It is verified by the server when this account next
     * syncs; on the phone it only decides which local row to open, and the token came from
     * Google Play services rather than off the network.
     */
    suspend fun signInWithGoogle(identity: GoogleIdentity): AuthResult = withContext(Dispatchers.IO) {
        val existing = dao.get()

        if (existing != null) {
            val sameAccount = existing.googleSubject == identity.subject ||
                // An account made here with the same email address, signing in with Google for
                // the first time: adopt it rather than refuse. It is the same person and the
                // same email, and the alternative is telling them their own data is not theirs.
                (existing.googleSubject == null && existing.email == Credentials.normalise(identity.email))
            if (!sameAccount) return@withContext AuthResult.AccountExists

            if (existing.googleSubject == null) {
                dao.put(existing.copy(googleSubject = identity.subject))
            }
            settings.setFailedSignIns(0, 0L)
            settings.setSignedIn(true)
            return@withContext AuthResult.Ok
        }

        // A password nobody will ever type, so the column is filled without being a way in.
        // A Google account has no password here by design; the screens that would change one
        // are hidden for it.
        val unusable = Passwords.hash(java.util.UUID.randomUUID().toString())
        dao.put(
            AccountEntity(
                email = Credentials.normalise(identity.email),
                displayName = identity.displayName.trim().ifBlank { identity.email.substringBefore('@') },
                passwordHash = unusable.hash,
                passwordSalt = unusable.salt,
                passwordIterations = unusable.iterations,
                // No question either: recovery for a Google account is Google's own.
                securityQuestion = "",
                securityAnswerHash = unusable.hash,
                securityAnswerSalt = unusable.salt,
                createdAtMillis = now(),
                googleSubject = identity.subject,
            ),
        )
        settings.setFailedSignIns(0, 0L)
        settings.setSignedIn(true)
        AuthResult.Ok
    }

    /** Whether the account on this phone is a Google one, and so has no password to change. */
    suspend fun isGoogleAccount(): Boolean = dao.get()?.googleSubject != null

    suspend fun changePassword(current: String, new: String, repeat: String): AuthResult =
        withContext(Dispatchers.IO) {
            val account = dao.get() ?: return@withContext AuthResult.NoAccount
            val problems = listOfNotNull(
                Credentials.checkPassword(new, account.email),
                Credentials.checkRepeat(new, repeat),
            )
            if (problems.isNotEmpty()) return@withContext AuthResult.Invalid(problems)
            if (!Passwords.matches(current, account.stored())) return@withContext AuthResult.WrongCredentials
            val hashed = Passwords.hash(new)
            dao.put(
                account.copy(
                    passwordHash = hashed.hash,
                    passwordSalt = hashed.salt,
                    passwordIterations = hashed.iterations,
                ),
            )
            AuthResult.Ok
        }

    /** The question to put to someone who has forgotten their password. */
    suspend fun securityQuestion(): String? = dao.get()?.securityQuestion?.takeIf { it.isNotBlank() }

    /** Sets a new password on a correct answer to the security question. */
    suspend fun resetWithSecurityAnswer(answer: String, new: String, repeat: String): AuthResult =
        withContext(Dispatchers.IO) {
            val account = dao.get() ?: return@withContext AuthResult.NoAccount
            if (account.securityQuestion.isBlank() || account.securityAnswerHash.isBlank() ||
                account.securityAnswerSalt.isBlank() || answer.isBlank()
            ) return@withContext AuthResult.WrongCredentials
            val problems = listOfNotNull(
                Credentials.checkPassword(new, account.email),
                Credentials.checkRepeat(new, repeat),
            )
            if (problems.isNotEmpty()) return@withContext AuthResult.Invalid(problems)
            val stored = Passwords.Hashed(
                account.securityAnswerHash,
                account.securityAnswerSalt,
                account.passwordIterations,
            )
            if (!Passwords.matches(normaliseAnswer(answer), stored)) {
                return@withContext AuthResult.WrongCredentials
            }
            val hashed = Passwords.hash(new)
            dao.put(
                account.copy(
                    passwordHash = hashed.hash,
                    passwordSalt = hashed.salt,
                    passwordIterations = hashed.iterations,
                ),
            )
            settings.setFailedSignIns(0, 0L)
            settings.setSignedIn(true)
            AuthResult.Ok
        }

    /**
     * How long sign-in is refused for.
     *
     * After [TRIES_BEFORE_LOCKOUT] wrong attempts there is a wait, so somebody who picked the
     * phone up cannot sit and try birthdays. The wait is short, because the likeliest person
     * being kept out is the owner, mistyping.
     */
    suspend fun lockoutSecondsLeft(): Long {
        val failed = settings.failedSignIns()
        if (failed < TRIES_BEFORE_LOCKOUT) return 0
        val since = now() - settings.lastFailedSignInAt()
        val left = LOCKOUT_MS - since
        return if (left <= 0) 0 else (left + 999) / 1_000
    }

    private fun AccountEntity.stored() =
        Passwords.Hashed(passwordHash, passwordSalt, passwordIterations)

    /** Case and stray spaces must not decide whether somebody gets back into their account. */
    private fun normaliseAnswer(answer: String) = answer.trim().lowercase()

    companion object {
        const val TRIES_BEFORE_LOCKOUT = 5
        const val LOCKOUT_MS = 60_000L
    }
}
