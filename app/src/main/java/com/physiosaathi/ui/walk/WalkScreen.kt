package com.physiosaathi.ui.walk

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.Gait
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.domain.WalkResult
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.steps.StepSensor
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.settings.WarningCard
import com.physiosaathi.ui.theme.StatusColors

/**
 * Walking and running: a stopwatch over the phone's pedometer.
 *
 * Steps are counted by the phone. Distance and calories are worked out from them and from the
 * patient's height and weight, and the screen says so rather than pretending to a GPS trace it
 * does not have.
 */
@Composable
fun WalkScreen(
    onBack: () -> Unit,
    startWith: ActivityType? = null,
    viewModel: WalkViewModel = viewModel(factory = WalkViewModel.Factory),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    // Only on the way in. Setting it on every recomposition would overwrite the choice the
    // moment somebody changed their mind on this screen.
    LaunchedEffect(startWith) { startWith?.let(viewModel::setActivity) }
    val permission = rememberStepPermission(onChanged = viewModel::refreshAvailability)
    val locationPermission = rememberLocationPermission()

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_walk), onBack = onBack) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The warning is shown when it matters, but it no longer hides the screen: a
            // bicycle ride is recorded with the clock and needs no pedometer at all.
            if (ui.activity.countsSteps) {
                when (ui.availability) {
                    StepSensor.Availability.NO_SENSOR -> item {
                        Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text(stringResource(R.string.walk_no_sensor), Modifier.padding(16.dp))
                        }
                    }

                    StepSensor.Availability.NEEDS_PERMISSION -> item {
                        Column(Modifier.padding(top = 8.dp)) {
                            WarningCard(
                                text = stringResource(R.string.walk_needs_permission),
                                action = stringResource(R.string.walk_allow_steps),
                                onAction = permission.request,
                            )
                        }
                    }

                    StepSensor.Availability.READY -> Unit
                }
            }

            if (ui.state == WalkState.IDLE) {
                // The chooser only appears when the screen was opened without an activity.
                // Arriving from the Workout list, the choice has already been made -- asking
                // "what are you doing?" straight after somebody taps Walk is the app not
                // listening, and offers them a chance to contradict themselves by accident.
                if (startWith == null) {
                    item { Text(stringResource(R.string.walk_pick_activity), style = MaterialTheme.typography.titleMedium) }
                    item { ActivityPicker(ui.activity, viewModel::setActivity) }
                }

                // Satellites first, because they are the only thing here that measures.
                if (ui.activity.hasDistance) {
                    item { GpsRow(locationPermission, ui) }
                }

                // The box stays, but only as the fallback it now is: for a ride where the
                // patient will not give location, or cannot get a signal. On a walk the steps
                // still decide it, and a box to override them would invite somebody to
                // improve their own figures, which is the opposite of what this app is for.
                if (ui.activity.entersDistance && !locationPermission.granted) {
                    item { DistanceField(viewModel::setEnteredKilometres) }
                }
            }
            item { LiveCard(ui) }
            item { Controls(ui, viewModel) }

            item { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
            item { StepsTodayCard(ui.stepsToday, ui.stepGoal, ui.today) }
            item { TodayCard(ui.today, ui.stepGoal) }

            if (ui.todayWalks.isNotEmpty()) {
                item { Text(stringResource(R.string.walk_today_list), style = MaterialTheme.typography.titleMedium) }
                items(ui.todayWalks, key = { it.id }) { walk ->
                    WalkRow(walk) { viewModel.deleteWalk(walk.id) }
                }
            }
            item { Text("", Modifier.padding(bottom = 16.dp)) }
        }
    }
}

