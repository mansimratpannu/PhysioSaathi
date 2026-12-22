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
    onStart: (String) -> Unit,
    onEditPlan: () -> Unit,
    onBack: () -> Unit,
    viewModel: ExerciseDetailViewModel = viewModel(
        factory = ExerciseDetailViewModel.factory(exerciseId),
    ),
) {
    val exercise = remember(exerciseId) { Exercises.byId(exerciseId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(DetailTab.PRACTISE) }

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
                DetailTab.VIDEO -> VideoTab(exercise)
                DetailTab.CHECK_IN -> CheckInTab(state)
            }
        }
    }
}

/** The three pills across the top, in the order the design has them. */
enum class DetailTab(val labelRes: Int) {
    PRACTISE(R.string.detail_tab_practise),
    VIDEO(R.string.detail_tab_video),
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
private fun HeroCard(exercise: ExerciseDefinition?, side: Side, onStart: (String) -> Unit) {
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
                    .clickable { onStart(if (exercise?.cameraCounted == false) "TAP" else "CAMERA") },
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

/**
 * Everything needed to start, on this one screen: demo, steps, listen,
 * Start with camera / Count by tapping. Tapping start goes straight into
 * the session — there is no intermediate intro screen repeating this.
 */
@Composable
private fun PractiseTab(exercise: ExerciseDefinition?, onStart: (String) -> Unit) {
    val voice = rememberSessionVoice(true)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (exercise == null) {
                Text(stringResource(R.string.session_custom_detail), style = MaterialTheme.typography.bodyLarge)
                Button(
                    onClick = { onStart("TAP") },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text(stringResource(R.string.action_start_tapping), style = MaterialTheme.typography.titleMedium) }
                return@Column
            }
            if (exercise.effort == com.physiosaathi.engine.Effort.HIGH_ACTIVITY) {
                Text(
                    stringResource(R.string.advisor_advanced_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = StatusColors.warning,
                )
            }
            DemoAnimation(exercise, Modifier.fillMaxWidth())
            Text(
                stringResource(R.string.detail_how),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(stringResource(exercise.instructionRes), style = MaterialTheme.typography.bodyLarge)
            val cameraHintRes = if (exercise.cameraView == com.physiosaathi.engine.CameraView.SIDE) {
                R.string.camera_hint_side
            } else R.string.camera_hint_front
            if (exercise.cameraCounted) {
                Text(stringResource(cameraHintRes), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    stringResource(R.string.session_tap_only_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ListenRow(exercise, cameraHintRes, voice)
            if (exercise.cameraCounted) {
                Button(
                    onClick = { onStart("CAMERA") },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text(stringResource(R.string.action_start_camera), style = MaterialTheme.typography.titleMedium) }
                OutlinedButton(
                    onClick = { onStart("TAP") },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text(stringResource(R.string.action_start_tapping), style = MaterialTheme.typography.titleMedium) }
                Text(
                    stringResource(R.string.session_tap_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Button(
                    onClick = { onStart("TAP") },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text(stringResource(R.string.action_start_tapping), style = MaterialTheme.typography.titleMedium) }
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.detail_why),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(exercise.whyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BreathingGuidance(exercise)
        }
    }
}

/**
 * Demonstration video, replacing the old Timer tab in this slot (the rest
 * countdown still lives in the session itself between sets).
 *
 * A plain play-button card, no hotlinked thumbnail: nothing is fetched until
 * the patient taps, and tapping opens YouTube (Google) — said out loud in
 * the note, because that is a different app with its own tracking.
 */
@Composable
private fun VideoTab(exercise: ExerciseDefinition?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var failed by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.video_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            val url = exercise?.youtubeUrl
            if (url == null) {
                Text(
                    stringResource(R.string.video_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Button(
                    onClick = {
                        failed = runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(url),
                                ),
                            )
                        }.isFailure
                    },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) {
                    Text("▶  " + stringResource(R.string.video_watch), style = MaterialTheme.typography.titleMedium)
                }
                if (failed) {
                    Text(
                        stringResource(R.string.video_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusColors.warning,
                    )
                }
            }
            Text(
                stringResource(R.string.video_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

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
