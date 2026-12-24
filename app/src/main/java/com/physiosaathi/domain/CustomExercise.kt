package com.physiosaathi.domain

/**
 * An exercise a doctor wrote in by name, carried in the id ("custom:Wall slides").
 *
 * Doctors can no longer add these: the camera cannot count a movement the app has never seen,
 * and nothing else counts one. Plans and history written before that still have them, so their
 * names are still read. In a plan, one can be read but not started.
 */
object CustomExercise {
    private const val PREFIX = "custom:"

    fun isCustom(exerciseId: String): Boolean = exerciseId.startsWith(PREFIX)

    /** The name as the patient typed it, or null for a built-in exercise. */
    fun nameOf(exerciseId: String): String? =
        if (isCustom(exerciseId)) exerciseId.removePrefix(PREFIX).ifBlank { null } else null
}
