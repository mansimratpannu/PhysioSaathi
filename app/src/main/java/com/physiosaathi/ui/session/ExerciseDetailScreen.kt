package com.physiosaathi.ui.session

import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.Exercising
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.engine.heldFor
import com.physiosaathi.ui.components.BottomActions
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SegmentedPills
import com.physiosaathi.ui.components.stepTransition
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors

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
 * supplied: a large media card, a strip of figures underneath, and pill tabs. Three things in that design the app has no way to produce, and
 * inventing them would have been worse than leaving them out:
 *
 *  - A HEART RATE ("102 bpm"). There is no heart rate sensor and no wearable paired. A number
 *    here would be decoration shaped like a medical reading, in an app patients may show to a
 *    physiotherapist. The third figure is the estimated length of the work instead, which the
 *    app can actually work out.
 *  - A PHOTO OR VIDEO of the movement, and the scrubber under it. There are no exercise clips
 *    in this app and no anatomy illustrations. The hero card is the moving figure, which is
 *    built from the same angles the counting uses.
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
    /** What the doctor chose, or null for the app's own time. Only for a timed exercise. */
    holdSeconds: Int?,
    onStart: (String) -> Unit,
    onBack: () -> Unit,
    viewModel: ExerciseDetailViewModel = viewModel(
        factory = ExerciseDetailViewModel.factory(exerciseId),
    ),
) {
    val exercise = remember(exerciseId, holdSeconds) { Exercises.byId(exerciseId)?.heldFor(holdSeconds) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(DetailTab.PRACTISE) }

    Scaffold(
        topBar = {
            PhysioTopBar(
                title = com.physiosaathi.domain.CustomExercise.nameOf(exerciseId)
                    ?: exercise?.let { stringResource(it.nameRes) }
                    ?: stringResource(R.string.plan_exercise),
                onBack = onBack,
            )
        },
        bottomBar = { StartActions(exercise, onStart) },
    ) { padding ->
        ScreenColumn(padding) {
            if (exercise != null) HeroCard(exercise, side)

            StatStrip(
                sets = sets,
                repsPerSet = repsPerSet,
                kilocalories = state.kilocalories(exercise, sets, repsPerSet),
                estimatedMs = Exercising.estimatedMs(sets, repsPerSet, Exercising.secondsPerRep(exercise)),
            )

            SegmentedPills(DetailTab.entries, tab, label = { stringResource(it.labelRes) }, onSelect = { tab = it })

            AnimatedContent(
                tab,
                transitionSpec = stepTransition { from, to -> to.ordinal > from.ordinal },
                label = "detail tab",
            ) { shown ->
                when (shown) {
                    DetailTab.PRACTISE -> PractiseTab(exercise)
                    DetailTab.VIDEO -> VideoTab(exercise)
                    DetailTab.CHECK_IN -> CheckInTab(state)
                }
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

/** The movement itself, with the joint it is for and which side. */
@Composable
private fun HeroCard(exercise: ExerciseDefinition, side: Side) {
    Panel(tone = PanelTone.DEEP, spacing = 12.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PartPill(stringResource(exercise.bodyPart.labelRes()))
            if (exercise.oneSided && side != Side.EITHER) PartPill(stringResource(side.labelRes()))
        }
        DemoAnimation(exercise, Modifier.fillMaxWidth())
    }
}

/** The ways to start, at the foot of the page so that they are there without scrolling. */
@Composable
internal fun StartActions(exercise: ExerciseDefinition?, onStart: (String) -> Unit) {
    val byHand = if (exercise?.hold != null) R.string.action_start_timer else R.string.action_start_tapping
    BottomActions {
        if (exercise?.cameraCounted == true) {
            Button(
                onClick = { onStart("CAMERA") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            ) { Text(stringResource(R.string.action_start_camera), style = MaterialTheme.typography.titleMedium) }
            TextButton(
                onClick = { onStart("TAP") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(byHand), style = MaterialTheme.typography.titleMedium) }
        } else {
            Button(
                onClick = { onStart("TAP") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            ) { Text(stringResource(byHand), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun PartPill(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(CircleShape)
            .background(PanelTone.WHITE.container)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** The three figures under the hero card, where the design has sets, calories and bpm. */
@Composable
private fun StatStrip(sets: Int, repsPerSet: Int, kilocalories: Int?, estimatedMs: Long) {
    Panel(padding = 0.dp, spacing = 0.dp) {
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
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The steps, read out if wanted, and what the exercise is for. Starting goes straight into the
 * session: there is no intermediate intro screen repeating this.
 */
@Composable
private fun PractiseTab(exercise: ExerciseDefinition?) {
    val voice = rememberSessionVoice(true)
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (exercise == null) {
                Text(stringResource(R.string.session_custom_detail), style = MaterialTheme.typography.bodyLarge)
                return@Column
            }
            if (exercise.effort == com.physiosaathi.engine.Effort.HIGH_ACTIVITY) {
                Text(
                    stringResource(R.string.advisor_advanced_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = StatusColors.warning,
                )
            }
            Text(
                stringResource(R.string.detail_how),
                style = MaterialTheme.typography.titleMedium,
            )
            Steps(stringResource(exercise.instructionRes))
            val cameraHintRes = if (exercise.cameraView == com.physiosaathi.engine.CameraView.SIDE) {
                R.string.camera_hint_side
            } else R.string.camera_hint_front
            if (exercise.cameraCounted) {
                exercise.hold?.let {
                    Text(stringResource(R.string.hold_note, it.seconds), style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(cameraHintRes), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(if (exercise.hold != null) R.string.session_timer_note else R.string.session_tap_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(R.string.session_tap_only_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ListenRow(exercise, cameraHintRes, voice)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                stringResource(R.string.detail_why),
                style = MaterialTheme.typography.titleMedium,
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

private val STEP_NUMBER = Regex("""^(\p{Nd}+)\.\s*""")

/** "1. Sit. 2. Stand." as a list: each number in a circle, its sentence beside it. */
@Composable
private fun Steps(text: String) {
    text.lines().filter { it.isNotBlank() }.forEach { line ->
        val number = STEP_NUMBER.find(line)
        Row(
            Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (number != null) {
                Box(
                    Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        number.groupValues[1],
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(line.removePrefix(number?.value.orEmpty()), style = MaterialTheme.typography.bodyLarge)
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
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.video_title),
                style = MaterialTheme.typography.titleMedium,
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
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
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
    Panel(padding = 0.dp, spacing = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.detail_checkin_title),
                style = MaterialTheme.typography.titleMedium,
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
        Text(value, style = MaterialTheme.typography.titleMedium)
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
