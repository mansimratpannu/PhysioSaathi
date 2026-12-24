package com.physiosaathi.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Exercising
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** One past go at this exercise, reduced to what the page actually shows. */
data class PastSession(
    val daysAgo: Int,
    val reps: Int,
    val targetReps: Int,
)

data class ExerciseDetailUiState(
    val recent: List<PastSession> = emptyList(),
    /** Null until the patient has given one. Without it there is no calorie figure. */
    val weightKg: Float? = null,
    /** The patient's Settings choice, so the timer tab's beep obeys it like the session's. */
    val soundOn: Boolean = true,
) {
    /**
     * What this much work would burn, or null when it cannot be known.
     *
     * Null rather than zero, and rendered as a dash rather than a number: calories come from
     * body weight and there is no honest default for somebody who has not given theirs. The
     * session screen already works this way and this page matches it.
     */
    fun kilocalories(exercise: ExerciseDefinition?, sets: Int, repsPerSet: Int): Int? {
        if (exercise == null || weightKg == null || weightKg <= 0f) return null
        return Exercising.kilocalories(
            effort = exercise.effort,
            weightKg = weightKg,
            durationMs = Exercising.estimatedMs(sets, repsPerSet, Exercising.secondsPerRep(exercise)),
        ).takeIf { it > 0 }
    }
}

/**
 * Backs the page one exercise gets when it is tapped.
 *
 * It reads rather than writes: nothing here changes a plan or records a session. Starting the
 * exercise hands over to [SessionViewModel], which is where that has always lived.
 */
class ExerciseDetailViewModel(
    exerciseId: String,
    history: HistoryRepository,
    settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<ExerciseDetailUiState> = combine(
        history.observeSessionsFor(exerciseId, RECENT),
        settings.settings,
    ) { sessions, s ->
        val today = todayEpochDay()
        ExerciseDetailUiState(
            recent = sessions.map {
                PastSession(
                    // Clamped at zero so a session recorded on a phone whose clock is ahead
                    // cannot show as happening in the future.
                    daysAgo = (today - it.day).toInt().coerceAtLeast(0),
                    reps = it.reps,
                    targetReps = it.targetReps,
                )
            },
            weightKg = s.profile.weightKg,
            soundOn = s.soundOn,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseDetailUiState())

    companion object {
        /** How many past goes the check-in tab lists. Enough to see a trend, short enough to read. */
        const val RECENT = 5

        fun factory(exerciseId: String) = physioViewModelFactory {
            ExerciseDetailViewModel(exerciseId, it.historyRepository, it.settingsRepository)
        }
    }
}
