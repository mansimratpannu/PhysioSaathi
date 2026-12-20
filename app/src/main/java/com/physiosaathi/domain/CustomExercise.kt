package com.physiosaathi.domain

/**
 * An exercise the doctor prescribed that is not one of the built-in twelve.
 *
 * It lives in the plan like any other, with its name carried in the id
 * ("custom:Wall slides"), so no new table is needed and backups, history and the
 * report carry it without knowing it is special. The camera cannot watch it --
 * there are no thresholds for a movement the app has never seen -- so its sessions
 * are counted by tapping, and the app says so.
 */
object CustomExercise {
    private const val PREFIX = "custom:"

    fun isCustom(exerciseId: String): Boolean = exerciseId.startsWith(PREFIX)

    /** The name as the patient typed it, or null for a built-in exercise. */
    fun nameOf(exerciseId: String): String? =
        if (isCustom(exerciseId)) exerciseId.removePrefix(PREFIX).ifBlank { null } else null

    /** An id for [name], or null if the name is empty once tidied. */
    fun idFor(name: String): String? {
        val tidy = name.trim().replace(Regex("\\s+"), " ").take(60)
        return if (tidy.isEmpty()) null else PREFIX + tidy
    }
}
