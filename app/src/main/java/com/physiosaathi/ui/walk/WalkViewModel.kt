package com.physiosaathi.ui.walk

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.StepTally
import com.physiosaathi.domain.WalkResult
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walking
import com.physiosaathi.steps.StepSensor
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the walk screen is doing. */
enum class WalkState { IDLE, TRACKING, FINISHED }

data class WalkUiState(
    val state: WalkState = WalkState.IDLE,
    val availability: StepSensor.Availability = StepSensor.Availability.READY,
    /** The walk in progress, or the one just finished. */
    val result: WalkResult? = null,
    val stepGoal: Int = Walking.DEFAULT_STEP_GOAL,
    val today: WalkTotals = WalkTotals.NONE,
    val todayWalks: List<WalkEntity> = emptyList(),
    val saved: Boolean = false,
)

/**
 * Drives one walk: starts the pedometer, keeps the figures up to date while the patient walks,
 * and saves the result when they stop.
 *
 * The walk lives in the ViewModel rather than in the screen so that turning the phone, or the
 * screen going dark, does not lose a walk in progress.
 */
class WalkViewModel(
    private val sensor: StepSensor,
    private val walks: WalkRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val day = todayEpochDay()
    private val tally = StepTally()

    private val state = MutableStateFlow(WalkState.IDLE)
    private val availability = MutableStateFlow(sensor.availability())
    private val steps = MutableStateFlow(0)
    private val elapsedMs = MutableStateFlow(0L)
    private val saved = MutableStateFlow(false)

    /** Measured with the clock that does not jump when the time zone or the clock changes. */
    private var startedElapsedRealtime = 0L
    private var startedWallClock = 0L
    private var sensorJob: Job? = null
    private var tickJob: Job? = null

    val ui: StateFlow<WalkUiState> = combine(
        combine(state, availability, saved) { s, a, saved -> Triple(s, a, saved) },
        combine(steps, elapsedMs) { steps, ms -> steps to ms },
        settings.settings,
        walks.observeDay(day),
    ) { (state, availability, saved), (steps, ms), settings, todayWalks ->
        val live = if (state == WalkState.IDLE) {
            null
        } else {
            Walking.summarise(
                steps = steps,
                durationMs = ms,
                heightCm = settings.profile.heightCm,
                weightKg = settings.profile.weightKg,
                measuredStrideCm = settings.strideCm,
            )
        }
        WalkUiState(
            state = state,
            availability = availability,
            result = live,
            stepGoal = settings.stepGoal,
            today = com.physiosaathi.domain.Walks.total(todayWalks),
            todayWalks = todayWalks,
            saved = saved,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WalkUiState())

    /** Re-checked every time the screen comes back, because the patient may have just allowed it. */
    fun refreshAvailability() {
        availability.value = sensor.availability()
    }

    fun start() {
        if (state.value == WalkState.TRACKING) return
        if (sensor.availability() != StepSensor.Availability.READY) {
            refreshAvailability()
            return
        }
        tally.reset()
        steps.value = 0
        elapsedMs.value = 0L
        saved.value = false
        startedElapsedRealtime = SystemClock.elapsedRealtime()
        startedWallClock = System.currentTimeMillis()
        state.value = WalkState.TRACKING

        sensorJob = viewModelScope.launch {
            sensor.totals().collect { raw -> steps.value = tally.update(raw) }
        }
        // The clock has to move even while the patient stands still, or a rest would look like
        // the walk had paused.
        tickJob = viewModelScope.launch {
            while (isActive) {
                elapsedMs.value = SystemClock.elapsedRealtime() - startedElapsedRealtime
                delay(TICK_MS)
            }
        }
    }

    /** Stops the walk and keeps it, unless nothing happened. */
    fun stop() {
        if (state.value != WalkState.TRACKING) return
        sensorJob?.cancel()
        tickJob?.cancel()
        sensorJob = null
        tickJob = null
        elapsedMs.value = SystemClock.elapsedRealtime() - startedElapsedRealtime
        state.value = WalkState.FINISHED

        val walkedSteps = steps.value
        val duration = elapsedMs.value
        if (walkedSteps < MIN_SAVEABLE_STEPS) return   // a tap on Start and then Stop is not a walk

        viewModelScope.launch {
            val s = settings.settings.first()
            val result = Walking.summarise(
                steps = walkedSteps,
                durationMs = duration,
                heightCm = s.profile.heightCm,
                weightKg = s.profile.weightKg,
                measuredStrideCm = s.strideCm,
            )
            walks.save(result, day, startedWallClock)
            saved.value = true
        }
    }

    /** Back to the big Start button, ready for another walk. */
    fun reset() {
        state.value = WalkState.IDLE
        steps.value = 0
        elapsedMs.value = 0L
        saved.value = false
        tally.reset()
    }

    fun deleteWalk(id: Long) = viewModelScope.launch { walks.delete(id) }

    override fun onCleared() {
        sensorJob?.cancel()
        tickJob?.cancel()
    }

    companion object {
        private const val TICK_MS = 1_000L

        /** Fewer than this and there is nothing worth keeping in the history. */
        const val MIN_SAVEABLE_STEPS = 10

        val Factory = physioViewModelFactory {
            WalkViewModel(it.stepSensor, it.walkRepository, it.settingsRepository)
        }
    }
}
