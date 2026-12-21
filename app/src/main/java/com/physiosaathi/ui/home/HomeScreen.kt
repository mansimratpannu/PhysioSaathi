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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.physiosaathi.domain.BarBadges
import com.physiosaathi.domain.Level
import com.physiosaathi.ui.history.levelName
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
                    // The level sits first, then the flame, then the bell, so the two
                    // figures the patient checks most are always beside the bell.
                    LevelBadge(level = state.level, onClick = { onNavigate(Routes.PROFILE) })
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

            // A doctor's suggestion waiting for a decision outranks everything below
            // it except the greeting: it is the one thing on Home that asks the
            // patient to decide something.
            com.physiosaathi.ui.caregiver.ProposalBanner(
                onOpen = {
                    onNavigate(
                        Routes.settingsSection(
                            com.physiosaathi.ui.settings.SettingsSection.FAMILY.name,
                        ),
                    )
                },
            )

            // Ask for notifications once there is a plan to be reminded about.
            val notifications = rememberNotificationPermission()
            if (state.hasPlan && !notifications.granted) {
                WarningCard(stringResource(R.string.home_reminders_off), stringResource(R.string.action_allow_notifications), notifications.request)
            }

            // What to do next comes before the readings: a patient opening the app
            // usually wants the next exercise, not four numbers about today.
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
                        // Gentle catch-up, once a dose is an hour past its time: ask
                        // whether it was taken, never tell them to take it late.
                        val missed = com.physiosaathi.domain.MissedDoses.missed(
                            state.doses,
                            java.time.LocalTime.now().let { it.hour * 60 + it.minute },
                        )
                        if (missed.isNotEmpty()) {
                            Text(
                                stringResource(R.string.med_missed_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = StatusColors.brand,
                                fontWeight = FontWeight.Bold,
                            )
                            missed.forEach { slot ->
                                Text(
                                    stringResource(
                                        R.string.med_missed_line,
                                        com.physiosaathi.ui.components.formatTimeOfDay(slot.timeOfDay),
                                        slot.medicine.name,
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                            Text(stringResource(R.string.med_missed_detail), style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(stringResource(R.string.med_tap_hint), style = MaterialTheme.typography.bodyMedium)
                        state.doses.forEach { slot -> DoseRow(slot) { viewModel.toggleDose(slot) } }
                    }
                }
            }

            // The doctor's report. It had no entry point at all for a while -- the screen
            // existed and nothing reached it -- so it lives here, under today's plan,
            // where a patient preparing for a visit would look.
            FilledTonalButton(
                onClick = { onNavigate(Routes.REPORT) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(stringResource(R.string.nav_report), style = MaterialTheme.typography.titleMedium)
            }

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
 * Always there, zero included, so the patient can see where they stand at a glance. At zero
 * the flame is drawn in a quiet grey rather than the warm orange: on somebody's first morning
 * a bright "0" would read as a reproach for not having used an app they have just installed,
 * while a grey one only says "nothing yet". The colour arrives with the first day.
 *
 * The number sits inside the flame rather than beside it, so the whole thing stays one glyph
 * at a glance. Past 99 it reads "99+" -- four digits inside a flame is unreadable, and anybody
 * on a hundred-day streak is not counting any more.
 */
@Composable
private fun StreakFlame(days: Int) {
    val number = BarBadges.streakNumber(days)
    val shown = number?.toString() ?: stringResource(R.string.home_streak_many)
    val lit = days > 0
    val description = if (lit) {
        pluralStringResource(R.plurals.home_streak, days, days)
    } else {
        stringResource(R.string.home_streak_none)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(end = 4.dp)
            .size(40.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Icon(
            painterResource(R.drawable.ic_streak_flame),
            contentDescription = null,
            tint = if (lit) StatusColors.streak else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        // Nudged down: the flame's wide part is below its middle, so centred text floats.
        Text(
            shown,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (lit) StatusColors.onStreak else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/**
 * The level, as a small pill beside the streak: an award ribbon and "Lvl 3".
 *
 * Up in the bar rather than only on the progress screens because it is the one figure that
 * says how far somebody has come altogether, and the patient wanted it in view every time
 * the app opens. Tapping it goes to their details, where the level card explains how far it
 * is to the next one.
 *
 * Read out whole ("Level 3, Steady") and laid out on one line, so large text makes the pill
 * wider instead of breaking "Lvl" and the number onto two lines.
 */
@Composable
private fun LevelBadge(level: Level, onClick: () -> Unit) {
    val description = stringResource(
        R.string.home_level_badge,
        level.number,
        stringResource(levelName(level)),
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.padding(end = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clearAndSetSemantics { contentDescription = description },
        ) {
            Icon(
                painterResource(R.drawable.ic_award),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                stringResource(R.string.level_short, level.number),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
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
