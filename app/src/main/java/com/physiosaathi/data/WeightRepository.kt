package com.physiosaathi.data

import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.WeightEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.ProgressSuggestion
import com.physiosaathi.domain.Weighing
import com.physiosaathi.domain.WeightProgress
import com.physiosaathi.domain.WeightTrend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Everything the progress card needs to say its piece. */
data class WeightReview(
    val weighings: List<Weighing> = emptyList(),
    val trend: WeightTrend = WeightTrend.TOO_SOON,
    val suggestion: ProgressSuggestion = ProgressSuggestion.KEEP_GOING,
    val lostKg: Float = 0f,
    /** True when it is time to ask them to step on the scales. */
    val askForAWeighing: Boolean = false,
    val latestKg: Float? = null,
)

/**
 * The patient's weight over time, and what there is to say about it. See [WeightProgress] for
 * why it never touches the plan.
 */
class WeightRepository(
    db: PhysioDatabase,
    private val settings: SettingsRepository,
) {
    private val dao = db.weightDao()

    val weighings: Flow<List<Weighing>> =
        dao.watch().map { rows -> rows.map { Weighing(it.day, it.kilograms) } }

    /**
     * Records a weighing, and keeps the profile's current weight in step with it.
     *
     * The profile's weight is behind every calorie figure, so letting it drift away from what
     * the scales say would have the app counting for a person who no longer exists.
     */
    suspend fun record(day: Long, kilograms: Float, nowMillis: Long): Boolean {
        if (!WeightProgress.isPlausible(kilograms)) return false
        dao.upsert(WeightEntity(day = day, kilograms = kilograms, recordedAtMillis = nowMillis))
        val profile = settings.currentProfile()
        settings.setProfile(profile.copy(weightKg = kilograms))
        return true
    }

    suspend fun forget(day: Long) = dao.delete(day)

    /** The whole picture, for the card that shows it. */
    suspend fun review(profile: PatientProfile, sessionsDone: Int, today: Long): WeightReview {
        val rows = dao.all().map { Weighing(it.day, it.kilograms) }
        val trend = WeightProgress.trend(rows)
        return WeightReview(
            weighings = rows,
            trend = trend,
            suggestion = WeightProgress.suggestion(trend),
            lostKg = WeightProgress.lostSoFar(rows),
            askForAWeighing = WeightProgress.shouldAskForAWeighing(
                goal = profile.goal,
                sessionsDone = sessionsDone,
                lastCheckDay = rows.maxOfOrNull { it.day },
                today = today,
            ),
            latestKg = rows.maxByOrNull { it.day }?.kilograms,
        )
    }
}