/**
 * The activities a person can record, measured ones first.
 *
 * The ones a pedometer genuinely measures are grouped above the ones where only the clock is
 * real, with a line of text saying so, rather than mixed together as if the app knew how far
 * a bicycle went.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivityPicker(selected: ActivityType, onSelect: (ActivityType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActivityType.STEP_BASED.forEach { type ->
                FilterChip(
                    selected = type == selected,
                    onClick = { onSelect(type) },
                    label = { Text(stringResource(activityLabel(type))) },
                )
            }
        }
        Text(stringResource(R.string.walk_time_only_note), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActivityType.TIME_ONLY.forEach { type ->
                FilterChip(
                    selected = type == selected,
                    onClick = { onSelect(type) },
                    label = { Text(stringResource(activityLabel(type))) },
                )
            }
        }
    }
}

/** The phone's own count for today, which includes walking the app never saw. */
@Composable
private fun StepsTodayCard(stepsToday: Int, goal: Int, recorded: com.physiosaathi.domain.WalkTotals) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.walk_all_day_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.walk_all_day_steps, stepsToday, goal),
                style = MaterialTheme.typography.headlineSmall,
                color = if (stepsToday >= goal) StatusColors.good else MaterialTheme.colorScheme.onSurface,
            )
            LinearProgressIndicator(
                progress = { if (goal <= 0) 0f else (stepsToday.toFloat() / goal).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = if (stepsToday >= goal) StatusColors.good else MaterialTheme.colorScheme.primary,
            )
            if (!recorded.isEmpty) {
                Text(stringResource(R.string.walk_all_day_includes), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@StringRes
fun activityLabel(type: ActivityType): Int = when (type) {
    ActivityType.WALK -> R.string.activity_walk
    ActivityType.RUN -> R.string.activity_run
    ActivityType.HIKE -> R.string.activity_hike
    ActivityType.STAIRS -> R.string.activity_stairs
    ActivityType.CYCLE -> R.string.activity_cycle
    ActivityType.MEDITATE -> R.string.activity_meditate
}

/** The big figures: what the patient looks at while they are walking. */
@Composable
private fun LiveCard(ui: WalkUiState) {
    val result = ui.result
    Card(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (ui.state == WalkState.TRACKING) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                when (ui.state) {
                    WalkState.IDLE -> stringResource(R.string.walk_ready)
                    WalkState.TRACKING -> stringResource(gaitLabel(result?.gait ?: Gait.WALK))
                    WalkState.FINISHED -> stringResource(R.string.walk_finished)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                (result?.steps ?: 0).toString(),
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.walk_steps_label),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Figure(stringResource(R.string.walk_distance), distanceText(result?.metres ?: 0), Modifier.weight(1f))
                Figure(stringResource(R.string.walk_time), durationText(result?.durationMs ?: 0L), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Figure(
                    stringResource(R.string.walk_calories),
                    result?.kilocalories?.toString() ?: stringResource(R.string.walk_no_weight_short),
                    Modifier.weight(1f),
                )
                Figure(stringResource(R.string.walk_pace), paceText(result), Modifier.weight(1f))
            }
            if (result != null && ui.state != WalkState.IDLE) {
                Text(
                    stringResource(R.string.walk_cadence_value, result.cadenceSpm.toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(strideNote(result), style = MaterialTheme.typography.bodySmall)
                if (result.kilocalories == null) {
                    Text(
                        stringResource(R.string.walk_no_weight),
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusColors.caution,
                    )
                }
            }
            if (ui.state == WalkState.FINISHED && ui.saved) {
                Text(stringResource(R.string.walk_saved), style = MaterialTheme.typography.bodyMedium, color = StatusColors.good)
            }
            if (ui.state == WalkState.FINISHED && !ui.saved) {
                Text(stringResource(R.string.walk_too_short), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Controls(ui: WalkUiState, viewModel: WalkViewModel) {
    when (ui.state) {
        WalkState.IDLE -> Button(
            onClick = viewModel::start,
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) { Text(stringResource(R.string.walk_start), style = MaterialTheme.typography.titleMedium) }

        WalkState.TRACKING -> Button(
            onClick = viewModel::stop,
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) { Text(stringResource(R.string.walk_stop), style = MaterialTheme.typography.titleMedium) }

        WalkState.FINISHED -> FilledTonalButton(
            onClick = viewModel::reset,
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) { Text(stringResource(R.string.walk_again), style = MaterialTheme.typography.titleMedium) }
    }
}

/** Today's total against the goal. */
@Composable
private fun TodayCard(totals: WalkTotals, goal: Int) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.walk_today), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.walk_goal_progress, totals.steps, goal))
            LinearProgressIndicator(
                progress = { totals.goalFraction(goal) },
                modifier = Modifier.fillMaxWidth().height(10.dp),
                color = if (totals.goalMet(goal)) StatusColors.good else MaterialTheme.colorScheme.primary,
            )
            if (totals.goalMet(goal)) {
                Text(stringResource(R.string.walk_goal_met), color = StatusColors.good)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Figure(stringResource(R.string.walk_distance), distanceText(totals.metres), Modifier.weight(1f))
                Figure(
                    stringResource(R.string.walk_calories),
                    totals.kilocalories?.toString() ?: "\u2013",
                    Modifier.weight(1f),
                )
                Figure(stringResource(R.string.walk_time), durationText(totals.durationMs), Modifier.weight(1f))
            }
        }
    }
}

/** One saved walk from today. */
@Composable
private fun WalkRow(walk: WalkEntity, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // What they called it, not what the cadence guessed: a row that says "Run"
                // over a bicycle ride would be the app overruling the person.
                Text(stringResource(activityLabel(walk.activity)), style = MaterialTheme.typography.titleSmall)
                if (walk.activity.hasDistance) {
                    Text(
                        stringResource(
                            R.string.walk_row_summary,
                            walk.steps,
                            distanceText(walk.metres),
                            durationText(walk.durationMs),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    // No steps and no distance for these, so the row shows what is real.
                    Text(
                        stringResource(R.string.walk_row_time_only, durationText(walk.durationMs)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                walk.kilocalories?.let {
                    Text(
                        stringResource(R.string.walk_row_calories, it),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    formatTimeOfDay(minutesOfDay(walk.startedAtMillis)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = onDelete) {
                Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

// ----- Formatting ---------------------------------------------------------------------------

private fun gaitLabel(gait: Gait): Int = when (gait) {
    Gait.WALK -> R.string.walk_gait_walk
    Gait.RUN -> R.string.walk_gait_run
}

@Composable
private fun distanceText(metres: Int): String =
    if (metres >= 1000) {
        stringResource(R.string.walk_km_value, metres / 1000f)
    } else {
        stringResource(R.string.walk_m_value, metres)
    }

/** m:ss under an hour, h:mm:ss above it. */
private fun durationText(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

@Composable
private fun paceText(result: WalkResult?): String {
    val pace = result?.paceMinPerKm ?: return "\u2013"
    val minutes = pace.toInt()
    val seconds = ((pace - minutes) * 60).toInt()
    return stringResource(R.string.walk_pace_value, "%d:%02d".format(minutes, seconds))
}

@Composable
private fun strideNote(result: WalkResult): String = stringResource(
    when (result.stride.source) {
        StrideSource.MEASURED -> R.string.walk_stride_measured
        StrideSource.HEIGHT -> R.string.walk_stride_height
        StrideSource.AVERAGE -> R.string.walk_stride_average
    },
    result.stride.centimetres.toInt(),
)

/** Minutes after midnight, so the saved walk shows the time the patient set off. */
private fun minutesOfDay(millis: Long): Int {
    val time = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
    return time.hour * 60 + time.minute
}

/**
 * How far the ride went, in kilometres, typed by the person who rode it.
 *
 * A bicycle turns the pedals without bobbing the body, so the phone's step counter sees
 * almost nothing and the distance it would infer is meaningless. A figure off a bike computer
 * or a known route is a real measurement; this is the only honest way to show kilometres for
 * a ride without adding GPS. Leaving it empty is fine, and then no distance is shown at all.
 */
@Composable
private fun DistanceField(onChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { typed ->
                // One decimal point, digits only: a keyboard on a phone offers more than that.
                if (typed.count { it == '.' || it == ',' } <= 1 && typed.all { it.isDigit() || it == '.' || it == ',' }) {
                    text = typed
                    onChange(typed)
                }
            },
            label = { Text(stringResource(R.string.walk_distance_label)) },
            suffix = { Text(stringResource(R.string.walk_distance_unit)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.walk_distance_hint), style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * What the satellites are doing, in one line, and a way to switch them on.
 *
 * Four states, and the screen says which one it is in rather than showing a distance that
 * might mean any of them. "Searching" matters most: a patient who set off the moment they
 * tapped Start would otherwise watch the distance sit at zero and conclude the app is broken,
 * when it is waiting for the sky.
 */
@Composable
private fun GpsRow(permission: PermissionState, ui: WalkUiState) {
    when {
        !permission.granted -> WarningCard(
            text = stringResource(R.string.walk_gps_denied),
            action = stringResource(R.string.walk_allow_location),
            onAction = permission.request,
        )

        ui.state != WalkState.TRACKING -> Unit   // nothing to report before it starts

        !ui.gpsMeasuring -> Text(
            stringResource(R.string.walk_gps_off),
            style = MaterialTheme.typography.bodySmall,
        )

        !ui.gpsHasFix -> Text(
            stringResource(R.string.walk_gps_searching),
            style = MaterialTheme.typography.bodySmall,
        )

        else -> Text(
            stringResource(R.string.walk_gps_measuring),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
