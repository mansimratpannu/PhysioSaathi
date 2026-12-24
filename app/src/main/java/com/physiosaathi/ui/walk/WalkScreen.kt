package com.physiosaathi.ui.walk

import com.physiosaathi.ui.components.QuietButton
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.domain.WalkResult
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.domain.Walks
import com.physiosaathi.steps.StepSensor
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.WarningCard
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors

/**
 * One activity, and nothing about the others: a stopwatch over the phone's pedometer.
 *
 * Steps are counted by the phone. Distance and calories are worked out from them and from the
 * patient's height and weight, and the screen says so rather than pretending to a GPS trace it
 * does not have.
 */
@Composable
fun WalkScreen(
    activity: ActivityType,
    onBack: () -> Unit,
    viewModel: WalkViewModel = viewModel(factory = WalkViewModel.Factory),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LaunchedEffect(activity) { viewModel.setActivity(activity) }
    val permission = rememberStepPermission(onChanged = viewModel::refreshAvailability)
    val locationPermission = rememberLocationPermission()

    ActivityPage(
        activity = activity,
        ui = ui,
        onBack = onBack,
        onStart = viewModel::start,
        onStop = viewModel::stop,
        onAgain = viewModel::reset,
        onDelete = viewModel::deleteWalk,
        onAllowSteps = permission.request,
    ) {
        // Satellites first, because they are the only thing here that measures.
        if (activity.hasDistance) GpsRow(activity, locationPermission, ui)

        // The box stays, but only as the fallback it now is: for a ride where the
        // patient will not give location, or cannot get a signal. On a walk the steps
        // still decide it, and a box to override them would invite somebody to
        // improve their own figures, which is the opposite of what this app is for.
        if (activity.entersDistance && !locationPermission.granted) {
            DistanceField(viewModel::setEnteredKilometres)
        }
    }
}

/**
 * The page itself, apart from the ViewModel so that it can be drawn without one.
 *
 * @param beforeStart what has to be asked before recording starts, such as location.
 */
@Composable
internal fun ActivityPage(
    activity: ActivityType,
    ui: WalkUiState,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAgain: () -> Unit,
    onDelete: (Long) -> Unit,
    onAllowSteps: () -> Unit,
    beforeStart: @Composable () -> Unit = {},
) {
    val recorded = ui.todayWalks.filter { it.activity == activity }
    val totals = Walks.total(recorded)

    Scaffold(topBar = { PhysioTopBar(stringResource(activityLabel(activity)), onBack = onBack) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The warning is shown when it matters, but it no longer hides the screen: a
            // bicycle ride is recorded with the clock and needs no pedometer at all.
            if (activity.countsSteps) {
                when (ui.availability) {
                    StepSensor.Availability.NO_SENSOR -> item {
                        Panel(Modifier.padding(top = 8.dp), tone = PanelTone.SAND) {
                            Text(stringResource(R.string.walk_no_sensor))
                        }
                    }

                    StepSensor.Availability.NEEDS_PERMISSION -> item {
                        Column(Modifier.padding(top = 8.dp)) {
                            WarningCard(
                                text = stringResource(R.string.walk_needs_permission),
                                action = stringResource(R.string.walk_allow_steps),
                                onAction = onAllowSteps,
                            )
                        }
                    }

                    StepSensor.Availability.READY -> Unit
                }
            }

            if (ui.state == WalkState.IDLE && activity.hasDistance) {
                item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { beforeStart() } }
            }
            item { LiveCard(activity, ui) }
            item { Controls(ui.state, onStart, onStop, onAgain) }

            if (activity.countsSteps) item { StepsTodayCard(ui.stepsToday, totals) }

            if (recorded.isNotEmpty()) {
                item { SectionHeading(stringResource(R.string.walk_today_list)) }
                // One row already says everything there is to add up.
                if (recorded.size > 1) item { TodayCard(activity, totals) }
                items(recorded, key = { it.id }) { walk ->
                    WalkRow(walk) { onDelete(walk.id) }
                }
            }
            item { Text("", Modifier.padding(bottom = 16.dp)) }
        }
    }
}

/** The phone's own count for today, which includes walking the app never saw. */
@Composable
private fun StepsTodayCard(stepsToday: Int, recorded: WalkTotals) {
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.walk_all_day_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.walk_all_day_steps, stepsToday),
                style = MaterialTheme.typography.headlineSmall,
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

/** The picture of each activity: in the Workout list and on its own page. */
@DrawableRes
internal fun activityIcon(type: ActivityType): Int = when (type) {
    ActivityType.WALK -> R.drawable.ic_activity_walk
    ActivityType.RUN -> R.drawable.ic_activity_run
    ActivityType.HIKE -> R.drawable.ic_activity_hike
    ActivityType.STAIRS -> R.drawable.ic_activity_stairs
    ActivityType.CYCLE -> R.drawable.ic_activity_cycle
    ActivityType.MEDITATE -> R.drawable.ic_activity_meditate
}

/** Minutes a kilometre says something about these. Nobody climbs stairs by the kilometre. */
private val PACED = setOf(ActivityType.WALK, ActivityType.RUN, ActivityType.HIKE)

