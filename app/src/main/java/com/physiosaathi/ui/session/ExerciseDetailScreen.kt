package com.physiosaathi.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.CardArt
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.cardArt
import com.physiosaathi.ui.theme.StatusColors
import kotlinx.coroutines.delay

/**
 * One exercise, opened by tapping it, with the Start button that was previously the whole
 * interaction.
 *
 * Tapping an exercise used to go straight into the camera. That is a lot to walk into: the
 * patient had not been told what the movement is, why it was given to them, how many they
 * were about to do, or how long it would take, and the only way to find out was to start and
 * then back out. This page is that missing step.
 *
 * WHAT THE DESIGN ASKED FOR AND WHAT THIS APP CAN HONESTLY SHOW. The layout follows the one
 * supplied: pill tabs, a timer card, a large media card with a play button on it, and a strip
 * of figures underneath. Three things in that design the app has no way to produce, and
 * inventing them would have been worse than leaving them out:
 *
 *  - A HEART RATE ("102 bpm"). There is no heart rate sensor and no wearable paired. A number
 *    here would be decoration shaped like a medical reading, in an app patients may show to a
 *    physiotherapist. The third figure is the estimated length of the work instead, which the
 *    app can actually work out.
 *  - A PHOTO OR VIDEO of the movement, and the scrubber under it. There are no exercise clips
 *    in this app and no anatomy illustrations. The hero card is the body part it treats,
 *    named, over the artwork from [CardArt]; the play button on it does what the play button
 *    in the design does.
 *  - CALORIES without a body weight. Already true of the session screen, and handled the same
 *    way here: a dash, not a guess.
 *
 * Every figure shown is either stored or derived from something stored.
 */
