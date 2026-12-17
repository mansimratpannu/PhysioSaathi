package com.physiosaathi.account

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Turns a password into something safe to store, and checks one against what was stored.
 *
 * The password itself is NEVER written down -- not to the database, not to the preferences,
 * not to the log. What is stored is a PBKDF2 hash and the random salt it was made with, so
 * someone holding the phone's database still cannot read the password out of it.
 *
 * PBKDF2-HMAC-SHA256 is used because it is in the Android platform itself: no library, no
 * download, and so it works on a phone that has never been online, which is the only kind of
 * phone this app assumes. Argon2 would be a better choice on a server; it is not available
 * here without shipping native code.
 *
 * The iteration count is a deliberate compromise. It has to be high enough to make guessing
 * expensive and low enough that an eight-year-old phone in a village clinic does not appear
 * to freeze while someone signs in.
 */
object Passwords {

    /** Chosen for a low-end phone: around a fifth of a second on the devices we target. */
    const val ITERATIONS = 120_000

    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16

    data class Hashed(val hash: String, val salt: String, val iterations: Int = ITERATIONS)

    fun newSalt(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(SALT_BYTES)
        random.nextBytes(bytes)
        return encode(bytes)
    }

    fun hash(password: String, salt: String = newSalt(), iterations: Int = ITERATIONS): Hashed {
        val key = PBEKeySpec(password.toCharArray(), decode(salt), iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = try {
            factory.generateSecret(key).encoded
        } finally {
            // The char array holding the password is wiped as soon as it has been used, so a
            // heap dump taken later does not contain it.
            key.clearPassword()
        }
        return Hashed(encode(bytes), salt, iterations)
    }

    /**
     * True when [password] is the one that produced [stored].
     *
     * The comparison is constant-time: a comparison that returns early on the first wrong byte
     * leaks, through its own timing, how much of a guess was right.
     */
    fun matches(password: String, stored: Hashed): Boolean {
        // Android's PBKDF2 provider throws on an empty password where the JVM's quietly accepts
        // one, so hashing "" here crashed on a phone and passed every test on a PC. Signing in
        // hands this whatever is in the field, so an empty box used to take the app down.
        //
        // Refusing it outright is also correct rather than merely safe: sign-up requires at
        // least MIN_PASSWORD characters, so no stored hash was ever made from an empty
        // password and no empty password can match one. Returning early leaks nothing that
        // the length rule does not already make public.
        if (password.isEmpty()) return false

        val candidate = hash(password, stored.salt, stored.iterations)
        return MessageDigest.isEqual(decode(candidate.hash), decode(stored.hash))
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
}
