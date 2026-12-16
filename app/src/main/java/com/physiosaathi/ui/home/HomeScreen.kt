package com.physiosaathi.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.medicines.DoseRow
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.settings.WarningCard
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.util.VisitStatus

/** Home: greeting, next visit, streak, today's plan and the main buttons. */
@Composable
fun HomeScreen(
    onNavigate: (String) -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            PhysioTopBar(title = stringResource(R.string.app_name), actions = {
                IconButton(onClick = { onNavigate(Routes.SETTINGS) }) {
                    Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.nav_settings))
                }
            })
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.home_greeting, state.patientName), style = MaterialTheme.typography.headlineSmall)

            // Ask for notifications once there is a plan to be reminded about.
            val notifications = rememberNotificationPermission()
            if (state.hasPlan && !notifications.granted) {
                WarningCard(stringResource(R.string.home_reminders_off), stringResource(R.string.action_allow_notifications), notifications.request)
            }

            // Next visit + streak, side by side.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InfoCard(text = visitText(state.visit), modifier = Modifier.weight(1f))
                InfoCard(
                    text = pluralStringResource(R.plurals.home_streak, state.streakDays, state.streakDays),
                    modifier = Modifier.weight(1f),
                )
            }

            // Today's plan with check marks.
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!state.loading && !state.hasPlan) {
                        Text(stringResource(R.string.home_no_plan))
                        FilledTonalButton(onClick = { onNavigate(Routes.PLAN) }) { Text(stringResource(R.string.action_set_up_plan)) }
                    }
                    if (state.allDone) {
                        Text(stringResource(R.string.home_all_done), style = MaterialTheme.typography.titleMedium, color = StatusColors.good)
                    }
                    if (state.exercises.isNotEmpty()) {
                        Text(stringResource(R.string.home_today_exercises), style = MaterialTheme.typography.titleMedium)
                        state.exercises.forEach { p ->
                            val def = Exercises.byId(p.item.exerciseId)
                            CheckRow(
                                text = def?.let { stringResource(it.nameRes) }.orEmpty(),
                                detail = stringResource(R.string.session_done_today, p.done, p.item.timesPerDay),
                                done = p.finished,
                            )
                        }
                    }
                    // Shown every day, not only on days something was recorded: the phone has
                    // been counting anyway, and a total that appears only sometimes reads as
                    // though the app had stopped working.
                    Text(stringResource(R.string.walk_today), style = MaterialTheme.typography.titleMedium)
                    CheckRow(
                        text = stringResource(R.string.walk_all_day_title),
                        detail = stringResource(R.string.walk_all_day_steps, state.stepsToday, state.stepGoal),
                        done = state.stepsToday >= state.stepGoal,
                    )
                    if (!state.walkToday.isEmpty) {
                        CheckRow(
                            text = stringResource(R.string.nav_walk),
                            detail = stringResource(R.string.walk_goal_progress, state.walkToday.steps, state.stepGoal),
                            done = state.walkToday.goalMet(state.stepGoal),
                        )
                    }
                    if (state.doses.isNotEmpty()) {
                        Text(stringResource(R.string.home_today_medicines), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.med_tap_hint), style = MaterialTheme.typography.bodyMedium)
                        state.doses.forEach { slot -> DoseRow(slot) { viewModel.toggleDose(slot) } }
                    }
                }
            }

            Button(onClick = { onNavigate(Routes.EXERCISE_PICKER) }, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text(stringResource(R.string.action_start_exercise), style = MaterialTheme.typography.titleMedium)
            }

            // Shortcuts to the other screens.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NavTile(stringResource(R.string.nav_medicines), Modifier.weight(1f)) { onNavigate(Routes.MEDICINES) }
                NavTile(stringResource(R.string.nav_plan), Modifier.weight(1f)) { onNavigate(Routes.PLAN) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NavTile(stringResource(R.string.nav_history), Modifier.weight(1f)) { onNavigate(Routes.HISTORY) }
                NavTile(stringResource(R.string.nav_report), Modifier.weight(1f)) { onNavigate(Routes.REPORT) }
            }
            NavTile(stringResource(R.string.nav_walk), Modifier.fillMaxWidth()) { onNavigate(Routes.WALK) }
            // Full width because the label is a question, and it wraps to three lines in Punjabi.
            NavTile(stringResource(R.string.nav_advisor), Modifier.fillMaxWidth()) { onNavigate(Routes.ADVISOR) }
        }
    }
}

@Composable
private fun visitText(visit: VisitStatus): String = when (visit) {
    VisitStatus.NotSet -> stringResource(R.string.home_visit_not_set)
    VisitStatus.Today -> stringResource(R.string.home_visit_today)
    VisitStatus.Passed -> stringResource(R.string.home_visit_passed)
    is VisitStatus.InDays -> pluralStringResource(R.plurals.home_visit_in_days, visit.days, visit.days)
}

/** One line of today's plan: name, detail, and a green check mark when done. */
@Composable
private fun CheckRow(text: String, detail: String, done: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (done) Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.cd_done), tint = StatusColors.good)
    }
}

@Composable
private fun InfoCard(text: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun NavTile(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(72.dp)) {
        Text(label, textAlign = TextAlign.Center)
    }
}
