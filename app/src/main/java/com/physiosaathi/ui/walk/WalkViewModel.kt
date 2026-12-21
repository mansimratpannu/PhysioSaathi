package com.physiosaathi.ui.walk

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.StepTally
import com.physiosaathi.domain.WalkResult
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walking
import com.physiosaathi.location.RideService
import com.physiosaathi.location.RideTracker
import com.physiosaathi.steps.DailyStepRecorder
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
    /** What the person chose to record. Decides whether steps and distance mean anything. */
    val activity: ActivityType = ActivityType.WALK,
    /** What the rider typed in, so the field can show it back to them. */
    val enteredMetres: Int? = null,
    /** True while the satellites are being listened to for this recording. */
    val gpsMeasuring: Boolean = false,
    /** True once a usable fix has arrived, so the screen stops saying it is searching. */
    val gpsHasFix: Boolean = false,
    /** Steps the phone counted today on its own, recorded activities included. */
    val stepsToday: Int = 0,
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
    private val dailySteps: DailyStepRecorder,
    private val rides: RideTracker,
    private val appContext: Context,
) : ViewModel() {

    private val day = todayEpochDay()
    private val tally = StepTally()

    private val state = MutableStateFlow(WalkState.IDLE)
    private val availability = MutableStateFlow(sensor.availability())
    private val steps = MutableStateFlow(0)
    private val activity = MutableStateFlow(ActivityType.WALK)

    /**
     * How far the rider says they went, in metres. Null until they say.
     *
     * Kept apart from the step count on purpose: one is a measurement the phone made and the
     * other is a figure a person typed, and the screen says which is which.
     */
    private val enteredMetres = MutableStateFlow<Int?>(null)
    private val elapsedMs = MutableStateFlow(0L)
    private val saved = MutableStateFlow(false)

    /** Measured with the clock that does not jump when the time zone or the clock changes. */
    private var startedElapsedRealtime = 0L
    private var startedWallClock = 0L
    private var sensorJob: Job? = null
    private var tickJob: Job? = null

    val ui: StateFlow<WalkUiState> = combine(
        combine(state, availability, saved, activity) { s, a, saved, act -> Quad(s, a, saved, act) },
        combine(
            steps, elapsedMs, enteredMetres, rides.metres, rides.hasFix,
        ) { steps, ms, entered, gpsMetres, hasFix -> Live(steps, ms, entered, gpsMetres, hasFix) },
        settings.settings,
        walks.observeDay(day),
        dailySteps.observe(day),
    ) { (state, availability, saved, activity), live, settings, todayWalks, stepsToday ->
        val (steps, ms, entered, gpsMetres, hasFix) = live
        // A measurement beats both of the alternatives. Where the satellites are working, the
        // distance is theirs; where they are not, a step activity still has its steps and a
        // ride still has whatever the rider typed, exactly as before.
        val measured = WalkDecisions.measuredMetres(hasFix, gpsMetres)
        val live = if (state == WalkState.IDLE) {
            null
        } else {
            Walking.summarise(
                steps = steps,
                durationMs = ms,
                heightCm = settings.profile.heightCm,
                weightKg = settings.profile.weightKg,
                measuredStrideCm = settings.strideCm,
                activity = activity,
                enteredMetres = measured ?: entered,
                measuredMetres = measured,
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
            activity = activity,
            stepsToday = stepsToday,
            enteredMetres = entered,
            gpsMeasuring = state == WalkState.TRACKING && rides.hasPermission() && rides.isAvailable(),
            gpsHasFix = hasFix,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WalkUiState())

    /** Re-checked every time the screen comes back, because the patient may have just allowed it. */
    fun refreshAvailability() {
        availability.value = sensor.availability()
    }

    /** Pick what is about to be recorded. Only allowed before it starts. */
    fun setActivity(type: ActivityType) {
        if (state.value != WalkState.TRACKING) {
            activity.value = type
            // A distance typed for a ride must not follow them to a walk, where the steps
            // decide it. Clearing is the only safe thing to do with it.
            enteredMetres.value = null
        }
    }

    /** The distance the rider gives, in kilometres. Blank or nonsense clears it. */
    fun setEnteredKilometres(text: String) {
        enteredMetres.value = WalkDecisions.enteredMetres(text)
    }

    fun start() {
        if (state.value == WalkState.TRACKING) return
        // Cycling and swimming have no steps to count, so the sensor is not needed and its
        // absence must not stop the recording: the clock is the measurement for those.
        if (!WalkDecisions.canStart(activity.value, sensor.availability())) {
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

        // Satellites for anything that covers ground. Without permission this does nothing at
        // all, and the recording carries on with steps or a typed distance as before.
        if (activity.value.hasDistance && rides.hasPermission()) {
            RideService.start(appContext)
        }

        if (activity.value.countsSteps) {
            sensorJob = viewModelScope.launch {
                sensor.totals().collect { raw -> steps.value = tally.update(raw) }
            }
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
        RideService.stop(appContext)
        sensorJob = null
        tickJob = null
        // Read the total before the service is told to stop, or the figure that gets saved is
        // whatever happened to be there after it reset.
        val satelliteMetres = if (rides.measuring.value) rides.finalMetres() else 0
        RideService.stop(appContext)
        elapsedMs.value = SystemClock.elapsedRealtime() - startedElapsedRealtime
        state.value = WalkState.FINISHED

        val walkedSteps = steps.value
        val duration = elapsedMs.value
        val type = activity.value
        // A tap on Start and then Stop is not an activity. Steps are the test where there are
        // steps; for a bicycle, the only thing that happened is the time.
        val worthKeeping = WalkDecisions.worthKeeping(type, walkedSteps, duration, satelliteMetres)
        if (!worthKeeping) return

        viewModelScope.launch {
            val s = settings.settings.first()
            val result = Walking.summarise(
                steps = walkedSteps,
                durationMs = duration,
                heightCm = s.profile.heightCm,
                weightKg = s.profile.weightKg,
                measuredStrideCm = s.strideCm,
                activity = type,
                enteredMetres = satelliteMetres.takeIf { it > 0 } ?: enteredMetres.value,
                measuredMetres = satelliteMetres.takeIf { it > 0 },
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
        enteredMetres.value = null
        RideService.stop(appContext)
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
        const val MIN_SAVEABLE_STEPS = WalkDecisions.MIN_SAVEABLE_STEPS

        /** For an activity with no steps, a minute is the shortest thing worth recording. */
        const val MIN_SAVEABLE_MS = WalkDecisions.MIN_SAVEABLE_MS

        val Factory = physioViewModelFactory {
            WalkViewModel(
                it.stepSensor, it.walkRepository, it.settingsRepository, it.dailySteps,
                it.rideTracker, it.appContext,
            )
        }
    }
}

/** combine() has no four-value tuple of its own. */
private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/** The figures that change second by second during a recording. */
private data class Live(
    val steps: Int,
    val elapsedMs: Long,
    val enteredMetres: Int?,
    val gpsMetres: Int,
    val hasFix: Boolean,
)


/**
 * The walk screen's decisions that need no sensor, clock or satellites, kept apart
 * from the ViewModel so they can be unit-tested: what a typed distance means, when
 * a recording may start, which distance wins, and whether a finished recording is
 * worth keeping in the history.
 */
object WalkDecisions {

    /** Fewer steps than this and there is nothing worth keeping in the history. */
    const val MIN_SAVEABLE_STEPS = 10

    /** For an activity with no steps, a minute is the shortest thing worth recording. */
    const val MIN_SAVEABLE_MS = 60_000L

    /** The longest ride the app will accept as typed rather than mistyped. */
    const val MAX_ENTERED_KM = 500f

    /**
     * The distance the rider gives, in kilometres, as metres. A comma decimal
     * separator is accepted (many keyboards offer it); blank, nonsense, zero,
     * negative and implausibly long rides clear it rather than being saved.
     */
    fun enteredMetres(text: String): Int? {
        val km = text.replace(',', '.').trim().toFloatOrNull()
        return if (km == null || km <= 0f || km > MAX_ENTERED_KM) null else (km * 1000).toInt()
    }

    /**
     * Whether a recording may start. Cycling has no steps to count, so the sensor
     * is not needed and its absence must not stop the recording: the clock is the
     * measurement for those.
     */
    fun canStart(activity: ActivityType, availability: StepSensor.Availability): Boolean =
        !activity.countsSteps || availability == StepSensor.Availability.READY

    /**
     * The satellite distance, when there is one worth trusting. A measurement beats
     * both alternatives (steps, a typed distance); no fix, or a fix that has not
     * moved yet, is not a measurement.
     */
    fun measuredMetres(hasFix: Boolean, gpsMetres: Int): Int? =
        if (hasFix && gpsMetres > 0) gpsMetres else null

    /**
     * Whether a finished recording is kept. A tap on Start and then Stop is not an
     * activity: steps are the test where there are steps, time where there are not,
     * and a satellite-measured distance is proof something happened either way.
     */
    fun worthKeeping(
        activity: ActivityType,
        steps: Int,
        durationMs: Long,
        satelliteMetres: Int,
    ): Boolean = when {
        satelliteMetres > 0 -> true
        activity.countsSteps -> steps >= MIN_SAVEABLE_STEPS
        else -> durationMs >= MIN_SAVEABLE_MS
    }
}
