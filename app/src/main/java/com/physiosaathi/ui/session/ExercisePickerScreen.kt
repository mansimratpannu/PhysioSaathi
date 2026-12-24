package com.physiosaathi.ui.session

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.CircleIconButton
import com.physiosaathi.ui.caregiver.exerciseName
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.MenuRow
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.ui.walk.activityLabel

/**
 * The Workout tab: the doctor's exercises for today, and under them everything else the app can
 * record.
 *
 * @param onOpenExercises opens the plan for today.
 * @param onPickActivity opens the recorder with that activity already chosen.
 */
@Composable
fun ExercisePickerScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onOpenExercises: () -> Unit,
    onPickActivity: (ActivityType) -> Unit,
    viewModel: ExercisePickerViewModel = viewModel(factory = ExercisePickerViewModel.Factory),
) {
    val today by viewModel.today.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val activities = ActivityType.entries.map { it to stringResource(activityLabel(it)) }
    val shown = activities.filter { (_, name) -> name.contains(query.trim(), ignoreCase = true) }
    val exercisesMatch = stringResource(R.string.workout_exercises)
        .contains(query.trim(), ignoreCase = true)

    Scaffold(
        topBar = {
            PhysioTopBar(
                stringResource(R.string.nav_workout),
                onBack = onBack,
                actions = {
                    SearchAction(searching) { searching = it; if (!it) query = "" }
                },
            )
        },
        bottomBar = { PhysioTabBar(BottomTab.EXERCISES, onNavigate = onTab) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (searching) {
                item { SearchField(query, R.string.search_workout_hint) { query = it } }
            }
            if (exercisesMatch) item {
                val planned = today
                WorkoutCard(
                    icon = R.drawable.ic_nav_exercises,
                    title = stringResource(R.string.workout_exercises),
                    // Says how much is left rather than how much there is: somebody who has
                    // done two of three wants to know about the one, not the three.
                    detail = when {
                        planned == null -> null
                        planned.isEmpty() -> stringResource(R.string.workout_no_plan)
                        else -> {
                            val left = planned.count { !it.finished }
                            if (left == 0) stringResource(R.string.workout_all_done)
                            else pluralStringResource(R.plurals.workout_left_today, left, left)
                        }
                    },
                    onClick = onOpenExercises,
                    modifier = Modifier.padding(top = 8.dp),
                    tone = PanelTone.LAVENDER,
                    badge = PanelTone.WHITE,
                )
            }

            // One card of plain rows, under a heading: these are the patient's own to record, and
            // must not look like part of what the doctor asked for.
            if (shown.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeading(stringResource(R.string.workout_other_activities))
                    Panel(padding = 0.dp) {
                        shown.forEach { (type, name) ->
                            MenuRow(activityIcon(type), name, { onPickActivity(type) }, tone = PanelTone.MINT)
                        }
                    }
                }
            }

            if (searching && shown.isEmpty() && !exercisesMatch) {
                item { Text(stringResource(R.string.search_nothing), Modifier.padding(top = 16.dp)) }
            }
            item { Spacer(Modifier.padding(bottom = 24.dp)) }
        }
    }
}

