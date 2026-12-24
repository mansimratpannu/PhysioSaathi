package com.physiosaathi.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Accuracy
import com.physiosaathi.domain.Exercising
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walking
import com.physiosaathi.engine.Exercises
import com.physiosaathi.steps.DailyStepRecorder
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.home.AccuracyCard
import com.physiosaathi.ui.home.CaloriesCard
import com.physiosaathi.ui.home.StepsCard
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/** What the phone measured today, next to the doctor's plan rather than part of it. */
data class TodayActivity(
    /** Everything the phone counted today, recorded activities and ordinary walking alike. */
    val steps: Int = 0,
    /** Null when no body weight has been given: there is then no honest figure to show. */
    val calories: Int? = null,
    /** Share of camera-watched reps done without a form warning. Null = never measured. */
    val accuracy: Int? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TodayActivityViewModel(
    settings: SettingsRepository,
    history: HistoryRepository,
    walks: WalkRepository,
    dailySteps: DailyStepRecorder,
) : ViewModel() {

    val state: StateFlow<TodayActivity> = todayFlow().flatMapLatest { today ->
        combine(
            settings.settings,
            walks.observeDayTotals(today),
            dailySteps.observe(today),
            history.observeSessions(today - Accuracy.WINDOW_DAYS + 1, today),
        ) { s, walked, steps, sessions ->
            TodayActivity(
                steps = steps,
                calories = caloriesToday(sessions, walked, steps, s.profile, today),
                accuracy = Accuracy.percent(sessions),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayActivity())

    companion object {
        val Factory = physioViewModelFactory {
            TodayActivityViewModel(it.settingsRepository, it.historyRepository, it.walkRepository, it.dailySteps)
        }
    }
}

/** Steps, calories and accuracy. On Progress, under the plan's own figures. */
@Composable
fun ActivitySection(viewModel: TodayActivityViewModel = viewModel(factory = TodayActivityViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SectionHeading(stringResource(R.string.progress_activity_title))

    // Built as a list and chunked two to a row, so that accuracy, which has nothing to show
    // before the camera has ever watched, drops out instead of leaving a hole.
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        add { m -> StepsCard(state.steps, m) }
        add { m -> CaloriesCard(state.calories, m) }
        state.accuracy?.let { accuracy -> add { m -> AccuracyCard(accuracy, m) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { row ->
            // IntrinsicSize.Min so tiles in a row are the height of the taller one.
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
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
    sessions: List<SessionEntity>,
    walked: WalkTotals,
    stepsToday: Int,
    profile: PatientProfile,
    today: Long,
): Int? {
    // The same floor Walking.kilocalories enforces, not merely "above zero". Below it
    // that function answers null, both walking parts fall to 0 through their `?: 0`,
    // and the tile would show exercise calories alone as though it were the whole day:
    // a wrong total read as a right one. A mistyped 7 for 70 belongs on the "add your
    // weight" path with a missing weight, not on the confident one.
    val weightKg = profile.weightKg
    if (weightKg == null || weightKg < PatientProfile.MIN_WEIGHT_KG) {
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
        Walking.kilocaloriesFromSteps(ambientSteps, weightKg, profile.heightCm)

    return fromExercise + (walked.kilocalories ?: 0) + fromAmbient
}
