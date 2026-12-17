package com.physiosaathi.ui.advisor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.WeightRepository
import com.physiosaathi.data.WeightReview
import com.physiosaathi.data.HistoryRepository
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Advice
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.Recommender
import com.physiosaathi.domain.Suggestion
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AdvisorViewModel(
    private val settings: SettingsRepository,
    private val plan: PlanRepository,
    private val weights: WeightRepository,
    private val history: HistoryRepository,
) : ViewModel() {

    /** The saved answers (null while the first read is in flight). */
    val profile: StateFlow<PatientProfile?> = settings.settings
        .map { it.profile }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The advice for those answers. Recomputed by the same pure function the tests use. */
    val advice: StateFlow<Advice?> = settings.settings
        .map { Recommender.advise(it.profile) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Exercise + side pairs already in the plan, so the screen does not offer to add them twice. */
    val alreadyPlanned: StateFlow<Set<Pair<String, Side>>> = plan.exercises
        .map { list -> list.filter { it.endDay == null }.map { it.exerciseId to it.side }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _review = MutableStateFlow<WeightReview?>(null)
    val review: StateFlow<WeightReview?> = _review.asStateFlow()

    private val _proposedStepGoal = MutableStateFlow(0)
    val proposedStepGoal: StateFlow<Int> = _proposedStepGoal.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        refreshReview()
    }

    /** Re-reads the weighings and works out what they say. */
    fun refreshReview() = viewModelScope.launch {
        val profile = settings.currentProfile()
        _review.value = weights.review(
            profile = profile,
            sessionsDone = history.sessionCount(),
            today = LocalDate.now().toEpochDay(),
        )
        _proposedStepGoal.value = weights.proposedStepGoal()
    }

    /** Saves a weighing the patient just typed in, then re-reads the trend. */
    fun recordWeight(kilograms: Float) = viewModelScope.launch {
        _busy.value = true
        weights.record(
            day = LocalDate.now().toEpochDay(),
            kilograms = kilograms,
            nowMillis = System.currentTimeMillis(),
        )
        _busy.value = false
        refreshReview()
    }

    /**
     * Takes the offer up. Only ever called from the button on the progress card -- nothing in
     * this class calls it on the patient's behalf.
     */
    fun acceptSuggestion() = viewModelScope.launch {
        _busy.value = true
        weights.applySuggestion(plan, LocalDate.now().toEpochDay())
        _busy.value = false
        refreshReview()
    }

    fun save(profile: PatientProfile) = viewModelScope.launch {
        settings.setProfile(profile)
        refreshReview()
    }

    /**
     * Copies a suggestion into the plan at the suggested amount. The patient can edit it in
     * plan setup afterwards, exactly as if they had typed it in from the doctor's sheet.
     */
    fun addToPlan(suggestion: Suggestion) = viewModelScope.launch {
        plan.addExercise(
            exerciseId = suggestion.exercise.id,
            side = suggestion.side,
            sets = suggestion.dose.sets,
            repsPerSet = suggestion.dose.repsPerSet,
            timesPerDay = suggestion.dose.timesPerDay,
            today = todayEpochDay(),
        )
    }

    companion object {
        val Factory = physioViewModelFactory {
            AdvisorViewModel(it.settingsRepository, it.planRepository, it.weightRepository, it.historyRepository)
        }
    }
}
