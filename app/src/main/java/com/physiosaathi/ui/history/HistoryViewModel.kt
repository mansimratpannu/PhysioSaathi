package com.physiosaathi.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.DayDetails
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(history: HistoryRepository) : ViewModel() {
    val today: Long = todayEpochDay()

    private val _month = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = _month.asStateFlow()

    private val _selectedDay = MutableStateFlow(today)
    val selectedDay: StateFlow<Long> = _selectedDay.asStateFlow()

    /** Status of each day of the shown month. flatMapLatest = switch to the new month's data when the month changes. */
    val statuses: StateFlow<Map<Long, DayStatus>> = _month
        .flatMapLatest { m -> history.observeStatuses(m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val selectedDetails: StateFlow<DayDetails?> = _selectedDay
        .flatMapLatest { history.observeDay(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val streak: StateFlow<Int> = history.observeStreak(today)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun previousMonth() = _month.value.minusMonths(1).let { _month.value = it }

    /** Cannot go past the current month (there is nothing in the future). */
    fun nextMonth() {
        if (_month.value < YearMonth.now()) _month.value = _month.value.plusMonths(1)
    }

    fun select(day: Long) {
        if (day <= today) _selectedDay.value = day
    }

    fun selectedDate(): LocalDate = LocalDate.ofEpochDay(_selectedDay.value)

    companion object {
        val Factory = physioViewModelFactory { HistoryViewModel(it.historyRepository) }
    }
}
