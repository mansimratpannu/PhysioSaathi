package com.physiosaathi.ui.session

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.physiosaathi.PhysioApp
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.BodySide
import com.physiosaathi.engine.EngineSummary
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.FormCheck
import com.physiosaathi.engine.HoldProgress
import com.physiosaathi.engine.HoldStatus
import com.physiosaathi.engine.MovementEngine
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.Side
import com.physiosaathi.engine.heldFor
import com.physiosaathi.ui.navigation.Routes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * The parts of a session screen, in the order the patient meets them.
 *
 * GET_READY and RESTING are pauses where nothing is counted: the first gives the patient time
 * to walk back from the phone and stand correctly, the second is the rest between sets that a
 * physiotherapy plan asks for.
 */
enum class SessionPhase { INSTRUCTIONS, GET_READY, ACTIVE, RESTING, SUMMARY }

/**
 * How repetitions are counted.
 *
 * CAMERA is the app as designed: the pose engine counts and corrects. TAP is for when the
 * camera cannot be used -- permission refused, poor light, no room to stand back, a lying
 * exercise the camera cannot see. Without it those sessions could not be recorded at all,
 * and a plan a patient cannot record is a plan they stop following. Tap-counted reps carry
 * no form warnings and no angle, and the summary says so rather than claiming a check
 * that never happened.
 */
enum class CountingMode { CAMERA, TAP }

/** Everything the session screen shows (except the skeleton, see [SessionViewModel.pose]). */
data class SessionUiState(
    val phase: SessionPhase = SessionPhase.INSTRUCTIONS,
    val reps: Int = 0,
    val repsWithWarning: Int = 0,
    val bodyVisible: Boolean = false,
    val activeWarning: FormCheck? = null,
    /** The smoothed joint angle right now, in degrees. Null when the body is not visible. */
    val angle: Float? = null,
    /** The side that angle was measured on, so the gauge is drawn on the right limb. */
    val measuredSide: BodySide? = null,
    /** Increases by one every time a rep is completed (the screen uses it for a beep and a buzz). */
    val repEvent: Int = 0,
    /** Seconds still to go on the get-ready or rest countdown. */
    val secondsLeft: Int = 0,
    /** Which set the patient has just finished; shown while they rest. */
    val setJustFinished: Int = 0,
    val result: SessionResult? = null,
    /** Pain the patient reported on the summary screen: 0 none, 1 some, 2 bad. Null until asked. */
    val painLevel: Int? = null,
    /** Time the session has been running, rest included, frozen while [paused]. */
    val elapsedMs: Long = 0L,
    /** Paused by the patient. Nothing is counted and the clock stops. */
    val paused: Boolean = false,
    val countingMode: CountingMode = CountingMode.CAMERA,
    /** How the current hold is going. Null for an exercise that is counted by movement. */
    val hold: HoldProgress? = null,
    /** How far through the movement the body is, 0 to 1. Null when that is not known. */
    val progress: Float? = null,
    /** What to do with a part of the body left out of the movement, or null. */
    @StringRes val missingRes: Int? = null,
) {
    /**
     * Share of counted reps done without a form warning, live.
     *
     * Null until the first rep: a session showing "100%" before anything has happened would
     * be claiming a result it has not measured. Null for a hold too: out of position its timer
     * does not run, so every hold that counts is a good one and the figure would always be 100.
     */
    val accuracy: Int? =
        if (reps <= 0 || countingMode == CountingMode.TAP || hold != null) {
            null
        } else {
            (((reps - repsWithWarning).coerceAtLeast(0)) * 100f / reps).toInt()
        }
}

/** The outcome of a finished session (also saved to the database). */
data class SessionResult(
    val summary: EngineSummary,
    val targetReps: Int,
    val durationMs: Long,
    val stoppedForPain: Boolean,
    val countingMode: CountingMode = CountingMode.CAMERA,
)

