package com.physiosaathi.account

/**
 * What is wrong with an email address or a password, before any of it is saved.
 *
 * Each case is its own value rather than a message, so the screen can say the thing in
 * Punjabi, Hindi or English and the rules can be tested without a phone.
 */
enum class CredentialProblem {
    EMAIL_EMPTY,
    EMAIL_MALFORMED,
    PASSWORD_TOO_SHORT,
    PASSWORD_ALL_ONE_CHARACTER,
    PASSWORD_IS_THE_EMAIL,
    PASSWORDS_DO_NOT_MATCH,
    NAME_EMPTY,

    /**
     * A recovery question was chosen but left unanswered.
     *
     * Without this the question was dropped in silence -- the account was made, nothing
     * was stored, and the patient found out only on the day they could not get in, which
     * is the one day it had to work.
     */
    SECURITY_ANSWER_EMPTY,
}

object Credentials {

    /**
     * Eight, not twelve.
     *
     * This is a phone held by one person, with no network and no way to guess at it remotely.
     * The realistic threat is somebody picking the phone up, not a cracking rig. A rule long
     * enough to force a written-down password would make things worse, not better.
     */
    const val MIN_PASSWORD = 8

    /** Deliberately loose: there is one @, something before it, and a dot after it. */
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+$")

    fun checkEmail(email: String): CredentialProblem? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> CredentialProblem.EMAIL_EMPTY
            !EMAIL.matches(trimmed) -> CredentialProblem.EMAIL_MALFORMED
            else -> null
        }
    }

    fun checkName(name: String): CredentialProblem? =
        if (name.isBlank()) CredentialProblem.NAME_EMPTY else null

    fun checkPassword(password: String, email: String = ""): CredentialProblem? = when {
        password.length < MIN_PASSWORD -> CredentialProblem.PASSWORD_TOO_SHORT
        password.toSet().size == 1 -> CredentialProblem.PASSWORD_ALL_ONE_CHARACTER
        email.isNotBlank() && password.equals(email.trim(), ignoreCase = true) ->
            CredentialProblem.PASSWORD_IS_THE_EMAIL
        else -> null
    }

    fun checkRepeat(password: String, repeat: String): CredentialProblem? =
        if (password != repeat) CredentialProblem.PASSWORDS_DO_NOT_MATCH else null

    /**
     * The answer to a chosen recovery question, which is as much a credential as the
     * password: a blank one means the question cannot be stored at all.
     */
    fun checkSecurityAnswer(answer: String): CredentialProblem? =
        if (answer.isBlank()) CredentialProblem.SECURITY_ANSWER_EMPTY else null

    /**
     * Everything wrong with a sign-up, in the order the fields appear on the screen.
     *
     * [recoveryAnswer] is checked only when recovery was switched on; leave it null when
     * it was not, since there is then no question to answer.
     */
    fun checkSignUp(
        name: String,
        email: String,
        password: String,
        repeat: String,
        recoveryAnswer: String? = null,
    ): List<CredentialProblem> =
        listOfNotNull(
            checkName(name),
            checkEmail(email),
            checkPassword(password, email),
            checkRepeat(password, repeat),
            recoveryAnswer?.let { checkSecurityAnswer(it) },
        )

    /** Stored and compared in lower case: nobody means a different account by a capital letter. */
    fun normalise(email: String): String = email.trim().lowercase()
}
