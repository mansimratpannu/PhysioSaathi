package com.physiosaathi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Affirmations
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.domain.BarBadges
import com.physiosaathi.domain.Level
import com.physiosaathi.steps.DailyStepRecorder
import com.physiosaathi.sync.storedDoctorPlan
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
    /** Only for the line across the top; the figures themselves are on Progress. */
    val stepsToday: Int = 0,
    /** The last seven days ending today, oldest first, for the streak row. */
    val week: List<DayStatus> = emptyList(),
    /** A doctor has sent a plan, even one with nothing to do in it today. */
    val hasDoctorPlan: Boolean = false,
    /** For a doctor to add this patient by, while there is no plan. */
    val shareId: String? = null,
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
        dailySteps.observe(today),
        history.observeStatuses(today - 6, today),
        settings.storedDoctorPlan,
        settings.shareId,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val s = values[0] as com.physiosaathi.data.settings.UserSettings
        @Suppress("UNCHECKED_CAST")
        val day = values[1] as com.physiosaathi.data.DayDetails
        val streak = values[2] as Int
        val stepsToday = values[3] as Int
        @Suppress("UNCHECKED_CAST")
        val statuses = values[4] as Map<Long, DayStatus>
        val doctorPlan = values[5] as StoredPlan?
        val shareId = values[6] as String?
        HomeUiState(
            loading = false,
            patientName = s.patientName,
            visit = visitStatus(LocalDate.ofEpochDay(today), s.nextVisit),
            nextVisit = s.nextVisit,
            streakDays = streak,
            week = ((today - 6)..today).map { statuses[it] ?: DayStatus(it, 0, 0) },
            hasDoctorPlan = doctorPlan != null,
            shareId = shareId,
            exercises = day.exercises,
            doses = day.doses,
            allDone = day.status.kind == DayKind.COMPLETE,
            stepsToday = stepsToday,
        )
        }.combine(awardsEarned(today)) { home, awards -> home.copy(awardsEarned = awards) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** Tap on a medicine on the Home screen: taken ↔ not taken. */
    fun toggleDose(slot: DoseSlot) = viewModelScope.launch {
        history.setDoseTaken(slot.medicine.id, todayEpochDay(), slot.timeOfDay, !slot.taken, System.currentTimeMillis())
    }

    companion object {
        val Factory = physioViewModelFactory {
            HomeViewModel(it.settingsRepository, it.historyRepository, it.walkRepository, it.dailySteps)
        }
    }
}
