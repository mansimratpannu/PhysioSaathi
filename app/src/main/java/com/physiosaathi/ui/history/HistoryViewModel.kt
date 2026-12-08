package com.physiosaathi.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.DayDetails
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.TrendData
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
import java.time.DayOfWeek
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

    /**
     * Which day a week starts on. It comes from the screen, because it depends on the
     * language the patient chose (Monday here, Sunday elsewhere) and that is not something a
     * ViewModel can see.
     */
    private val weekStartsOn = MutableStateFlow(DayOfWeek.MONDAY)

    /** The charts: the last [CHART_DAYS] days of range of motion and weekly adherence. */
    val trends: StateFlow<TrendData?> = weekStartsOn
        .flatMapLatest { start -> history.observeTrends(today - CHART_DAYS, today, start) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setWeekStartsOn(day: DayOfWeek) {
        weekStartsOn.value = day
    }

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
        /** Three months of charts: long enough to show a trend, short enough to read on a phone. */
        const val CHART_DAYS = 90L

        val Factory = physioViewModelFactory { HistoryViewModel(it.historyRepository) }
    }
}
