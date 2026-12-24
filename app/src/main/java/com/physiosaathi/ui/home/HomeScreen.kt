package com.physiosaathi.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Color
import com.physiosaathi.R
import com.physiosaathi.domain.BarBadges
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Level
import com.physiosaathi.ui.caregiver.HomeNotices
import com.physiosaathi.ui.components.CircleIconButton
import com.physiosaathi.ui.components.InitialBadge
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.TabBarSpace
import com.physiosaathi.ui.components.WarningCard
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.history.levelName
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.plan.NoDoctorPlan
import com.physiosaathi.ui.settings.SettingsSection
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
                affirmation = stringResource(state.affirmation),
                onProfile = { onNavigate(Routes.PROFILE) },
                onNotifications = { onNavigate(Routes.NOTIFICATIONS) },
            )
        },
        bottomBar = { TabBarSpace() },
    ) { padding ->
        ScreenColumn(padding) {
            TodayLine(state.level, state.streakDays, onLevel = { onNavigate(Routes.PROFILE) })

            // What the doctor has to say outranks everything below it except the greeting.
            HomeNotices(
                onOpenRequests = { onNavigate(Routes.settingsSection(SettingsSection.DOCTOR.name)) },
                onOpenPlan = { onNavigate(Routes.PLAN) },
            )

            val open = { progress: ExerciseProgress ->
                onNavigate(
                    Routes.exerciseDetail(
                        exerciseId = progress.item.exerciseId,
                        side = progress.item.side,
                        repsPerSet = progress.item.repsPerSet,
                        sets = progress.item.sets,
                        planItemId = progress.item.id,
                        holdSeconds = progress.item.holdSeconds,
                    ),
                )
            }
            when {
                state.loading -> Unit
                state.hasPlan -> {
                    if (state.allDone) AllDoneCard()
                    // "Resume" once some of today's plan is behind them, "Start" before that.
                    state.nextExercise?.let { NextExerciseCard(it, state.doneToday, state.plannedToday, onStart = { open(it) }) }
                    // A list of one would only repeat the card above it.
                    if (state.exercises.size > 1 || (state.nextExercise == null && state.exercises.isNotEmpty())) {
                        TodayExercises(state.exercises, open)
                    }
                }
                // A plan that is only a note, or whose exercises need a newer app: it says so there.
                state.hasDoctorPlan -> PlanWithNothingToday(onOpenPlan = { onNavigate(Routes.PLAN) })
                else -> NoDoctorPlan(state.shareId)
            }

            // Ask for notifications once there is a plan to be reminded about. Under the day's
            // exercises: it is worth asking for, but it is not what they opened the app to do.
            val notifications = rememberNotificationPermission()
            if (state.hasPlan && !notifications.granted) {
                WarningCard(stringResource(R.string.home_reminders_off), stringResource(R.string.action_allow_notifications), notifications.request)
            }

            // Today's medicines with check marks, on days that have any.
            if (state.doses.isNotEmpty()) {
                TodayMedicines(state.doses, onToggle = viewModel::toggleDose)
            }

            ReportRow(state.nextVisit, onReport = { onNavigate(Routes.REPORT) })
        }
    }
}

/**
 * The top of Home: who this is, with a word about how today is going.
 *
 * The affirmation is the small line and the name the large one. As one sentence at headline size it
 * took two lines of the screen, and the longer the name the more it looked like a mistake. Which
 * affirmation shows is earned, never random: see Affirmations.
 */
@Composable
private fun HomeHeader(name: String, affirmation: String, onProfile: () -> Unit, onNotifications: () -> Unit) {
    val profile = stringResource(R.string.nav_profile)
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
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
        Column(Modifier.weight(1f)) {
            if (name.isNotBlank()) {
                Text(
                    affirmation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                name.ifBlank { affirmation },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CircleIconButton(R.drawable.ic_notifications, stringResource(R.string.nav_notifications), onNotifications)
    }
}

/** What day it is, and how far they have come: one quiet line, not a row of badges. */
@Composable
private fun TodayLine(level: Level, streakDays: Int, onLevel: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        LevelBadge(level, onLevel)
        // A glance rather than something to read. The days behind it are on Progress.
        Streak(streakDays)
    }
}

/**
 * The streak: a flame and the number of days beside it.
 *
 * Always there, zero included, so the patient can see where they stand at a glance. At zero the
 * flame is a quiet grey: on somebody's first morning a bright "0" would read as a reproach for not
 * having used an app they have just installed. The colour arrives with the first day.
 */
@Composable
private fun Streak(days: Int) {
    val shown = BarBadges.streakNumber(days)?.toString() ?: stringResource(R.string.home_streak_many)
    val description = if (days > 0) pluralStringResource(R.plurals.home_streak, days, days) else stringResource(R.string.home_streak_none)
    SmallFact(
        R.drawable.ic_streak_flame,
        shown,
        tint = if (days > 0) StatusColors.streak else MaterialTheme.colorScheme.outline,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    )
}

/**
 * The level: an award ribbon and "Lvl 3".
 *
 * On Home rather than only on the progress screens because it is the one figure that says how far
 * somebody has come altogether, and the patient wanted it in view every time the app opens. Tapping
 * it goes to their details, where the level card explains how far it is to the next one.
 */
@Composable
private fun LevelBadge(level: Level, onClick: () -> Unit) {
    val description = stringResource(R.string.home_level_badge, level.number, stringResource(levelName(level)))
    SmallFact(
        R.drawable.ic_award,
        stringResource(R.string.level_short, level.number),
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                onClick { onClick(); true }
            },
    )
}

/** An icon and a figure on one line, so that large text makes it wider instead of breaking it. */
@Composable
private fun SmallFact(@DrawableRes icon: Int, text: String, tint: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
    }
}