/** One card: what it is, a word about it, and a button that starts it. */
@Composable
private fun WorkoutCard(
    @DrawableRes icon: Int,
    title: String,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: PanelTone = PanelTone.WHITE,
    badge: PanelTone,
) {
    Panel(modifier, tone = tone, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBadge(icon, tone = badge, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // The whole card is tappable; this says so rather than hiding the fact.
            IconBadge(
                R.drawable.ic_play,
                size = 48.dp,
                container = MaterialTheme.colorScheme.primary,
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** The picture on each activity card. Shared with the calendar, so the two always agree. */
@DrawableRes
private fun activityIcon(type: ActivityType): Int = when (type) {
    ActivityType.WALK -> R.drawable.ic_activity_walk
    ActivityType.RUN -> R.drawable.ic_activity_run
    ActivityType.HIKE -> R.drawable.ic_activity_hike
    ActivityType.STAIRS -> R.drawable.ic_activity_stairs
    ActivityType.CYCLE -> R.drawable.ic_activity_cycle
    ActivityType.MEDITATE -> R.drawable.ic_activity_meditate
}

/**
 * The plan for today, behind the Exercises card.
 *
 * Still its own screen rather than a sheet: starting an exercise leads somewhere, and a
 * half-height sheet that has to be dismissed first would be in the way.
 */
@Composable
fun ExerciseListScreen(
    onBack: () -> Unit,
    onStart: (String) -> Unit,
    onOpenPlan: () -> Unit,
    viewModel: ExercisePickerViewModel = viewModel(factory = ExercisePickerViewModel.Factory),
) {
    val today by viewModel.today.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            PhysioTopBar(
                stringResource(R.string.workout_exercises),
                onBack = onBack,
                actions = {
                    SearchAction(searching) { searching = it; if (!it) query = "" }
                },
            )
        },
    ) { padding ->
        val all = today ?: return@Scaffold   // still loading
        val term = query.trim()
        // Names resolved through stringResource so the filter matches what is on the screen
        // in the language on the screen, and follows the in-app language picker.
        val named = all.map { progress ->
            progress to (com.physiosaathi.domain.CustomExercise.nameOf(progress.item.exerciseId)
                ?: stringResource(
                    Exercises.byId(progress.item.exerciseId)?.nameRes ?: R.string.plan_exercise,
                ))
        }
        val planned = if (term.isEmpty()) {
            all
        } else {
            named.filter { (_, name) -> name.contains(term, ignoreCase = true) }.map { it.first }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (searching) {
                item { SearchField(query, R.string.search_exercises_hint) { query = it } }
            }
            if (planned.isEmpty() && term.isNotEmpty()) {
                item { Text(stringResource(R.string.search_nothing), Modifier.padding(top = 16.dp)) }
            }
            if (all.isEmpty()) {
                item {
                    Panel(Modifier.padding(top = 8.dp), spacing = 12.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            IconBadge(R.drawable.ic_nav_exercises)
                            Text(stringResource(R.string.workout_no_plan), style = MaterialTheme.typography.bodyLarge)
                        }
                        Button(onClick = onOpenPlan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text(stringResource(R.string.action_see_plan))
                        }
                    }
                }
            }
            items(planned, key = { it.item.id }) { progress ->
                PlannedCard(progress) {
                    val p = progress.item
                    onStart(Routes.exerciseDetail(p.exerciseId, p.side, p.repsPerSet, p.sets, p.id))
                }
            }
            item { Spacer(Modifier.padding(bottom = 24.dp)) }
        }
    }
}

@Composable
private fun PlannedCard(progress: ExerciseProgress, onClick: () -> Unit) {
    // Null for an exercise the doctor wrote in by name, which has no figure to show.
    val def = Exercises.byId(progress.item.exerciseId)
    Panel(onClick = onClick) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The moving figure on the card itself, so the patient can see which
            // exercise this is before tapping it, not only once they are inside it.
            if (def != null) DemoThumbnail(def) else IconBadge(R.drawable.ic_nav_exercises)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(exerciseName(progress.item.exerciseId), style = MaterialTheme.typography.titleMedium)
                if (def?.oneSided == true) Text(stringResource(sideLabel(progress.item.side)))
                Text(
                    stringResource(R.string.plan_item_summary, progress.item.sets, progress.item.repsPerSet, progress.item.timesPerDay),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(R.string.session_done_today, progress.done, progress.item.timesPerDay), style = MaterialTheme.typography.titleSmall)
            }
            if (progress.finished) {
                Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.cd_done), tint = StatusColors.good)
            } else {
                IconBadge(
                    R.drawable.ic_play,
                    size = 48.dp,
                    container = MaterialTheme.colorScheme.primary,
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** The magnifying glass in a top bar, which turns the search field on and off. */
@Composable
private fun SearchAction(searching: Boolean, onChange: (Boolean) -> Unit) {
    CircleIconButton(
        if (searching) R.drawable.ic_close else R.drawable.ic_search,
        stringResource(R.string.action_search),
        onClick = { onChange(!searching) },
    )
}

/**
 * The search box itself.
 *
 * Opened by the button rather than always on screen: on a phone this size a permanent search
 * box costs a row of the list to everybody, to help the few people with a long enough plan to
 * need it.
 */
@Composable
private fun SearchField(query: String, @StringRes hintRes: Int, onChange: (String) -> Unit) {
    PhysioField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(stringResource(hintRes)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
