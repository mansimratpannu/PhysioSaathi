package com.physiosaathi.domain

import com.physiosaathi.data.db.SessionEntity
import kotlin.math.roundToInt

/**
 * How cleanly the exercises were done, as a percentage.
 *
 * The figure is the share of reps the camera counted WITHOUT raising a form warning. Every
 * part of it is measured: [SessionEntity.reps] and [SessionEntity.repsWithWarning] are
 * written by the rep counter while the camera is watching, against the same joint-angle
 * checks that drive the on-screen corrections.
 *
 * It is deliberately not a score out of anything else. It does not reward doing more reps,
 * it does not fall because a day was missed, and it is not an assessment of the person --
 * only of the reps the camera actually saw.
 *
 * NOTE for whoever reviews the thresholds: this inherits every placeholder angle in
 * ExerciseDefinitions. Until a physiotherapist has been over them, a low percentage may say
 * more about the threshold than about the patient.
 */
object Accuracy {

    /** Sessions the camera watched. Nothing else can say anything about form. */
    fun watched(sessions: List<SessionEntity>): List<SessionEntity> =
        sessions.filter { it.bestAngle != null && it.reps > 0 }

    /**
     * The percentage, or null when the camera has not watched anything yet.
     *
     * Null rather than 100: a patient who has never switched the camera on has not earned a
     * perfect score, and showing one would be the app inventing a result. The card hides
     * itself instead.
     */
    fun percent(sessions: List<SessionEntity>): Int? {
        val watched = watched(sessions)
        val reps = watched.sumOf { it.reps }
        if (reps == 0) return null
        val clean = watched.sumOf { (it.reps - it.repsWithWarning).coerceAtLeast(0) }
        return (clean * 100f / reps).roundToInt().coerceIn(0, 100)
    }

    /** How many days back the figure looks. Recent form, not a lifetime average. */
    const val WINDOW_DAYS = 28
}