class SessionViewModel(
    savedState: SavedStateHandle,
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
) : ViewModel() {

    // ----- Arguments from the navigation route -----
    private val exerciseId: String = savedState.get<String>(Routes.ARG_EXERCISE).orEmpty()

    /** A doctor's own exercise: no camera thresholds exist for it, so it is tap-counted. */
    val customName: String? = com.physiosaathi.domain.CustomExercise.nameOf(exerciseId)
    val isCustom: Boolean get() = customName != null

    /** With the doctor's hold time in it, so that the timer, the ring and the voice all follow it. */
    val exercise: ExerciseDefinition =
        (Exercises.byId(exerciseId) ?: Exercises.MINI_SQUAT)
            .heldFor(savedState.get<Int>(Routes.ARG_HOLD)?.takeIf { it > 0 })
    val side: Side = savedState.get<String>(Routes.ARG_SIDE)?.let { runCatching { Side.valueOf(it) }.getOrNull() } ?: Side.EITHER
    val repsPerSet: Int = savedState.get<Int>(Routes.ARG_REPS)?.takeIf { it > 0 } ?: DEFAULT_REPS
    val sets: Int = savedState.get<Int>(Routes.ARG_SETS)?.takeIf { it > 0 } ?: 1
    val targetReps: Int = repsPerSet * sets
    val planItemId: Long = savedState.get<Long>(Routes.ARG_PLAN_ITEM) ?: 0L

    /** Chosen on the exercise screen before starting: no intermediate intro screen. */
    val startMode: CountingMode =
        if (savedState.get<String>(Routes.ARG_MODE) == "TAP" || isCustom || !exercise.cameraCounted) {
            CountingMode.TAP
        } else CountingMode.CAMERA

    val useFrontCamera: StateFlow<Boolean?> = settings.settings
        .map { it.useFrontCamera }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Whether to beep on each repetition (Settings). */
    val soundOn: StateFlow<Boolean> = settings.settings
        .map { it.soundOn }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Whether to say the count and the corrections out loud (Settings). */
    val voiceOn: StateFlow<Boolean> = settings.settings
        .map { it.voiceOn }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Body weight, for the calorie estimate. Null when the patient has not given one. */
    val weightKg: StateFlow<Float?> = settings.settings
        .map { it.profile.weightKg }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val breathingCues: StateFlow<Boolean> = settings.settings
        .map { it.breathingCues }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val _pose = MutableStateFlow<PoseFrame?>(null)
    /** Latest body points, for drawing the skeleton. */
    val pose: StateFlow<PoseFrame?> = _pose.asStateFlow()

    private var engine: MovementEngine? = null
    private var startedAt = 0L          // for measuring duration (not affected by clock changes)
    private var startedAtWallClock = 0L // for saving the date and time
    private val lock = Any()   // the engine is used from the camera thread and the main thread
    private var countdownJob: Job? = null
    private var clockJob: Job? = null
    /** The timer for one hold when there is no camera to run it. */
    private var holdJob: Job? = null
    /** Time already banked before the current pause, so pausing does not lose it. */
    private var elapsedBeforePause = 0L
    private var runningSince = 0L
    private var saveJob: Job? = null
    private var savedSessionId: Long? = null
    /** Repetitions counted by tapping, in [CountingMode.TAP]. */
    private var manualReps = 0
    /** Camera summary kept if the patient switches to tapping part-way through. */
    private var cameraSummary: EngineSummary? = null

    /**
     * "Start" pressed on the instructions page. Counting does not begin at once: the patient
     * still has to walk back to where the camera can see them, and every step of that walk
     * would otherwise be measured as movement.
     */
    fun start() = start(CountingMode.CAMERA)

    /** "Count by tapping" pressed: same session, no camera. See [CountingMode]. */
    fun startTapCounting() = start(CountingMode.TAP)

    private fun start(mode: CountingMode) {
        synchronized(lock) { engine = if (mode == CountingMode.CAMERA) MovementEngine.of(exercise, side) else null }
        holdJob?.cancel()
        manualReps = 0
        cameraSummary = null
        startedAt = SystemClock.elapsedRealtime()
        startedAtWallClock = System.currentTimeMillis()
        elapsedBeforePause = 0L
        runningSince = startedAt
        startClock()
        _state.value = SessionUiState(
            phase = SessionPhase.GET_READY,
            secondsLeft = GET_READY_SECONDS,
            countingMode = mode,
            hold = noHold(),
        )
        countDown(GET_READY_SECONDS)
    }

    /** The timer at zero, or null when this exercise has no timer. */
    private fun noHold(): HoldProgress? = exercise.hold?.let { HoldProgress() }

    /** Ticks down, then goes back to counting repetitions. */
    private fun countDown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (left in seconds downTo 1) {
                _state.update { it.copy(secondsLeft = left) }
                delay(1000)
            }
            resume()
        }
    }

    /** "Start now" or "Skip rest": stop waiting and begin counting. */
    fun skipCountdown() {
        countdownJob?.cancel()
        resume()
    }

    private fun resume() = _state.update { s ->
        if (s.phase == SessionPhase.GET_READY || s.phase == SessionPhase.RESTING) {
            s.copy(phase = SessionPhase.ACTIVE, secondsLeft = 0)
        } else {
            s
        }
    }

    /** A set is finished and more remain: rest before the next one. */
    private fun startRest(setsDone: Int) {
        if (_state.value.phase != SessionPhase.ACTIVE) return
        _state.update {
            it.copy(
                phase = SessionPhase.RESTING,
                setJustFinished = setsDone,
                secondsLeft = REST_SECONDS,
                activeWarning = null,
                hold = noHold(),
            )
        }
        countDown(REST_SECONDS)
    }

    /** Called for every analysed camera frame (on a background thread). */
    /**
     * Starts the clock that drives the time on screen.
     *
     * The elapsed time is worked out from [SystemClock.elapsedRealtime] each tick rather
     * than counted up a second at a time, so a tick the system delays or drops does not
     * leave the clock permanently behind the real duration saved with the session.
     */
    private fun startClock() {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            while (true) {
                _state.update { s ->
                    if (s.paused) s else s.copy(elapsedMs = elapsedBeforePause + (SystemClock.elapsedRealtime() - runningSince))
                }
                delay(CLOCK_TICK_MS)
            }
        }
    }

    /**
     * Pauses or resumes.
     *
     * While paused no frame reaches the rep counter and the clock stands still, so a patient
     * who stops to answer the door does not come back to reps they did not do, or to minutes
     * they did not exercise. The camera keeps running: turning it off would make resuming
     * wait for it to warm up again. A hold that was running starts again from zero: it was
     * not held.
     */
    fun togglePause() {
        holdJob?.cancel()
        _state.update { s ->
            if (s.paused) {
                runningSince = SystemClock.elapsedRealtime()
                s.copy(paused = false)
            } else {
                elapsedBeforePause += SystemClock.elapsedRealtime() - runningSince
                s.copy(paused = true, elapsedMs = elapsedBeforePause, activeWarning = null, hold = noHold())
            }
        }
    }

    /**
     * One repetition, counted by the patient's own tap.
     *
     * Set boundaries and finishing behave exactly as camera-counted reps do, so rest,
     * voice counting, beeps and the summary need no second path.
     */
    fun tapRep() {
        val s = _state.value
        if (s.countingMode != CountingMode.TAP || s.phase != SessionPhase.ACTIVE || s.paused) return
        if (s.hold != null) return      // a hold is counted by its timer, see [startHoldTimer]
        countManualRep()
    }

    private fun countManualRep() {
        manualReps += 1
        val done = manualReps
        _state.update { it.copy(reps = done, repEvent = it.repEvent + 1) }
        when {
            done >= targetReps -> finish(stoppedForPain = false)
            done % repsPerSet == 0 -> startRest(done / repsPerSet)
        }
    }

    /**
     * "Start timer" pressed, for a hold without the camera: the patient gets into position and
     * says so, and the app times it. Counts the hold by itself when the time is up.
     */
    fun startHoldTimer() {
        val s = _state.value
        val seconds = exercise.hold?.seconds ?: return
        if (s.countingMode != CountingMode.TAP || s.phase != SessionPhase.ACTIVE || s.paused) return
        if (s.hold == null || s.hold.status == HoldStatus.HOLDING) return
        holdJob = viewModelScope.launch {
            for (second in 0 until seconds) {
                _state.update { it.copy(hold = HoldProgress(second * 1000L, HoldStatus.HOLDING)) }
                delay(1000)
            }
            _state.update { it.copy(hold = HoldProgress(seconds * 1000L, HoldStatus.DONE)) }
            countManualRep()
        }
    }

    /** They came out of position early: that hold does not count. */
    fun stopHoldTimer() {
        if (_state.value.countingMode != CountingMode.TAP) return
        holdJob?.cancel()
        _state.update { it.copy(hold = noHold()) }
    }

    /** Undo a tap counted by mistake. Never below zero, and never while resting. */
    fun undoTapRep() {
        val s = _state.value
        if (s.countingMode != CountingMode.TAP || s.phase != SessionPhase.ACTIVE || s.paused) return
        if (manualReps <= 0) return
        manualReps -= 1
        _state.update { it.copy(reps = manualReps) }
    }

    /**
     * Camera refused or unusable mid-session: keep the reps already counted and count
     * the rest by tapping, rather than losing the session.
     */
    fun switchToTapCounting() {
        manualReps = _state.value.reps
        synchronized(lock) {
            cameraSummary = engine?.summary()
            engine = null
        }
        _state.update {
            it.copy(
                countingMode = CountingMode.TAP,
                activeWarning = null,
                angle = null,
                bodyVisible = false,
                hold = noHold(),
                progress = null,
                missingRes = null,
            )
        }
    }

    fun onPose(frame: PoseFrame?) {
        if (_state.value.countingMode == CountingMode.TAP) return
        _pose.value = frame
        // Paused: the skeleton still draws, so the patient can line themselves back up,
        // but nothing is counted and no correction is raised.
        if (_state.value.paused) return
        // While getting ready or resting the patient is walking about: count none of it.
        if (_state.value.phase != SessionPhase.ACTIVE) return
        val update = synchronized(lock) { engine?.process(frame, SystemClock.elapsedRealtime()) } ?: return
        _state.update { s ->
            if (s.phase != SessionPhase.ACTIVE || s.paused) return@update s
            s.copy(
                reps = update.reps,
                repsWithWarning = update.repsWithWarning,
                bodyVisible = update.bodyVisible,
                activeWarning = update.activeWarning,
                angle = update.primaryAngle,
                measuredSide = update.measuredSide,
                hold = update.hold,
                progress = update.progress,
                missingRes = update.missingRes,
                repEvent = if (update.repJustCompleted) s.repEvent + 1 else s.repEvent,
            )
        }
        if (!update.repJustCompleted) return
        val done = update.reps
        when {
            done >= targetReps -> viewModelScope.launch(Dispatchers.Main) { finish(stoppedForPain = false) }
            done % repsPerSet == 0 -> viewModelScope.launch(Dispatchers.Main) { startRest(done / repsPerSet) }
        }
    }

    /** Ends the session: target reached, "Finish" pressed, Back pressed, or STOP – PAIN pressed. */
    fun finish(stoppedForPain: Boolean) {
        clockJob?.cancel()
        val phase = _state.value.phase
        if (phase != SessionPhase.ACTIVE && phase != SessionPhase.RESTING && phase != SessionPhase.GET_READY) return
        countdownJob?.cancel()
        holdJob?.cancel()
        val mode = _state.value.countingMode
        val summary = if (mode == CountingMode.TAP) {
            // No warnings and no angle: the camera never saw these reps, and the record
            // must not claim a form check that did not happen.
            EngineSummary(
                reps = manualReps,
                repsWithWarning = cameraSummary?.repsWithWarning ?: 0,
                warningCounts = cameraSummary?.warningCounts ?: emptyMap(),
                bestAngle = cameraSummary?.bestAngle,
            )
        } else {
            synchronized(lock) {
                val s = engine?.summary() ?: EngineSummary(0, 0, emptyMap())
                engine = null                         // stop counting immediately
                s
            }
        }
        val result = SessionResult(
            summary = summary,
            targetReps = targetReps,
            durationMs = exercisedMs(),
            stoppedForPain = stoppedForPain,
            countingMode = mode,
        )
        _state.update { it.copy(phase = SessionPhase.SUMMARY, result = result, activeWarning = null) }
        save(result)
    }

    /**
     * How long the session ran, paused time left out: the same figure as the clock on screen.
     *
     * Saved with the session, so it is what the history and the doctor's report show. A patient
     * who paused for ten minutes to answer the door did not exercise for those ten minutes.
     */
    private fun exercisedMs(): Long =
        elapsedBeforePause + if (_state.value.paused) 0L else SystemClock.elapsedRealtime() - runningSince

    /** Saves the numbers (never any images) to the database. */
    private fun save(result: SessionResult) {
        saveJob = viewModelScope.launch {
            try {
                savedSessionId = saveToDatabase(result)
            } catch (e: Exception) {
                // Should never happen; the summary is still shown, only the history entry is missing.
                android.util.Log.e("SessionViewModel", "Could not save the session", e)
            }
        }
    }

    /**
     * The patient answered the pain question on the summary screen.
     *
     * Pain is the main safety signal in physiotherapy and the commonest reason a plan is
     * changed, so it goes in the report beside the repetitions. The row is already saved by
     * the time the question is answered, so this waits for that and then fills the column in.
     */
    /** [score] is 0-10. Stored as the score, with the old level derived from it. */
    fun setPainLevel(score: Int) = viewModelScope.launch {
        _state.update { it.copy(painLevel = score) }
        saveJob?.join()
        val id = savedSessionId ?: return@launch
        try {
            history.setSessionPainScore(id, score)
        } catch (e: Exception) {
            android.util.Log.e("SessionViewModel", "Could not save the pain level", e)
        }
    }

    private suspend fun saveToDatabase(result: SessionResult): Long =
        history.saveSession(
            SessionEntity(
                planExerciseId = planItemId.takeIf { it > 0 },
                exerciseId = exerciseId.ifBlank { exercise.id },
                side = side,
                day = Instant.ofEpochMilli(startedAtWallClock).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay(),
                startedAtMillis = startedAtWallClock,
                durationMs = result.durationMs,
                targetReps = result.targetReps,
                reps = result.summary.reps,
                repsWithWarning = result.summary.repsWithWarning,
                warningCounts = result.summary.warningCounts,
                stoppedForPain = result.stoppedForPain,
                bestAngle = result.summary.bestAngle,
            ),
        )

    /** Current set number (1-based) and reps done inside that set, for the "Set 2 of 3 · 7 / 10" display. */
    fun setProgress(totalReps: Int): Pair<Int, Int> {
        if (totalReps >= targetReps) return sets to repsPerSet
        return (totalReps / repsPerSet + 1) to (totalReps % repsPerSet)
    }

    fun switchCamera() = viewModelScope.launch {
        settings.setUseFrontCamera(!settings.settings.first().useFrontCamera)
    }

    companion object {
        const val DEFAULT_REPS = 10

        /** Time to walk back from the phone and stand correctly before anything is counted. */
        const val GET_READY_SECONDS = 5

        /** How often the time on screen is refreshed. Twice a second: the seconds never stick. */
        const val CLOCK_TICK_MS = 500L

        /** Rest between sets. Physiotherapy plans usually ask for roughly this much. */
        const val REST_SECONDS = 45

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as PhysioApp
                SessionViewModel(createSavedStateHandle(), app.container.settingsRepository, app.container.historyRepository)
            }
        }
    }
}
