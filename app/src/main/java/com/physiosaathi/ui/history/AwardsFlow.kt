package com.physiosaathi.ui.history

import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Award
import com.physiosaathi.domain.AwardStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * The awards won, and how far along the rest are.
 *
 * Two sources, unioned. The figures are recomputed from the last [HistoryViewModel.AWARD_YEARS]
 * years of records, and anything that comes out earned is added to the written-down set. That
 * way an award survives both a bad month and a patient who has been using this app for longer
 * than the window.
 *
 * Shared by the progress screens and the level badge in the Home bar, so the two can never
 * show different levels. Writing the set down is left to [HistoryViewModel]; this only reads.
 */
fun observeAwards(
    history: HistoryRepository,
    walks: WalkRepository,
    settings: SettingsRepository,
    today: Long,
): Flow<AwardsState> {
    val from = today - HistoryViewModel.AWARD_YEARS * 365L
    return combine(
        history.observeStatuses(from, today),
        walks.observeBetween(from, today),
        walks.observeStepsBetween(from, today),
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
    }
}
