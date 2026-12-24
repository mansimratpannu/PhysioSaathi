package com.physiosaathi.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.BarBadges
import com.physiosaathi.domain.Level
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.CircleIconButton
import com.physiosaathi.ui.components.InitialBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.WarningCard
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.history.levelName
import com.physiosaathi.ui.medicines.DoseRow
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import com.physiosaathi.ui.caregiver.HomeNotices
import com.physiosaathi.ui.plan.NoDoctorPlan
import com.physiosaathi.ui.settings.SettingsSection
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.MissedDoses
import com.physiosaathi.ui.components.formatTimeOfDay
import java.time.LocalTime

/** Home: what the doctor has asked for today, and nothing else. The streak sits up in the bar. */
@Composable
fun HomeScreen(
    onNavigate: (String) -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            HomeHeader(
                name = state.patientName,
                level = state.level,
                streakDays = state.streakDays,
                onProfile = { onNavigate(Routes.PROFILE) },
                onNotifications = { onNavigate(Routes.NOTIFICATIONS) },
            )
        },
        bottomBar = { PhysioTabBar(BottomTab.HOME, onNavigate = onNavigate) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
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

            // What the doctor has to say outranks everything below it except the greeting.
            HomeNotices(
                onOpenRequests = { onNavigate(Routes.settingsSection(SettingsSection.DOCTOR.name)) },
                onOpenPlan = { onNavigate(Routes.PLAN) },
            )

            // Ask for notifications once there is a plan to be reminded about.
            val notifications = rememberNotificationPermission()
            if (state.hasPlan && !notifications.granted) {
                WarningCard(stringResource(R.string.home_reminders_off), stringResource(R.string.action_allow_notifications), notifications.request)
            }

            val open = { progress: ExerciseProgress ->
                onNavigate(
                    Routes.exerciseDetail(
                        exerciseId = progress.item.exerciseId,
                        side = progress.item.side,
                        repsPerSet = progress.item.repsPerSet,
                        sets = progress.item.sets,
                        planItemId = progress.item.id,
                    ),
                )
            }
            when {
                state.loading -> Unit
                state.hasPlan -> {
                    if (state.allDone) AllDoneCard()
                    // "Resume" once some of today's plan is behind them, "Start" before that.
                    state.nextExercise?.let { NextExerciseCard(it, started = state.doneToday > 0, onStart = { open(it) }) }
                    // A list of one would only repeat the card above it.
                    if (state.exercises.size > 1 || (state.nextExercise == null && state.exercises.isNotEmpty())) {
                        TodayExercises(state.exercises, open)
                    }
                }
                // A plan that is only a note, or whose exercises need a newer app: it says so there.
                state.hasDoctorPlan -> PlanWithNothingToday(onOpenPlan = { onNavigate(Routes.PLAN) })
                else -> NoDoctorPlan(state.shareId)
            }

            // Today's medicines with check marks, on days that have any.
            if (state.doses.isNotEmpty()) {
                Panel {
                    Text(stringResource(R.string.home_today_medicines), style = MaterialTheme.typography.titleMedium)
                    // Gentle catch-up, once a dose is an hour past its time: ask
                    // whether it was taken, never tell them to take it late.
                    val missed = MissedDoses.missed(
                        state.doses,
                        LocalTime.now().let { it.hour * 60 + it.minute },
                    )
                    if (missed.isNotEmpty()) {
                        Text(
                            stringResource(R.string.med_missed_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = StatusColors.caution,
                            fontWeight = FontWeight.Bold,
                        )
                        missed.forEach { slot ->
                            Text(
                                stringResource(
                                    R.string.med_missed_line,
                                    formatTimeOfDay(slot.timeOfDay),
                                    slot.medicine.name,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        Text(stringResource(R.string.med_missed_detail), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        stringResource(R.string.med_tap_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.doses.forEach { slot -> DoseRow(slot) { viewModel.toggleDose(slot) } }
                }
            }

            // The next visit, and the report to take to it: one thought, so one card.
            VisitCard(state.nextVisit, onReport = { onNavigate(Routes.REPORT) })

            // Last, because it is about the days behind them rather than this one. Steps,
            // calories and the charts are on Progress: they are not what the doctor asked for.
            if (state.hasPlan) StreakCard(state.streakDays, state.week)
        }
    }
}

/**
 * The top of Home: who this is, what day it is and how far they have come.
 *
 * The app's name used to sit here. It is on the splash screen and under the icon, and a person
 * already inside the app is better served by today's date than by being told which app it is.
 */
@Composable
private fun HomeHeader(
    name: String,
    level: Level,
    streakDays: Int,
    onProfile: () -> Unit,
    onNotifications: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val profile = stringResource(R.string.nav_profile)
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        InitialBadge(
            name,
            size = 48.dp,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onProfile)
                .clearAndSetSemantics {
                    contentDescription = profile
                    role = Role.Button
                    onClick { onProfile(); true }
                },
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, d MMM", locale)),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LevelBadge(level, onProfile)
        }
        // The flame is a glance rather than something to read, which is why it sits up here even
        // though the streak card below says the same number at length.
        StreakFlame(streakDays)
        CircleIconButton(R.drawable.ic_notifications, stringResource(R.string.nav_notifications), onNotifications)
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
            .size(40.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Icon(
            painterResource(R.drawable.ic_streak_flame),
            contentDescription = null,
            tint = if (lit) StatusColors.streak else MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.size(40.dp),
        )
        // Nudged down: the flame's wide part is below its middle, so centred text floats.
        Text(
            shown,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (lit) StatusColors.onStreak else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/**
 * The level, under the date: an award ribbon and "Lvl 3".
 *
 * Up here rather than only on the progress screens because it is the one figure that says how
 * far somebody has come altogether, and the patient wanted it in view every time the app opens.
 * Tapping it goes to their details, where the level card explains how far it is to the next one.
 *
 * Read out whole ("Level 3, Steady") and laid out on one line, so large text makes it wider
 * instead of breaking "Lvl" and the number onto two lines.
 */
@Composable
private fun LevelBadge(level: Level, onClick: () -> Unit) {
    val description = stringResource(
        R.string.home_level_badge,
        level.number,
        stringResource(levelName(level)),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                onClick { onClick(); true }
            },
    ) {
        Icon(
            painterResource(R.drawable.ic_award),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(R.string.level_short, level.number),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}
