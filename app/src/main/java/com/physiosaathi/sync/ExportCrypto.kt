package com.physiosaathi.sync

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A backup file the patient keeps themselves, locked with a password they choose.
 *
 * The server backup needs an account and a server somebody runs. This needs neither:
 * one file they can keep on a memory card, send to a family member, or move to a new
 * phone. It is the same JSON snapshot as the server backup, encrypted with
 * AES-256-GCM under a key stretched from their password (PBKDF2, 210,000 rounds).
 * Without the password the file says nothing -- and with a forgotten password it
 * cannot be opened by anybody, including us, which the screen says out loud.
 *
 * Format, one part per line: a marker, the salt, the IV, then the ciphertext,
 * each Base64. Plain lines rather than JSON so the file can be checked by eye.
 */
object ExportCrypto {

    private const val MARKER = "PHYSIOSAATHI-EXPORT-1"
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256

    fun encrypt(plainText: String, password: CharArray): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        val sealed = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return listOf(
            MARKER,
            encoder.encodeToString(salt),
            encoder.encodeToString(iv),
            encoder.encodeToString(sealed),
        ).joinToString("\n")
    }

    /** The snapshot text, or null if the file is not ours or the password is wrong. */
    fun decrypt(text: String, password: CharArray): String? {
        val parts = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size != 4 || parts[0] != MARKER) return null
        return try {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(parts[1])
            val iv = decoder.decode(parts[2])
            val sealed = decoder.decode(parts[3])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
            String(cipher.doFinal(sealed), Charsets.UTF_8)
        } catch (e: Exception) {
            // Wrong password and a damaged file look the same from here, and the
            // screen says so rather than pretending to know which it was.
            null
        }
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }
}
