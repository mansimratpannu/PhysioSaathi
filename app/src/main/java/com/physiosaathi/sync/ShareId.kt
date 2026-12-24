package com.physiosaathi.sync

import com.physiosaathi.account.AccountRole

/**
 * The ID every patient and doctor has: `PT-7K4M-2QXX` for a patient, `DR-…` for a doctor.
 *
 * It is a name, not a key. A doctor who has a patient's ID can ask to be linked and is shown
 * nothing until the patient accepts, so it is short enough to read out across a desk -- unlike
 * an [InviteCode], which links whoever holds it and is long for that reason.
 *
 * No 0, O, 1, I or L, which look alike on paper. The last character is worked out from the
 * others, so one wrong letter, or two swapped, is caught on the phone instead of sending a
 * request to a stranger.
 */
object ShareId {

    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    /** Shown under the box, so people know what they are looking for. */
    const val EXAMPLE = "PT-7K4M-2QXX"

    private const val BODY = 7
    private const val LENGTH = BODY + 1

    /** A new ID, or null for a role that has none. [nextInt] gives a random number below its argument. */
    fun generate(role: AccountRole, nextInt: (Int) -> Int): String? {
        val prefix = prefix(role) ?: return null
        val body = String(CharArray(BODY) { ALPHABET[nextInt(ALPHABET.length)] })
        return format(prefix, body + checkCharacter(body))
    }

    /**
     * What somebody typed, as it is stored, or null if it cannot be a [role]'s ID.
     * Spaces, dashes and letter case do not matter, and the first two letters may be left out.
     */
    fun parse(typed: String, role: AccountRole): String? {
        val prefix = prefix(role) ?: return null
        val letters = typed.uppercase().filter { it.isLetterOrDigit() }
        val code = when (letters.length) {
            LENGTH -> letters
            LENGTH + prefix.length -> if (letters.startsWith(prefix)) letters.drop(prefix.length) else return null
            else -> return null
        }
        if (code.any { it !in ALPHABET } || checkCharacter(code.take(BODY)) != code.last()) return null
        return format(prefix, code)
    }

    private fun prefix(role: AccountRole): String? = when (role) {
        AccountRole.PATIENT -> "PT"
        AccountRole.DOCTOR -> "DR"
        AccountRole.FAMILY -> null
    }

    private fun format(prefix: String, code: String) = "$prefix-${code.take(4)}-${code.drop(4)}"

    /**
     * Each place counts by a different weight, and 31 is prime, which is what makes every
     * single wrong character and every swapped pair change the answer.
     */
    private fun checkCharacter(body: String): Char {
        val sum = body.withIndex().sumOf { (i, c) -> (i + 2) * ALPHABET.indexOf(c) }
        return ALPHABET[(ALPHABET.length - sum % ALPHABET.length) % ALPHABET.length]
    }
}
