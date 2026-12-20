package com.physiosaathi.data

import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.WeightEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.ProgressSuggestion
import com.physiosaathi.domain.StepGoalAdvice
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
 * The patient's weight over time, and what it means for their plan.
 *
 * The one thing this does not do is act on its own. [applySuggestion] exists and is called from a
 * button, never from a review -- see [WeightProgress] for why a plan is not the app's to edit.
 */
class WeightRepository(
    private val db: PhysioDatabase,
    private val settings: SettingsRepository,
) {
    private val dao = db.weightDao()
    private val planDao = db.planDao()

    val weighings: Flow<List<Weighing>> =
        dao.watch().map { rows -> rows.map { Weighing(it.day, it.kilograms) } }

    /**
     * Records a weighing, and keeps the profile's current weight in step with it.
     *
     * The profile's weight feeds the exercise recommendations, so letting it drift away from
     * what the scales say would leave the advisor reasoning about a person who no longer exists.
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
            suggestion = WeightProgress.suggestion(trend, profile),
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

    /**
     * Takes the suggestion the patient just accepted: one more repetition per set on every
     * exercise, and a slightly higher step goal.
     *
     * Only ever reached from a button the patient pressed. The edit goes through the same
     * [PlanRepository.editExercise] path as a manual change, so it is dated from today and the
     * history of what they were doing before stays intact -- a doctor looking at the record can
     * still see what the plan was last month.
     */
    suspend fun applySuggestion(plan: PlanRepository, today: Long) {
        // Only what the patient is doing now. The table also holds exercises they removed and
        // the old versions of ones they changed (both with an end date); editing those would
        // bring them back into the plan and overwrite the day they really ended.
        planDao.getExercises().filter { it.endDay == null }.forEach { item ->
            plan.editExercise(
                old = item,
                side = item.side,
                sets = item.sets,
                repsPerSet = item.repsPerSet + WeightProgress.EXTRA_REPS_PER_SET,
                timesPerDay = item.timesPerDay,
                today = today,
            )
        }
        val current = settings.currentStepGoal()
        settings.setStepGoal(WeightProgress.raisedStepGoal(current))
    }

    /** What the raised step goal would be, for showing on the button before they press it. */
    suspend fun proposedStepGoal(): Int = WeightProgress.raisedStepGoal(settings.currentStepGoal())

    companion object {
        /** Kept here so the UI and the rules cannot drift apart. */
        const val LOWEST_SENSIBLE_GOAL = StepGoalAdvice.LOWEST
    }
}
