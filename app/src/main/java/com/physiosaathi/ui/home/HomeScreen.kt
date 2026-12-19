package com.physiosaathi.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.history.ProgressContent
import com.physiosaathi.ui.medicines.DoseRow
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.settings.WarningCard
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.util.VisitStatus

/** Home: greeting, today's plan and the main buttons. The streak sits up in the bar. */
@Composable
fun HomeScreen(
    onNavigate: (String) -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            PhysioTopBar(
                title = stringResource(R.string.app_name),
                // The patient's own details, first thing on the left. Settings now lives in the
                // bar along the bottom, so this corner was free for the thing that is theirs.
                navigationIcon = {
                    IconButton(onClick = { onNavigate(Routes.PROFILE) }) {
                        Icon(
                            painterResource(R.drawable.ic_profile),
                            contentDescription = stringResource(R.string.nav_profile),
                        )
                    }
                },
                actions = {
                    // The bell, where the reminders are listed. It took the flame's place:
                    // the streak has a card of its own on this screen now, and the same
                    // number twice on one screen is one of them too many.
                    IconButton(onClick = { onNavigate(Routes.NOTIFICATIONS) }) {
                        Icon(
                            painterResource(R.drawable.ic_notifications),
                            contentDescription = stringResource(R.string.nav_notifications),
                        )
                    }
                },
            )
        },
        bottomBar = { PhysioTabBar(BottomTab.HOME, onNavigate = onNavigate) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // The affirmation first, large, then the greeting under it. Earned, never random:
            // see Affirmations for why this is a rule rather than a list to pick from.
            Text(
                stringResource(state.affirmation),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.home_greeting, state.patientName),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Ask for notifications once there is a plan to be reminded about.
            val notifications = rememberNotificationPermission()
            if (state.hasPlan && !notifications.granted) {
                WarningCard(stringResource(R.string.home_reminders_off), stringResource(R.string.action_allow_notifications), notifications.request)
            }

            // Streak, then accuracy, then the one button that starts an exercise. This
            // order is the one asked for, and it reads as a sentence: how you have been
            // doing, how well you have been doing it, and what to do next.
            StreakCard(state.streakDays, state.week)

            // Hidden entirely until the camera has watched something. A patient who has
            // never switched it on has not been measured, and a card saying so would only
            // be an empty box on the busiest screen in the app.
            state.accuracy?.let { AccuracyCard(it) }

            ResumeCard(
                next = state.nextExercise,
                hasPlan = state.hasPlan,
                // "Resume" once some of today's plan is behind them, "Start" before that.
                started = state.doneToday > 0,
                onStart = { progress ->
                    onNavigate(
                        Routes.session(
                            exerciseId = progress.item.exerciseId,
                            side = progress.item.side,
                            repsPerSet = progress.item.repsPerSet,
                            sets = progress.item.sets,
                            planItemId = progress.item.id,
                        ),
                    )
                },
                onSetUpPlan = { onNavigate(Routes.PLAN) },
            )

            // The steps card: the figure most people open the app to see.
            StepsCard(
                stepsToday = state.stepsToday,
                stepGoal = state.stepGoal,
            )

            // Nothing between the steps card and the day's list. The distance, the day's
            // percentage and the three progress bars all restated what the steps card and
            // the calendar below already say, and a column of near-identical figures is
            // harder to read than any one of them alone.

            // Today's plan with check marks.
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // No "set up a plan" prompt and no "all done" line here any more: the
                    // card above says both, and two of each on one screen is one too many.
                    // Today's exercises are NOT listed here. They are the Exercises tab's
                    // whole job, and the headline above already says how the day is going.
                    // Two lists of the same thing meant two places to keep in step.
                    // No walking rows here. The steps card at the top of this page already
                    // says how far they have walked today against the goal, and saying it
                    // twice on one screen only invites the two to disagree.
                    if (state.doses.isNotEmpty()) {
                        Text(stringResource(R.string.home_today_medicines), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.med_tap_hint), style = MaterialTheme.typography.bodyMedium)
                        state.doses.forEach { slot -> DoseRow(slot) { viewModel.toggleDose(slot) } }
                    }
                }
            }

            // No shortcut tiles. Exercises and My plan are in the bottom bar, walking and
            // running moved to Exercises, and progress is drawn below rather than linked to.
            // NOTE: the doctor's report has no entry point anywhere in the app after this --
            // the screen still exists and nothing reaches it. It needs a home.

            // Progress used to be a button to its own screen. It is the page itself now: the
            // calendar, the streak and the charts, drawn here. Home already scrolls, so this
            // adds length rather than a tap.
            // Progress lives in its own tab, not here.
        }
    }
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


/**
 * The streak: a flame with the number of days inside it.
 *
 * Hidden entirely at zero. A flame showing "0" on somebody's first morning is a reproach for
 * not having used an app they have just installed.
 *
 * The number sits inside the flame rather than beside it, so the whole thing stays one glyph
 * at a glance. Past 99 it reads "99+" -- four digits inside a flame is unreadable, and anybody
 * on a hundred-day streak is not counting any more.
 */
@Composable
private fun StreakFlame(days: Int) {
    if (days <= 0) return

    val shown = if (days > 99) stringResource(R.string.home_streak_many) else days.toString()
    val description = pluralStringResource(R.plurals.home_streak, days, days)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(end = 4.dp)
            .size(40.dp)
            .semantics { contentDescription = description },
    ) {
        Icon(
            painterResource(R.drawable.ic_streak_flame),
            contentDescription = null,
            tint = StatusColors.streak,
            modifier = Modifier.size(40.dp),
        )
        // Nudged down: the flame's wide part is below its middle, so centred text floats.
        Text(
            shown,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = StatusColors.onStreak,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}
