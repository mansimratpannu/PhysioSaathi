package com.physiosaathi.domain

/**
 * What the two small badges beside the bell on Home show: the streak and the level.
 *
 * Kept apart from the drawing so the rules can be tested without a screen.
 */
object BarBadges {
    /** Past this the flame reads "99+": four digits inside a flame cannot be read. */
    const val MAX_STREAK_SHOWN = 99

    /**
     * The number drawn inside the flame, or null once it is past [MAX_STREAK_SHOWN] (the
     * flame then says "99+"). A streak of zero is shown as 0, not hidden: the patient asked
     * to always see where they stand, and an empty corner says nothing.
     */
    fun streakNumber(days: Int): Int? = days.coerceAtLeast(0).takeIf { it <= MAX_STREAK_SHOWN }

    /** The level for this many awards. Everybody starts on level 1, never on none. */
    fun level(awardsEarned: Int): Level = Level.forAwards(awardsEarned.coerceAtLeast(0))
}
