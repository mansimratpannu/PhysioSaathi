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
 * The Exercises tab: what the patient is meant to do today, and a way to work out what that
 * should be if they do not know.
 *
 * It used to end with a practice list of every exercise in the app, startable with one tap
 * and counted towards nothing. That is gone. A patient opening this tab is looking for what
 * they have been asked to do, and a second list of everything else only made it harder to
 * find -- anything worth repeating belongs in the plan, where it is counted.
 *
 * [onStart] receives the session route to open.
 */
@Composable
fun ExercisePickerScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onStart: (String) -> Unit,
    onSetUpPlan: () -> Unit,
    onAskAdvisor: () -> Unit,
    onWalkOrRun: () -> Unit,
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
            // Walking and running are exercise too, and this is where somebody comes to do
            // some. It was a tile on Home, which is where people looked for it last.
            item {
                FilledTonalButton(
                    onClick = onWalkOrRun,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                ) { Text(stringResource(R.string.nav_walk)) }
            }

            // For the patient who does not know what they should be doing. It sits under the
            // plan rather than above it: somebody with exercises waiting should see those first.
            item {
                OutlinedButton(
                    onClick = onAskAdvisor,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp),
                ) { Text(stringResource(R.string.add_sheet_advisor)) }
            }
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

