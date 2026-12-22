package com.physiosaathi.domain

/**
 * What the patient's recent record says, distilled for the advisor.
 *
 * The profile answers say who the patient is; these say how the last fortnight
 * actually went. Everything is nullable / zero when unknown: the advisor says
 * less when it knows less, and in particular the high-activity tier stays
 * locked until the record itself shows readiness (see Recommender).
 *
 * Pure data, built by the ViewModel from sessions / steps / weighings, so the
 * rules stay a pure function a physiotherapist can read and tests can drive.
 */
data class AdvisorSignals(
    /** Sessions recorded in the last 14 days (finished, stopped, or pain-stopped). */
    val sessionsLast14: Int = 0,
    /** Of those, how many were completed in full without a pain stop. */
    val completedLast14: Int = 0,
    /** Sessions stopped because of pain in the last 14 days. */
    val painStoppedLast14: Int = 0,
    /**
     * Completed sessions as a fraction of what the plan asked for over 14 days,
     * 0..1. Null when there is no plan to measure against.
     */
    val adherenceRate: Float? = null,
    /** Mean 0-10 pain score reported after recent sessions. Null if never reported. */
    val recentPainAverage: Float? = null,
    /** Recent week mean pain minus the week before: positive = getting worse. */
    val painTrendDelta: Float? = null,
    /** Best measured joint angle per exercise id, recent sessions only. */
    val bestAngleByExercise: Map<String, Float> = emptyMap(),
    /** Mean daily steps over the last 7 days with step data. Null if none. */
    val averageSteps7: Int? = null,
    /** Weight change over roughly the last 30 days, kg. Positive = gained. */
    val weightChange30Kg: Float? = null,
    /** Exercise ids already in the active plan. */
    val plannedExerciseIds: Set<String> = emptySet(),
) {
    /** A track record exists at all. */
    val hasRecord: Boolean get() = sessionsLast14 > 0

    /** Doing most of what the plan asks, over a real sample. */
    val goodAdherence: Boolean
        get() = sessionsLast14 >= MIN_SESSIONS_FOR_RECORD &&
            (adherenceRate ?: completionRate) >= GOOD_ADHERENCE

    val completionRate: Float
        get() = if (sessionsLast14 == 0) 0f else completedLast14.toFloat() / sessionsLast14

    /** Pain is low and not climbing, as far as the record shows. */
    val painSettled: Boolean
        get() = painStoppedLast14 == 0 &&
            (recentPainAverage == null || recentPainAverage <= LOW_PAIN) &&
            (painTrendDelta == null || painTrendDelta <= PAIN_RISE)

    /** Pain the record says is a problem right now. */
    val painHigh: Boolean
        get() = painStoppedLast14 >= 2 || (recentPainAverage ?: 0f) >= HIGH_PAIN

    companion object {
        const val MIN_SESSIONS_FOR_RECORD = 6
        const val GOOD_ADHERENCE = 0.6f
        const val LOW_PAIN = 3f
        const val HIGH_PAIN = 7f
        const val PAIN_RISE = 2f
    }
}

/** One session, reduced to what the signals need. Built by the ViewModel. */
data class SessionSignal(
    val exerciseId: String,
    val day: Long,
    val completed: Boolean,
    val stoppedForPain: Boolean,
    val painScore: Int?,
    val bestAngle: Float?,
)

object AdvisorSignalBuilder {

    /**
     * Distils raw records into [AdvisorSignals]. [expectedSessions14] is what the
     * active plan asks for over 14 days (0 = no plan, adherence unknown).
     * [stepsByDay] and [weightsByDay] are epoch-day to value maps.
     */
    fun build(
        sessions: List<SessionSignal>,
        today: Long,
        expectedSessions14: Int,
        stepsByDay: Map<Long, Int>,
        weightsByDay: Map<Long, Float>,
        plannedExerciseIds: Set<String>,
    ): AdvisorSignals {
        val last14 = sessions.filter { it.day in (today - 13)..today }
        val completed = last14.count { it.completed }
        val painScores = last14.mapNotNull { it.painScore }
        val thisWeek = last14.filter { it.day > today - 7 }.mapNotNull { it.painScore }
        val lastWeek = last14.filter { it.day <= today - 7 }.mapNotNull { it.painScore }
        val bestAngles = last14
            .filter { it.bestAngle != null }
            .groupBy { it.exerciseId }
            .mapValues { (_, rows) -> rows.mapNotNull { it.bestAngle }.max() }
        val stepDays = stepsByDay.filterKeys { it in (today - 6)..today }.values
        val weightChange = run {
            val sorted = weightsByDay.entries.sortedBy { it.key }
            val latest = sorted.lastOrNull() ?: return@run null
            val earlier = sorted.lastOrNull { it.key <= today - 21 } ?: return@run null
            if (latest.key - earlier.key < 14) null else latest.value - earlier.value
        }
        return AdvisorSignals(
            sessionsLast14 = last14.size,
            completedLast14 = completed,
            painStoppedLast14 = last14.count { it.stoppedForPain },
            adherenceRate = if (expectedSessions14 > 0) {
                (completed.toFloat() / expectedSessions14).coerceIn(0f, 1f)
            } else null,
            recentPainAverage = if (painScores.isEmpty()) null else painScores.average().toFloat(),
            painTrendDelta = if (thisWeek.isEmpty() || lastWeek.isEmpty()) null
                else (thisWeek.average() - lastWeek.average()).toFloat(),
            bestAngleByExercise = bestAngles,
            averageSteps7 = if (stepDays.isEmpty()) null else stepDays.average().toInt(),
            weightChange30Kg = weightChange,
            plannedExerciseIds = plannedExerciseIds,
        )
    }
}
