package com.physiosaathi.ui.advisor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.WeightRepository
import com.physiosaathi.data.WeightReview
import com.physiosaathi.data.HistoryRepository
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Advice
import com.physiosaathi.domain.AdviceSource
import com.physiosaathi.domain.AdvisorSignalBuilder
import com.physiosaathi.domain.AdvisorSignals
import com.physiosaathi.domain.SessionSignal
import com.physiosaathi.sync.AiAdvisorRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
    private val walks: WalkRepository,
    private val aiAdvisor: AiAdvisorRepository,
) : ViewModel() {

    /** The saved answers (null while the first read is in flight). */
    val profile: StateFlow<PatientProfile?> = settings.settings
        .map { it.profile }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Recent-record signals, refreshed when the screen opens / profile changes. */
    private val _signals = MutableStateFlow(AdvisorSignals())
    val signals: StateFlow<AdvisorSignals> = _signals.asStateFlow()

    /** Where the suggestions on screen came from. */
    private val _source = MutableStateFlow(AdviceSource.ON_DEVICE)
    val source: StateFlow<AdviceSource> = _source.asStateFlow()

    private val _aiBusy = MutableStateFlow(false)
    val aiBusy: StateFlow<Boolean> = _aiBusy.asStateFlow()

    private val _aiAdvice = MutableStateFlow<Advice?>(null)

    /** On-device advice for the answers + recent record. The safety gate. */
    val gateAdvice: StateFlow<Advice?> = combine(settings.settings, _signals) { settings, signals ->
        Recommender.advise(settings.profile, signals = signals)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What the screen shows: AI-merged advice after a tap, else the gate. */
    val advice: StateFlow<Advice?> = combine(gateAdvice, _aiAdvice) { gate, ai -> ai ?: gate }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Explicit patient tap + consent (dialog in the screen) is the only way
     * here. Failure falls back to on-device advice with an honest label.
     */
    fun askAi(languageTag: String) = viewModelScope.launch {
        val gate = gateAdvice.value ?: return@launch
        _aiBusy.value = true
        val result = aiAdvisor.recommend(
            profile = settings.currentProfile(),
            signals = _signals.value,
            gate = gate,
            languageTag = languageTag,
        )
        _aiAdvice.value = result.advice
        _source.value = result.source
        _aiBusy.value = false
    }

    /** Rebuilds signals from sessions, steps, weighings and the active plan. */
    fun refreshSignals() = viewModelScope.launch {
        val today = LocalDate.now().toEpochDay()
        val sessions = history.observeSessions(today - 13, today).first()
        val steps = walks.observeStepsBetween(today - 6, today).first()
        val weighings = weights.weighings.first()
        val activePlan = plan.exercises.first().filter { it.endDay == null }
        _signals.value = AdvisorSignalBuilder.build(
            sessions = sessions.map {
                SessionSignal(it.exerciseId, it.day, it.completed, it.stoppedForPain, it.painScore, it.bestAngle)
            },
            today = today,
            expectedSessions14 = activePlan.sumOf { it.timesPerDay } * 14,
            stepsByDay = steps,
            weightsByDay = weighings.associate { it.day to it.kilograms },
            plannedExerciseIds = activePlan.map { it.exerciseId }.toSet(),
        )
        // A changed record invalidates any earlier AI answer on screen.
        _aiAdvice.value = null
        _source.value = AdviceSource.ON_DEVICE
    }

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
        refreshSignals()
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
            AdvisorViewModel(it.settingsRepository, it.planRepository, it.weightRepository, it.historyRepository, it.walkRepository, it.aiAdvisorRepository)
        }
    }
}