/**
 * The big figures: what the patient looks at while they are at it. Steps where the phone counts
 * them, the clock where it cannot, and under them only what this activity really has.
 */
@Composable
private fun LiveCard(activity: ActivityType, ui: WalkUiState) {
    val result = ui.result
    val time = durationText(result?.durationMs ?: 0L)
    Panel(
        Modifier.padding(top = 8.dp),
        tone = if (ui.state == WalkState.TRACKING) PanelTone.DEEP else PanelTone.WHITE,
        padding = 0.dp,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(activityIcon(activity))
                Text(
                    when (ui.state) {
                        WalkState.IDLE -> stringResource(R.string.walk_ready)
                        // What they said they are doing, not what the cadence guesses.
                        WalkState.TRACKING -> stringResource(activityLabel(activity))
                        WalkState.FINISHED -> stringResource(R.string.walk_finished)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                if (activity.countsSteps) (result?.steps ?: 0).toString() else time,
                style = MaterialTheme.typography.displayLarge,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(if (activity.countsSteps) R.string.walk_steps_label else R.string.walk_time),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            val figures = buildList {
                if (activity.hasDistance) {
                    // For a ride, no distance is one nobody gave, not a ride of zero metres.
                    val metres = result?.metres ?: 0
                    add(R.string.walk_distance to if (metres > 0 || activity.countsSteps) distanceText(metres) else "\u2013")
                }
                if (activity.countsSteps) add(R.string.walk_time to time)
                if (activity.hasDistance) {
                    add(R.string.walk_calories to (result?.kilocalories?.toString() ?: stringResource(R.string.walk_no_weight_short)))
                }
                if (activity in PACED) add(R.string.walk_pace to paceText(result))
            }
            figures.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (label, value) -> Figure(stringResource(label), value, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (result != null && ui.state != WalkState.IDLE) {
                if (activity.countsSteps) {
                    Text(
                        stringResource(R.string.walk_cadence_value, result.cadenceSpm.toInt()),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(strideNote(result), style = MaterialTheme.typography.bodySmall)
                }
                if (activity.hasDistance && result.kilocalories == null) {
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
                Text(
                    stringResource(if (activity.countsSteps) R.string.walk_too_short_steps else R.string.walk_too_short_time),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Controls(state: WalkState, onStart: () -> Unit, onStop: () -> Unit, onAgain: () -> Unit) {
    when (state) {
        WalkState.IDLE -> Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) { Text(stringResource(R.string.walk_start), style = MaterialTheme.typography.titleMedium) }

        WalkState.TRACKING -> Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) { Text(stringResource(R.string.walk_stop), style = MaterialTheme.typography.titleMedium) }

        WalkState.FINISHED -> QuietButton(
            onClick = onAgain,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) { Text(stringResource(R.string.walk_again), style = MaterialTheme.typography.titleMedium) }
    }
}

/** What was recorded of this activity today, added up. */
@Composable
private fun TodayCard(activity: ActivityType, totals: WalkTotals) {
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.walk_today), style = MaterialTheme.typography.titleMedium)
            if (activity.countsSteps) Text(stringResource(R.string.walk_all_day_steps, totals.steps))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activity.hasDistance) {
                    Figure(
                        stringResource(R.string.walk_distance),
                        if (totals.metres > 0) distanceText(totals.metres) else "\u2013",
                        Modifier.weight(1f),
                    )
                    Figure(
                        stringResource(R.string.walk_calories),
                        totals.kilocalories?.toString() ?: "\u2013",
                        Modifier.weight(1f),
                    )
                }
                Figure(stringResource(R.string.walk_time), durationText(totals.durationMs), Modifier.weight(1f))
            }
        }
    }
}

/** One saved walk from today. */
@Composable
private fun WalkRow(walk: WalkEntity, onDelete: () -> Unit) {
    Panel(padding = 0.dp, spacing = 0.dp) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // What they called it, not what the cadence guessed: a row that says "Run"
                // over a bicycle ride would be the app overruling the person.
                Text(stringResource(activityLabel(walk.activity)), style = MaterialTheme.typography.titleSmall)
                if (walk.activity.countsSteps) {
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
                    // No steps for these, and a distance only if there was one.
                    val time = durationText(walk.durationMs)
                    Text(
                        if (walk.metres > 0) "${distanceText(walk.metres)}, $time"
                        else stringResource(R.string.walk_row_time_only, time),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                walk.kilocalories?.takeIf { walk.activity.hasDistance }?.let {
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
    if (result.stride.source == StrideSource.HEIGHT) R.string.walk_stride_height
    else R.string.walk_stride_average,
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
        PhysioField(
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
private fun GpsRow(activity: ActivityType, permission: PermissionState, ui: WalkUiState) {
    when {
        !permission.granted -> WarningCard(
            // Only a ride has a box to type it in. On foot the steps give the distance.
            text = stringResource(if (activity.entersDistance) R.string.walk_gps_denied else R.string.walk_gps_denied_steps),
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