@Composable
fun ExerciseDetailScreen(
    exerciseId: String,
    side: Side,
    repsPerSet: Int,
    sets: Int,
    onStart: () -> Unit,
    onEditPlan: () -> Unit,
    onBack: () -> Unit,
    viewModel: ExerciseDetailViewModel = viewModel(
        factory = ExerciseDetailViewModel.factory(exerciseId),
    ),
) {
    val exercise = remember(exerciseId) { Exercises.byId(exerciseId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(DetailTab.PRACTISE) }

    // The Timer tab's countdown lives here, not in the tab: looking at the instructions
    // while resting must not reset the rest, and the beep at the end must still arrive.
    // It starts at the rest the plan intends between sets, and can be adjusted for a
    // hold or a longer breather.
    var timerSeconds by rememberSaveable {
        mutableIntStateOf(com.physiosaathi.domain.Exercising.REST_SECONDS)
    }
    var timerLeft by rememberSaveable {
        mutableIntStateOf(com.physiosaathi.domain.Exercising.REST_SECONDS)
    }
    var timerRunning by rememberSaveable { mutableStateOf(false) }
    val sounds = rememberSessionSounds(state.soundOn)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(timerRunning) {
        while (timerRunning && timerLeft > 0) {
            delay(1_000L)
            if (!timerRunning) break
            timerLeft -= 1
            if (timerLeft == 0) {
                timerRunning = false
                // The same "set done" note the session uses, plus a buzz for a phone
                // in a pocket. Sound still obeys the Settings switch.
                sounds.setDone()
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }

    Scaffold(
        topBar = {
            PhysioTopBar(
                title = com.physiosaathi.domain.CustomExercise.nameOf(exerciseId)
                    ?: exercise?.let { stringResource(it.nameRes) }
                    ?: stringResource(R.string.plan_exercise),
                onBack = onBack,
                actions = {
                    IconButton(onClick = onEditPlan) {
                        Icon(
                            painterResource(R.drawable.ic_edit),
                            contentDescription = stringResource(R.string.action_edit_plan),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PillTabs(selected = tab, onSelect = { tab = it })

            HeroCard(
                exercise = exercise,
                side = side,
                onStart = onStart,
            )

            StatStrip(
                sets = sets,
                repsPerSet = repsPerSet,
                kilocalories = state.kilocalories(exercise, sets, repsPerSet),
                estimatedMs = com.physiosaathi.domain.Exercising.estimatedMs(sets, repsPerSet),
            )

            when (tab) {
                DetailTab.PRACTISE -> PractiseTab(exercise, onStart)
                DetailTab.TIMER -> TimerTab(
                    sets = sets,
                    repsPerSet = repsPerSet,
                    timerSeconds = timerSeconds,
                    timerLeft = timerLeft,
                    timerRunning = timerRunning,
                    onAdjust = { delta ->
                        timerRunning = false
                        timerSeconds = (timerSeconds + delta).coerceIn(TIMER_MIN_SECONDS, TIMER_MAX_SECONDS)
                        timerLeft = timerSeconds
                    },
                    onStartPause = {
                        if (timerRunning) {
                            timerRunning = false
                        } else {
                            if (timerLeft == 0) timerLeft = timerSeconds
                            timerRunning = true
                        }
                    },
                    onReset = {
                        timerRunning = false
                        timerLeft = timerSeconds
                    },
                )
                DetailTab.CHECK_IN -> CheckInTab(state)
            }
        }
    }
}

/** The three pills across the top, in the order the design has them. */
enum class DetailTab(val labelRes: Int) {
    PRACTISE(R.string.detail_tab_practise),
    TIMER(R.string.detail_tab_timer),
    CHECK_IN(R.string.detail_tab_checkin),
}

/**
 * The pill row.
 *
 * Built here rather than with Material's SegmentedButton because that draws one joined bar
 * with shared borders, and the design has three separate pills with gaps between them. Each
 * is its own rounded shape, the selected one filled.
 */
@Composable
private fun PillTabs(selected: DetailTab, onSelect: (DetailTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DetailTab.entries.forEach { entry ->
            val on = entry == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (on) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    )
                    .clickable { onSelect(entry) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(entry.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/**
 * The large card the design puts a photo in.
 *
 * With no clip to show, what it carries is the thing the app does know and the patient may
 * not: which joint this is for, and which side. The play button is the design's, and starts
 * the session.
 */
@Composable
private fun HeroCard(exercise: ExerciseDefinition?, side: Side, onStart: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .cardArt(CardArt.RESUME)
                .height(170.dp),
        ) {
            // The body-part pill, top left, where the design puts its "ABS" badge.
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                exercise?.let { PartPill(stringResource(it.bodyPart.labelRes())) }
                if (exercise?.oneSided == true && side != Side.EITHER) {
                    PartPill(stringResource(side.labelRes()))
                }
            }

            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onStart),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_play),
                    contentDescription = stringResource(R.string.action_start_workout),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

@Composable
private fun PartPill(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** The three figures under the hero card, where the design has sets, calories and bpm. */
@Composable
private fun StatStrip(sets: Int, repsPerSet: Int, kilocalories: Int?, estimatedMs: Long) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatCell(
                icon = R.drawable.ic_nav_exercises,
                value = stringResource(R.string.detail_stat_sets, sets, repsPerSet),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatCell(
                icon = R.drawable.ic_streak_flame,
                // A dash, not a guess: without a body weight there is no calorie figure to
                // give, and the session screen has always said so rather than inventing one.
                value = kilocalories?.let { stringResource(R.string.detail_stat_kcal, it) }
                    ?: stringResource(R.string.session_stat_pending),
                tint = StatusColors.streak,
            )
            StatCell(
                // Rounded to the nearest minute, not truncated: two sets of ten comes to a
                // minute and fifty seconds, and "~1 min" would be further from the truth than
                // "~2 min" by a wide margin. Never below one, since "~0 min" says nothing.
                icon = R.drawable.ic_clock,
                value = stringResource(
                    R.string.detail_stat_minutes,
                    ((estimatedMs + 30_000L) / 60_000L).coerceAtLeast(1L),
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatCell(icon: Int, value: String, tint: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** How to do it, why it was given, and the button that starts it. */
@Composable
private fun PractiseTab(exercise: ExerciseDefinition?, onStart: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            exercise?.let {
                Text(
                    stringResource(R.string.detail_how),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(stringResource(it.instructionRes), style = MaterialTheme.typography.bodyLarge)
                HorizontalDivider()
                Text(
                    stringResource(R.string.detail_why),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(it.whyRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onStart,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(),
            ) {
                Text(stringResource(R.string.action_start_workout))
            }
        }
    }
}

/**
 * A real countdown, then what the work is: sets, reps, rest, and how long that comes to.
 *
 * The tab was called Timer and only listed figures, which is a label promising a thing
 * the page did not do. The countdown defaults to the rest between sets -- the one
 * duration this page already names -- and adjusts in quarter-minutes for a hold.
 * The state itself lives in [ExerciseDetailScreen] so switching tabs does not lose it.
 */
@Composable
private fun TimerTab(
    sets: Int,
    repsPerSet: Int,
    timerSeconds: Int,
    timerLeft: Int,
    timerRunning: Boolean,
    onAdjust: (Int) -> Unit,
    onStartPause: () -> Unit,
    onReset: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.detail_timer_rest),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            // Big enough to read from where the exercise happens, like the session's
            // own countdown.
            Text(
                "%d:%02d".format(timerLeft / 60, timerLeft % 60),
                fontSize = 84.sp,
                fontWeight = FontWeight.Bold,
                color = StatusColors.brand,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { onAdjust(-TIMER_STEP_SECONDS) },
                    enabled = timerSeconds > TIMER_MIN_SECONDS,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("−$TIMER_STEP_SECONDS") }
                Button(
                    onClick = onStartPause,
                    shape = CircleShape,
                    modifier = Modifier.weight(2f).height(52.dp),
                ) {
                    Text(
                        stringResource(
                            when {
                                timerRunning -> R.string.session_pause
                                timerLeft in 1 until timerSeconds -> R.string.session_resume
                                else -> R.string.action_start
                            },
                        ),
                    )
                }
                OutlinedButton(
                    onClick = { onAdjust(TIMER_STEP_SECONDS) },
                    enabled = timerSeconds < TIMER_MAX_SECONDS,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("+$TIMER_STEP_SECONDS") }
            }
            OutlinedButton(
                onClick = onReset,
                enabled = timerRunning || timerLeft != timerSeconds,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(R.string.detail_timer_reset)) }

            HorizontalDivider()
            Text(
                stringResource(R.string.detail_timer_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Line(stringResource(R.string.detail_timer_sets), "$sets")
            Line(stringResource(R.string.detail_timer_reps), "$repsPerSet")
            Line(
                stringResource(R.string.detail_timer_rest),
                stringResource(
                    R.string.detail_timer_seconds,
                    com.physiosaathi.domain.Exercising.REST_SECONDS,
                ),
            )
            HorizontalDivider()
            // Said out loud rather than left to be inferred from a number: somebody who takes
            // longer than this has not done anything wrong.
            Text(
                stringResource(R.string.detail_timer_estimate),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Quarter-minute steps: fine enough for a hold, coarse enough to tap without looking. */
private const val TIMER_STEP_SECONDS = 15
private const val TIMER_MIN_SECONDS = 15
private const val TIMER_MAX_SECONDS = 600

/** The last few times this exercise was actually done. */
@Composable
private fun CheckInTab(state: ExerciseDetailUiState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.detail_checkin_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (state.recent.isEmpty()) {
                Text(
                    stringResource(R.string.detail_checkin_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.recent.forEach { past ->
                    // Not a plural resource: "Today" and "Yesterday" are different sentences
                    // from "3 days ago", and in Hindi and Punjabi the "one" bucket of a plural
                    // covers nought as well as one, which would print "Yesterday" for today.
                    val whenText = when (past.daysAgo) {
                        0 -> stringResource(R.string.detail_when_today)
                        1 -> stringResource(R.string.detail_when_yesterday)
                        else -> stringResource(R.string.detail_when_days, past.daysAgo)
                    }
                    Line(
                        whenText,
                        stringResource(R.string.detail_checkin_reps, past.reps, past.targetReps),
                    )
                }
            }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

private fun BodyPart.labelRes(): Int = when (this) {
    BodyPart.KNEE -> R.string.body_knee
    BodyPart.ANKLE -> R.string.body_ankle
    BodyPart.HIP -> R.string.body_hip
    BodyPart.SHOULDER -> R.string.body_shoulder
    BodyPart.NECK -> R.string.body_neck
}

private fun Side.labelRes(): Int = when (this) {
    Side.LEFT -> R.string.side_left
    Side.RIGHT -> R.string.side_right
    Side.EITHER -> R.string.side_either
}

/** Rounded so the card and its artwork share an edge. */
@Suppress("unused")
private val HeroShape = RoundedCornerShape(16.dp)
