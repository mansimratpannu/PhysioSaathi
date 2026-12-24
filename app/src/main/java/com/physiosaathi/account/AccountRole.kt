package com.physiosaathi.account

/**
 * Who an account belongs to, chosen on the login page and kept in `users/{uid}`.
 *
 * It decides which half of the app opens, and nothing else. Anybody can sign up and call
 * themselves a doctor, so the role never grants access to a patient: only that patient does,
 * with an invite code or by accepting the doctor's request (see firestore.rules).
 */
enum class AccountRole {
    PATIENT,
    DOCTOR,

    /** Follows a patient. May later become a patient or a doctor with the same account. */
    FAMILY;

    companion object {
        fun fromWire(value: String?): AccountRole? = entries.firstOrNull { it.name == value }
    }
}

/** What `users/{uid}` says about an account. [role] is null for one made before roles existed. */
data class AccountEntry(val role: AccountRole?, val name: String)
