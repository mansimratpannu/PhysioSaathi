package com.physiosaathi.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.platform.LocalConfiguration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.physiosaathi.R
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.history.ProgressContent
import com.physiosaathi.ui.medicines.DoseRow
import com.physiosaathi.ui.components.CardArt
import com.physiosaathi.ui.components.cardArt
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
                    // The streak as a flame with the count inside it, then the bell. The
                    // flame is a glance rather than something to read, which is why it sits
                    // up here even though the streak card below says the same number at
                    // length: one is for noticing on the way past, the other for reading.
                    // It draws nothing at all on a streak of zero.
                    StreakFlame(days = state.streakDays)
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
            // The affirmation with the name on the end of it, as one line. There was a
            // "Hello, <name>" underneath; it was a second greeting saying less than the
            // first, and two of them stacked made the top of the screen a preamble to get
            // past. Every affirmation is written without end punctuation precisely so a
            // name can follow it: "Welcome back, Mansimrat", "Let's get going, Mansimrat".
            //
            // Earned, never random: see Affirmations for why which one shows is a rule
            // rather than a list to pick from.
            Text(
                if (state.patientName.isBlank()) {
                    stringResource(state.affirmation)
                } else {
                    stringResource(
                        R.string.home_affirmation_named,
                        stringResource(state.affirmation),
                        state.patientName,
                    )
                },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )

            // Ask for notifications once there is a plan to be reminded about.
            val notifications = rememberNotificationPermission()
            if (state.hasPlan && !notifications.granted) {
                WarningCard(stringResource(R.string.home_reminders_off), stringResource(R.string.action_allow_notifications), notifications.request)
            }

            // Everything measured about today, in one titled block of equal tiles.
            //
            // Grouped rather than listed one per row because they are the same KIND of thing:
            // four readings taken today, which belong together under one heading and can be
            // compared at a glance. Anything that asks the patient to DO something -- start an
            // exercise, look at the week -- stays below, in cards of its own size.
            //
            // The tiles are built as a list and chunked two to a row, so a tile that has
            // nothing to show (accuracy before the camera has ever watched, medicines on a day
            // with no doses) drops out and the rest close up, instead of leaving a hole.
            val tiles = buildList<@Composable (Modifier) -> Unit> {
                add { m ->
                    StepsCard(
                        stepsToday = state.stepsToday,
                        stepGoal = state.stepGoal,
                        modifier = m,
                    )
                }
                // Hidden entirely until the camera has watched something: a patient who has
                // never switched it on has not been measured, and an empty box would say less
                // than nothing.
                state.accuracy?.let { accuracy -> add { m -> AccuracyCard(accuracy, m) } }
                add { m -> CaloriesCard(state.caloriesToday, m) }
                // Always present, unlike accuracy. Accuracy with nothing behind it is a
                // measurement that was never taken; medicines with nothing behind them is a
                // list nobody has filled in yet, and hiding it hides the way to fill it.
                add { m ->
                    MedsCard(
                        taken = state.doses.count { it.taken },
                        total = state.doses.size,
                        onOpen = { onNavigate(Routes.MEDICINES) },
                        modifier = m,
                    )
                }
            }

            HealthOverviewHeader(nextVisit = state.nextVisit)

            // IntrinsicSize.Min so tiles in a row are the height of the taller one. Without it
            // a caption that wraps on one and not the other leaves two boxes of visibly
            // different heights sitting side by side.
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles.chunked(2).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
                        // An odd one out keeps its half of the row rather than stretching to
                        // twice the width of the tiles above it.
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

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

            // The streak last: the week behind them, under what they are doing today.
            StreakCard(state.streakDays, state.week)

            // Nothing between the steps card and the day's list. The distance, the day's
            // percentage and the three progress bars all restated what the steps card and
            // the calendar below already say, and a column of near-identical figures is
            // harder to read than any one of them alone.

            // Today's plan with check marks.
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.cardArt(CardArt.PLAN).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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

/**
 * "Health overview" on the left, the next appointment on the right.
 *
 * The appointment was taken off the home screen as a card of its own, because a whole card
 * for one date pushed everything else down. A date in the corner of a heading is the same
 * fact at the size it deserves, and it disappears when there is no appointment entered rather
 * than sitting there saying "not set".
 *
 * Shown as the date rather than "in 5 days": somebody checking this is usually deciding
 * whether today's exercises still matter before a visit, and a date answers that without
 * arithmetic.
 */
@Composable
private fun HealthOverviewHeader(nextVisit: LocalDate?) {
    // LocalConfiguration, not Locale.getDefault(): the latter is not observed by composition,
    // so the date would keep the old language until the screen was rebuilt.
    val locale = LocalConfiguration.current.locales[0]
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.home_overview_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (nextVisit != null) {
            Text(
                stringResource(
                    R.string.home_overview_visit,
                    nextVisit.format(
                        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale),
                    ),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
