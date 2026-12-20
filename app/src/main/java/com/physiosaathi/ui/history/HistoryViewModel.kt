package com.physiosaathi.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.DayDetails
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.TrendData
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Award
import com.physiosaathi.domain.AwardStats
import com.physiosaathi.domain.DayIcon
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.MonthProgress
import com.physiosaathi.domain.ProgressWeek
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    history: HistoryRepository,
    walks: WalkRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val today: Long = todayEpochDay()

    private val _month = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = _month.asStateFlow()

    private val _selectedDay = MutableStateFlow(today)
    val selectedDay: StateFlow<Long> = _selectedDay.asStateFlow()

    /** Status of each day of the shown month. flatMapLatest = switch to the new month's data when the month changes. */
    val statuses: StateFlow<Map<Long, DayStatus>> = _month
        .flatMapLatest { m -> history.observeStatuses(m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * What kind of thing was recorded on each day of the shown month.
     *
     * Two sources, because they are two different records: a guided exercise session lives in
     * the sessions table, a walk or a bicycle ride in the walks table. A day can hold both.
     */
    private val activities: StateFlow<Map<Long, Set<DayIcon>>> = _month
        .flatMapLatest { m ->
            combine(
                history.observeStatuses(m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay()),
                walks.observeBetween(m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay()),
            ) { statuses, walkRows ->
                val out = mutableMapOf<Long, MutableSet<DayIcon>>()
                // Anything done counts as an exercise day, not only a finished plan: somebody
                // who managed two of their three sets still exercised that day.
                statuses.values.filter { it.done > 0 }.forEach {
                    out.getOrPut(it.day) { mutableSetOf() } += DayIcon.EXERCISE
                }
                walkRows.forEach { walk ->
                    out.getOrPut(walk.day) { mutableSetOf() } += MonthProgress.iconFor(walk.activity)
                }
                out.mapValues { (_, v) -> v.toSet() }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The month as a grid of weeks, ready to draw. */
    val weeks: StateFlow<List<ProgressWeek>> = combine(_month, activities, statuses) { m, acts, st ->
        MonthProgress.build(m, acts, st)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How many days this month had something recorded on them. */
    val activityCount: StateFlow<Int> = weeks
        .map { MonthProgress.countActivities(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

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

    /**
     * The awards won, and how far along the rest are.
     *
     * Two sources, unioned. The figures are recomputed from the last [AWARD_YEARS] years of
     * records, and anything that comes out earned is written down; the written-down set is
     * then added back in. That way an award survives both a bad month and a patient who has
     * been using this app for longer than the window.
     */
    /**
     * Whether this patient's goal is one the joint-range chart is for. Unknown goal shows it:
     * the app was built for recovery, and hiding something somebody needs is the worse of the
     * two mistakes.
     */
    val showJointRange: StateFlow<Boolean> = settings.settings
        .map { it.profile.goal?.showsJointRange != false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val awards: StateFlow<AwardsState> = combine(
        history.observeStatuses(today - AWARD_YEARS * 365L, today),
        walks.observeBetween(today - AWARD_YEARS * 365L, today),
        walks.observeStepsBetween(today - AWARD_YEARS * 365L, today),
        settings.settings,
        settings.earnedAwards,
    ) { statuses, walkRows, steps, prefs, remembered ->
        val stats = AwardStats.from(
            statuses = statuses.values,
            // Every finished exercise on every day. The sessions table is the same source the
            // calendar uses, so the two can never disagree about what was done.
            totalSessions = statuses.values.sumOf { it.done },
            totalActivities = walkRows.size,
            stepsByDay = steps,
            stepGoal = prefs.stepGoal,
        )
        val earnedNow = Award.earnedBy(stats)
        val everEarned = Award.entries.filter { it in earnedNow || it.name in remembered }
        AwardsState(earned = everEarned, stats = stats)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AwardsState())

    init {
        // Writing happens here rather than inside the combine above, so that merely looking
        // at the screen is not what saves an award -- collecting a flow should not have a
        // side effect hidden in it.
        viewModelScope.launch {
            awards.collect { state ->
                settings.recordAwards(state.earned.map { it.name }.toSet())
            }
        }
    }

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

        /** How far back the award figures are recomputed. See [awards]. */
        const val AWARD_YEARS = 3L

        val Factory = physioViewModelFactory {
            HistoryViewModel(it.historyRepository, it.walkRepository, it.settingsRepository)
        }
    }
}

/** The awards won so far, and the figures the rest are measured against. */
data class AwardsState(
    val earned: List<Award> = emptyList(),
    val stats: AwardStats = AwardStats(),
)
