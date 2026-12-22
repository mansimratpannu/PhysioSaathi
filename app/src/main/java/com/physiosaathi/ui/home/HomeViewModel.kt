package com.physiosaathi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.Accuracy
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Exercising
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Affirmations
import com.physiosaathi.domain.Walking
import com.physiosaathi.domain.BarBadges
import com.physiosaathi.domain.Level
import com.physiosaathi.engine.Exercises
import com.physiosaathi.steps.DailyStepRecorder
import com.physiosaathi.ui.history.observeAwards
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.VisitStatus
import com.physiosaathi.util.todayEpochDay
import com.physiosaathi.util.todayFlow
import com.physiosaathi.util.visitStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class HomeUiState(
    val loading: Boolean = true,
    val patientName: String = "",
    val visit: VisitStatus = VisitStatus.NotSet,
    /**
     * The appointment itself, for printing the date. Null until the patient enters one, and
     * the header simply has nothing on its right-hand side in that case.
     */
    val nextVisit: LocalDate? = null,
    val streakDays: Int = 0,
    val exercises: List<ExerciseProgress> = emptyList(),
    val doses: List<DoseSlot> = emptyList(),
    val allDone: Boolean = false,
    val walkToday: WalkTotals = WalkTotals.NONE,
    /** Everything the phone counted today, recorded activities and ordinary walking alike. */
    val stepsToday: Int = 0,
    val stepGoal: Int = Walking.DEFAULT_STEP_GOAL,
    /**
     * Energy used today across everything recorded, or null when it cannot be worked out.
     *
     * Null means no body weight has been given: every calorie figure in the app comes from a
     * MET value times weight times time, so without a weight there is no number to show. The
     * tile prints a dash in that case instead of guessing an average body.
     */
    val caloriesToday: Int? = null,
    /** The last fortnight of daily step counts, oldest first, for the little chart. */
    val recentSteps: List<Int> = emptyList(),
    /** The last seven days ending today, oldest first, for the streak row. */
    val week: List<DayStatus> = emptyList(),
    /** Share of camera-watched reps done without a form warning. Null = never measured. */
    val accuracy: Int? = null,
    /**
     * How many awards have been earned, counted the same way as on the progress screens, so
     * the badge in the bar and the level card there always agree.
     */
    val awardsEarned: Int = 0,
) {
    /** The level shown beside the bell. Everybody starts on the first one, never on none. */
    val level: Level get() = BarBadges.level(awardsEarned)

    val hasPlan get() = exercises.isNotEmpty() || doses.isNotEmpty()

    /** The next exercise to do today, or null when there is nothing left (or no plan). */
    val nextExercise get() = exercises.firstOrNull { !it.finished }

    /** How many of today's planned things are finished, and how many there were. */
    val doneToday get() = exercises.count { it.finished } + doses.count { it.taken }
    val plannedToday get() = exercises.size + doses.size

    /** How much of today's plan is finished, as a percentage. 100 when nothing was planned. */
    val donePercent: Int
        get() = if (plannedToday == 0) 100 else (doneToday * 100) / plannedToday

    /** The line across the top, chosen from what has actually happened today. */
    val affirmation
        get() = Affirmations.forToday(
            done = doneToday,
            planned = plannedToday,
            steps = stepsToday,
            stepGoal = stepGoal,
            streakDays = streakDays,
        )
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
    private val walks: WalkRepository,
    private val dailySteps: DailyStepRecorder,
) : ViewModel() {

    /**
     * The last fortnight of steps, filled in for days the phone recorded nothing.
     *
     * A missing day is a real zero in the chart rather than a gap: the bars are dated, and
     * silently closing up a gap would move every other bar to a day it does not belong to.
     */
    private fun recentSteps(today: Long) = dailySteps.observeBetween(today - CHART_DAYS + 1, today)
        .map { rows ->
            val byDay = rows.associate { it.day to it.steps }
            ((today - CHART_DAYS + 1)..today).map { byDay[it] ?: 0 }
        }

    /** How many awards are earned, for the level badge in the bar. */
    private fun awardsEarned(today: Long) = observeAwards(history, walks, settings, today)
        .map { it.earned.size }

    /**
     * Everything Home shows, for today -- and for tomorrow when midnight passes, so an
     * app left open overnight does not keep showing yesterday's plan and streak.
     */
    val state: StateFlow<HomeUiState> = todayFlow().flatMapLatest { today ->
        combine(
        settings.settings,
        history.observeDay(today),
        history.observeStreak(today),
        walks.observeDayTotals(today),
        dailySteps.observe(today),
        recentSteps(today),
        history.observeStatuses(today - 6, today),
        history.observeSessions(today - Accuracy.WINDOW_DAYS + 1, today),
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val s = values[0] as com.physiosaathi.data.settings.UserSettings
        @Suppress("UNCHECKED_CAST")
        val day = values[1] as com.physiosaathi.data.DayDetails
        val streak = values[2] as Int
        @Suppress("UNCHECKED_CAST")
        val walked = values[3] as com.physiosaathi.domain.WalkTotals
        val stepsToday = values[4] as Int
        @Suppress("UNCHECKED_CAST")
        val recent = values[5] as List<Int>
        @Suppress("UNCHECKED_CAST")
        val statuses = values[6] as Map<Long, DayStatus>
        @Suppress("UNCHECKED_CAST")
        val sessions = values[7] as List<com.physiosaathi.data.db.SessionEntity>
        HomeUiState(
            loading = false,
            patientName = s.patientName,
            visit = visitStatus(LocalDate.ofEpochDay(today), s.nextVisit),
            nextVisit = s.nextVisit,
            streakDays = streak,
            week = ((today - 6)..today).map { statuses[it] ?: DayStatus(it, 0, 0) },
            accuracy = Accuracy.percent(sessions),
            exercises = day.exercises,
            doses = day.doses,
            allDone = day.status.kind == DayKind.COMPLETE,
            walkToday = walked,
            stepGoal = s.stepGoal,
            stepsToday = stepsToday,
            caloriesToday = caloriesToday(sessions, walked, stepsToday, s.profile, today, s.strideCm),
            recentSteps = recent,
        )
        }.combine(awardsEarned(today)) { home, awards -> home.copy(awardsEarned = awards) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** Tap on a medicine on the Home screen: taken ↔ not taken. */
    fun toggleDose(slot: DoseSlot) = viewModelScope.launch {
        history.setDoseTaken(slot.medicine.id, todayEpochDay(), slot.timeOfDay, !slot.taken, System.currentTimeMillis())
    }

    companion object {
        /** How many days of steps the little chart shows. A fortnight fits across a phone. */
        const val CHART_DAYS = 14L

        val Factory = physioViewModelFactory {
            HomeViewModel(it.settingsRepository, it.historyRepository, it.walkRepository, it.dailySteps)
        }
    }
}

/**
 * Today's calories: the recorded walks plus the watched exercise sessions.
 *
 * [sessions] arrives as a wider window than today (the accuracy figure needs several weeks of
 * it), so it is filtered here rather than fetched twice.
 *
 * Returns null without a body weight, and only then. A day with a weight but no activity is a
 * real zero and says so.
 */
private fun caloriesToday(
    sessions: List<com.physiosaathi.data.db.SessionEntity>,
    walked: WalkTotals,
    stepsToday: Int,
    profile: com.physiosaathi.domain.PatientProfile,
    today: Long,
    measuredStrideCm: Float?,
): Int? {
    // The same floor Walking.kilocalories enforces, not merely "above zero". Below it
    // that function answers null, both walking parts fall to 0 through their `?: 0`,
    // and the tile would show exercise calories alone as though it were the whole day:
    // a wrong total read as a right one. A mistyped 7 for 70 belongs on the "add your
    // weight" path with a missing weight, not on the confident one.
    val weightKg = profile.weightKg
    if (weightKg == null || weightKg < com.physiosaathi.domain.PatientProfile.MIN_WEIGHT_KG) {
        return null
    }

    // [sessions] arrives as a wider window than today -- the accuracy figure needs several
    // weeks of it -- so it is filtered here rather than fetched a second time.
    val fromExercise = sessions
        .filter { it.day == today }
        .sumOf { session ->
            val effort = Exercises.byId(session.exerciseId)?.effort ?: return@sumOf 0
            Exercising.kilocalories(effort, weightKg, session.durationMs)
        }

    // Walking is counted in two parts on purpose. A recorded walk has a real distance and a
    // real duration, so it gets the proper figure. Everything else the phone counted today --
    // the steps around a house, to a shop, between rooms -- has no duration at all, and is
    // estimated at an everyday pace instead.
    //
    // The subtraction is what keeps a recorded walk from being counted twice: its steps are
    // already inside the day's total, because the counter does not know or care that a walk
    // was being recorded while they were taken.
    val ambientSteps = (stepsToday - walked.steps).coerceAtLeast(0)
    val fromAmbient =
        Walking.kilocaloriesFromSteps(ambientSteps, weightKg, profile.heightCm, measuredStrideCm)

    return fromExercise + (walked.kilocalories ?: 0) + fromAmbient
}
