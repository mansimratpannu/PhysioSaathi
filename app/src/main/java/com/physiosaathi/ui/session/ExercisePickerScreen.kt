package com.physiosaathi.ui.session

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.annotation.StringRes
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.ui.walk.activityLabel

/**
 * The Workout tab: one card for each thing a person can go and do.
 *
 * Cards rather than a list of names, following the design supplied. Every card is the same
 * shape and carries the same promise -- tap it and you start that thing -- so there is no
 * guessing which rows are buttons. The exercises are a card like any other, and open the plan
 * behind them, because on most days the answer to "what should I do" is "the exercises" and
 * burying them under a list of sports would be the wrong emphasis for an app a doctor handed
 * somebody.
 *
 * The design this came from is black with a bright acid green. Those are not this app's
 * colours and have not been copied: the shapes are the same, and the palette is the one the
 * rest of Physio Saathi already uses.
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
                    // Picked out from the activities below it. The exercises are the point
                    // of the app and the activities are the things around them, but as seven
                    // identical cards in a column they all read as one list of equals and the
                    // one that matters is just the one at the top.
                    container = MaterialTheme.colorScheme.primaryContainer,
                )
            }

            // No "Walking, running and more" heading. With the exercises card now a
            // different colour the split is already visible, and the heading was a line of
            // text saying what the five icons underneath it say for themselves.

            items(shown, key = { it.first.name }) { (type, _) ->
                // No line under the name. How a distance is arrived at is the recorder's
                // business, and it says so there, where it is about to matter; here it was
                // the same sentence repeated down the screen, which stops being read.
                WorkoutCard(
                    icon = activityIcon(type),
                    title = stringResource(activityLabel(type)),
                    detail = null,
                    onClick = { onPickActivity(type) },
                )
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
    container: Color? = null,
) {
    Card(
        modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = if (container != null) CardDefaults.cardColors(containerColor = container) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = StatusColors.brand,
                modifier = Modifier.size(34.dp),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (detail != null) {
                        Text(detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
                // The whole card is tappable; this says so rather than hiding the fact.
                //
                // Not the brand red, though the design it came from uses a bright filled
                // circle here. Theme.kt keeps a solid red block for the STOP-PAIN button
                // alone, and seven red discs down the Workout screen would spend exactly the
                // thing that button relies on.
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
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
    onSetUpPlan: () -> Unit,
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
                    // The pencil goes to the same plan screen the "set up a plan" button
                    // uses. Adding an exercise and editing one are the same job, and a
                    // second screen that only added would have to answer "add to what?".
                    IconButton(onClick = onSetUpPlan) {
                        Icon(
                            painterResource(R.drawable.ic_edit),
                            contentDescription = stringResource(R.string.action_edit_plan),
                        )
                    }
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
                    Column(
                        Modifier.padding(top = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.home_no_plan), style = MaterialTheme.typography.bodyLarge)
                        FilledTonalButton(onClick = onSetUpPlan) { Text(stringResource(R.string.action_set_up_plan)) }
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
    val def = Exercises.byId(progress.item.exerciseId) ?: return
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The moving figure on the card itself, so the patient can see which
            // exercise this is before tapping it, not only once they are inside it.
            DemoThumbnail(def)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(def.nameRes), style = MaterialTheme.typography.titleMedium)
                if (def.oneSided) Text(stringResource(sideLabel(progress.item.side)))
                Text(stringResource(R.string.plan_item_summary, progress.item.sets, progress.item.repsPerSet, progress.item.timesPerDay))
                Text(stringResource(R.string.session_done_today, progress.done, progress.item.timesPerDay), style = MaterialTheme.typography.titleSmall)
            }
            if (progress.finished) {
                Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.cd_done), tint = StatusColors.good)
            }
        }
    }
}

/** One thing somebody can go and record, named plainly and nothing else. */
@Composable
private fun ActivityRow(type: ActivityType, onPick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onPick)) {
        Text(
            stringResource(activityLabel(type)),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

/** The magnifying glass in a top bar, which turns the search field on and off. */
@Composable
private fun SearchAction(searching: Boolean, onChange: (Boolean) -> Unit) {
    IconButton(onClick = { onChange(!searching) }) {
        Icon(
            painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
            contentDescription = stringResource(R.string.action_search),
        )
    }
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
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(stringResource(hintRes)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
