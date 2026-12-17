package com.physiosaathi.ui.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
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

/**
 * "Start exercise": today's planned exercises first, then a practice list of all exercises.
 * [onStart] receives the session route to open.
 */
@Composable
fun ExercisePickerScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onStart: (String) -> Unit,
    onSetUpPlan: () -> Unit,
    viewModel: ExercisePickerViewModel = viewModel(factory = ExercisePickerViewModel.Factory),
) {
    val today by viewModel.today.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.session_choose_exercise), onBack = onBack) },
        bottomBar = { PhysioTabBar(BottomTab.EXERCISES, onNavigate = onTab) },
    ) { padding ->
        val planned = today ?: return@Scaffold   // still loading
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(stringResource(R.string.session_today_plan), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp)) }
            if (planned.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.home_no_plan), style = MaterialTheme.typography.bodyLarge)
                        FilledTonalButton(onClick = onSetUpPlan) { Text(stringResource(R.string.action_set_up_plan)) }
                    }
                }
            }
            items(planned, key = { it.item.id }) { progress ->
                PlannedCard(progress) {
                    val p = progress.item
                    onStart(Routes.session(p.exerciseId, p.side, p.repsPerSet, p.sets, p.id))
                }
            }
            item { Text(stringResource(R.string.session_practice), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp)) }
            items(Exercises.ALL, key = { it.id }) { exercise ->
                PracticeCard(exercise) { side ->
                    onStart(Routes.session(exercise.id, side, SessionViewModel.DEFAULT_REPS, sets = 1))
                }
            }
            item { Text("", Modifier.padding(bottom = 16.dp)) }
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
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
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

@Composable
private fun PracticeCard(exercise: ExerciseDefinition, onStart: (Side) -> Unit) {
    var side by rememberSaveable { mutableStateOf(if (exercise.oneSided) Side.LEFT else Side.EITHER) }
    Card(Modifier.fillMaxWidth().clickable { onStart(side) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(exercise.nameRes), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (exercise.cameraView == CameraView.SIDE) R.string.camera_hint_side else R.string.camera_hint_front))
            if (exercise.oneSided) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Side.LEFT, Side.RIGHT).forEach { s ->
                        FilterChip(selected = side == s, onClick = { side = s }, label = { Text(stringResource(sideLabel(s))) })
                    }
                }
            }
        }
    }
}
