package com.physiosaathi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walking
import com.physiosaathi.steps.DailyStepRecorder
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.VisitStatus
import com.physiosaathi.util.todayEpochDay
import com.physiosaathi.util.visitStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class HomeUiState(
    val loading: Boolean = true,
    val patientName: String = "",
    val visit: VisitStatus = VisitStatus.NotSet,
    val streakDays: Int = 0,
    val exercises: List<ExerciseProgress> = emptyList(),
    val doses: List<DoseSlot> = emptyList(),
    val allDone: Boolean = false,
    val walkToday: WalkTotals = WalkTotals.NONE,
    /** Everything the phone counted today, recorded activities and ordinary walking alike. */
    val stepsToday: Int = 0,
    val stepGoal: Int = Walking.DEFAULT_STEP_GOAL,
) {
    val hasPlan get() = exercises.isNotEmpty() || doses.isNotEmpty()
}

class HomeViewModel(
    settings: SettingsRepository,
    private val history: HistoryRepository,
    walks: WalkRepository,
    private val dailySteps: DailyStepRecorder,
) : ViewModel() {
    private val today = todayEpochDay()

    val state: StateFlow<HomeUiState> = combine(
        settings.settings,
        history.observeDay(today),
        history.observeStreak(today),
        walks.observeDayTotals(today),
        dailySteps.observe(today),
    ) { s, day, streak, walked, stepsToday ->
        HomeUiState(
            loading = false,
            patientName = s.patientName,
            visit = visitStatus(LocalDate.ofEpochDay(today), s.nextVisit),
            streakDays = streak,
            exercises = day.exercises,
            doses = day.doses,
            allDone = day.status.kind == DayKind.COMPLETE,
            walkToday = walked,
            stepGoal = s.stepGoal,
            stepsToday = stepsToday,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** Tap on a medicine on the Home screen: taken ↔ not taken. */
    fun toggleDose(slot: DoseSlot) = viewModelScope.launch {
        history.setDoseTaken(slot.medicine.id, today, slot.timeOfDay, !slot.taken, System.currentTimeMillis())
    }

    companion object {
        val Factory = physioViewModelFactory {
            HomeViewModel(it.settingsRepository, it.historyRepository, it.walkRepository, it.dailySteps)
        }
    }
}
