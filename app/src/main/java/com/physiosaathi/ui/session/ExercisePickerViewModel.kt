package com.physiosaathi.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class ExercisePickerViewModel(history: HistoryRepository) : ViewModel() {
    /** Today's planned exercises with how many sessions are done (null while loading). */
    val today: StateFlow<List<ExerciseProgress>?> = history.observeDay(todayEpochDay())
        .map { it.exercises }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        val Factory = physioViewModelFactory { ExercisePickerViewModel(it.historyRepository) }
    }
}
