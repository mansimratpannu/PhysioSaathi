package com.physiosaathi.ui.session

import android.os.SystemClock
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
import com.physiosaathi.engine.EngineSummary
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.ExerciseEngine
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.FormCheck
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.navigation.Routes
import kotlinx.coroutines.Dispatchers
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

/** The three parts of a session screen. */
enum class SessionPhase { INSTRUCTIONS, ACTIVE, SUMMARY }

/** Everything the session screen shows (except the skeleton, see [SessionViewModel.pose]). */
data class SessionUiState(
    val phase: SessionPhase = SessionPhase.INSTRUCTIONS,
    val reps: Int = 0,
    val repsWithWarning: Int = 0,
    val bodyVisible: Boolean = false,
    val activeWarning: FormCheck? = null,
    /** Increases by one every time a rep is completed (the screen uses it for a small vibration). */
    val repEvent: Int = 0,
    val result: SessionResult? = null,
)

/** The outcome of a finished session (also saved to the database). */
data class SessionResult(
    val summary: EngineSummary,
    val targetReps: Int,
    val durationMs: Long,
    val stoppedForPain: Boolean,
)

class SessionViewModel(
    savedState: SavedStateHandle,
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
) : ViewModel() {

    // ----- Arguments from the navigation route -----
    val exercise: ExerciseDefinition =
        Exercises.byId(savedState.get<String>(Routes.ARG_EXERCISE).orEmpty()) ?: Exercises.MINI_SQUAT
    val side: Side = savedState.get<String>(Routes.ARG_SIDE)?.let { runCatching { Side.valueOf(it) }.getOrNull() } ?: Side.EITHER
    val repsPerSet: Int = savedState.get<Int>(Routes.ARG_REPS)?.takeIf { it > 0 } ?: DEFAULT_REPS
    val sets: Int = savedState.get<Int>(Routes.ARG_SETS)?.takeIf { it > 0 } ?: 1
    val targetReps: Int = repsPerSet * sets
    val planItemId: Long = savedState.get<Long>(Routes.ARG_PLAN_ITEM) ?: 0L

    val useFrontCamera: StateFlow<Boolean?> = settings.settings
        .map { it.useFrontCamera }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val _pose = MutableStateFlow<PoseFrame?>(null)
    /** Latest body points, for drawing the skeleton. */
    val pose: StateFlow<PoseFrame?> = _pose.asStateFlow()

    private var engine: ExerciseEngine? = null
    private var startedAt = 0L          // for measuring duration (not affected by clock changes)
    private var startedAtWallClock = 0L // for saving the date and time
    private val lock = Any()   // the engine is used from the camera thread and the main thread

    /** "Start" pressed on the instructions page. */
    fun start() {
        synchronized(lock) { engine = ExerciseEngine(exercise, side) }
        startedAt = SystemClock.elapsedRealtime()
        startedAtWallClock = System.currentTimeMillis()
        _state.value = SessionUiState(phase = SessionPhase.ACTIVE)
    }

    /** Called for every analysed camera frame (on a background thread). */
    fun onPose(frame: PoseFrame?) {
        _pose.value = frame
        val update = synchronized(lock) { engine?.process(frame) } ?: return
        _state.update { s ->
            if (s.phase != SessionPhase.ACTIVE) return@update s
            s.copy(
                reps = update.reps,
                repsWithWarning = update.repsWithWarning,
                bodyVisible = update.bodyVisible,
                activeWarning = update.activeWarning,
                repEvent = if (update.repJustCompleted) s.repEvent + 1 else s.repEvent,
            )
        }
        if (update.repJustCompleted && update.reps >= targetReps) {
            viewModelScope.launch(Dispatchers.Main) { finish(stoppedForPain = false) }
        }
    }

    /** Ends the session: target reached, "Finish" pressed, Back pressed, or STOP – PAIN pressed. */
    fun finish(stoppedForPain: Boolean) {
        if (_state.value.phase != SessionPhase.ACTIVE) return
        val summary = synchronized(lock) {
            val s = engine?.summary() ?: EngineSummary(0, 0, emptyMap())
            engine = null                         // stop counting immediately
            s
        }
        val result = SessionResult(
            summary = summary,
            targetReps = targetReps,
            durationMs = SystemClock.elapsedRealtime() - startedAt,
            stoppedForPain = stoppedForPain,
        )
        _state.update { it.copy(phase = SessionPhase.SUMMARY, result = result, activeWarning = null) }
        save(result)
    }

    /** Saves the numbers (never any images) to the database. */
    private fun save(result: SessionResult) = viewModelScope.launch {
        try {
            saveToDatabase(result)
        } catch (e: Exception) {
            // Should never happen; the summary is still shown, only the history entry is missing.
            android.util.Log.e("SessionViewModel", "Could not save the session", e)
        }
    }

    private suspend fun saveToDatabase(result: SessionResult) {
        history.saveSession(
            SessionEntity(
                planExerciseId = planItemId.takeIf { it > 0 },
                exerciseId = exercise.id,
                side = side,
                day = Instant.ofEpochMilli(startedAtWallClock).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay(),
                startedAtMillis = startedAtWallClock,
                durationMs = result.durationMs,
                targetReps = result.targetReps,
                reps = result.summary.reps,
                repsWithWarning = result.summary.repsWithWarning,
                warningCounts = result.summary.warningCounts,
                stoppedForPain = result.stoppedForPain,
            ),
        )
    }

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

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as PhysioApp
                SessionViewModel(createSavedStateHandle(), app.container.settingsRepository, app.container.historyRepository)
            }
        }
    }
}
