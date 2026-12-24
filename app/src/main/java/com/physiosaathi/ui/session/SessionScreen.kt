package com.physiosaathi.ui.session

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import com.physiosaathi.ui.components.QuietButton
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.Breathing
import com.physiosaathi.domain.BreathingCoach
import com.physiosaathi.domain.BreathingState
import com.physiosaathi.domain.Exercising
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.HoldPose
import com.physiosaathi.engine.HoldProgress
import com.physiosaathi.engine.HoldStatus
import com.physiosaathi.engine.JointMeasure
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.BottomActions
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.popOn
import com.physiosaathi.ui.components.stepTransition
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Exercise session: starts straight away (mode chosen on the exercise screen) → summary.
 * There is deliberately no intermediate intro/why screen: that content lives
 * on the exercise detail screen the patient just came from.
 */
@Composable
fun SessionScreen(
    onClose: () -> Unit,
    viewModel: SessionViewModel = viewModel(factory = SessionViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = viewModel.customName ?: stringResource(viewModel.exercise.nameRes)

    // The voice lives for as long as this screen does, so it can read the instructions out
    // before the session and then coach through it.
    val voiceOn by viewModel.voiceOn.collectAsStateWithLifecycle()
    val voice = rememberSessionVoice(voiceOn)

    // Start immediately in the mode chosen on the exercise screen.
    var autoStarted by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!autoStarted && state.phase == SessionPhase.INSTRUCTIONS) {
            autoStarted = true
            if (viewModel.startMode == CountingMode.TAP) viewModel.startTapCounting() else viewModel.start()
        }
    }

    // One place for everything spoken when the session moves on. The patient is usually
    // standing sideways to the phone by now and cannot read any of it.
    LaunchedEffect(state.phase, voice.ready) {
        if (!voice.ready) return@LaunchedEffect
        when (state.phase) {
            SessionPhase.INSTRUCTIONS -> voice.silence()
            SessionPhase.GET_READY -> voice.announce(R.string.session_get_ready)
            SessionPhase.ACTIVE -> voice.announce(R.string.voice_begin)
            SessionPhase.RESTING -> voice.announce(R.string.session_set_done, state.setJustFinished, viewModel.sets)
            SessionPhase.SUMMARY -> {
                val result = state.result
                when {
                    result == null -> Unit
                    result.stoppedForPain -> voice.announce(R.string.summary_pain_stop)
                    result.summary.reps >= result.targetReps -> voice.announce(R.string.summary_well_done)
                    else -> voice.announce(R.string.summary_reps, result.summary.reps, result.targetReps)
                }
            }
        }
    }

    // Back during a session = finish it (the reps done so far are kept).
    val inProgress = state.phase == SessionPhase.GET_READY ||
        state.phase == SessionPhase.ACTIVE ||
        state.phase == SessionPhase.RESTING
    BackHandler(enabled = inProgress) { viewModel.finish(stoppedForPain = false) }

    Scaffold(
        topBar = {
            PhysioTopBar(title, onBack = {
                if (inProgress) viewModel.finish(stoppedForPain = false) else onClose()
            })
        },
        bottomBar = { SessionActions(viewModel, state, onClose) },
    ) { padding ->
        AnimatedContent(
            state.phase,
            Modifier.fillMaxSize().padding(padding),
            transitionSpec = stepTransition { _, _ -> true },
            // Getting ready begins before its first second has been counted: one page, not two.
            contentKey = { if (it == SessionPhase.INSTRUCTIONS) SessionPhase.GET_READY else it },
            label = "phase",
        ) { phase ->
            when (phase) {
                SessionPhase.INSTRUCTIONS, SessionPhase.GET_READY -> CountdownPage(
                    title = stringResource(R.string.session_get_ready),
                    detail = stringResource(
                        when {
                            state.countingMode == CountingMode.TAP && state.hold != null -> R.string.session_timer_hint
                            state.countingMode == CountingMode.TAP -> R.string.session_tap_hint
                            viewModel.exercise.cameraView == CameraView.SIDE -> R.string.camera_hint_side
                            else -> R.string.camera_hint_front
                        },
                    ),
                    seconds = state.secondsLeft,
                )
                SessionPhase.ACTIVE -> ActivePage(viewModel, state, voice)
                SessionPhase.RESTING -> CountdownPage(
                    title = stringResource(R.string.session_set_done, state.setJustFinished, viewModel.sets),
                    detail = stringResource(R.string.session_rest_detail),
                    seconds = state.secondsLeft,
                )
                SessionPhase.SUMMARY -> state.result?.let {
                    SummaryPage(it, isHold = state.hold != null, state.painLevel, viewModel::setPainLevel)
                }
            }
        }
    }
}

/**
 * The buttons, at the foot of the screen in every phase.
 *
 * STOP – PAIN has the full width, the only red on the screen, and the same place whether the
 * patient is getting ready, moving or resting: it is tapped without looking. What is under it
 * changes with the phase and keeps the same height, so that it cannot push the red one about.
 *
 * The mockup this layout came from puts a red "End Session" beside a dark "Pause". That is not
 * done here: a second red button beside the first would cost a patient in pain the half second
 * it takes to tell them apart.
 */
@Composable
private fun SessionActions(viewModel: SessionViewModel, state: SessionUiState, onClose: () -> Unit) {
    BottomActions {
        if (state.phase == SessionPhase.SUMMARY) {
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.action_done), style = MaterialTheme.typography.titleMedium)
            }
            return@BottomActions
        }
        StopPainButton(onClick = { viewModel.finish(stoppedForPain = true) })
        if (state.phase == SessionPhase.ACTIVE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton(
                    onClick = viewModel::togglePause,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) {
                    Text(stringResource(if (state.paused) R.string.session_resume else R.string.session_pause))
                }
                QuietButton(
                    onClick = { viewModel.finish(stoppedForPain = false) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.action_end_session)) }
            }
        } else {
            Button(onClick = viewModel::skipCountdown, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(
                    stringResource(if (state.phase == SessionPhase.RESTING) R.string.action_skip_rest else R.string.action_start_now),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/** How to breathe through this exercise, said once before it starts. */
@Composable
fun BreathingGuidance(exercise: ExerciseDefinition) {
    Panel(padding = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.breathe_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(Breathing.guidance(exercise.effort)),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(stringResource(R.string.breathe_why), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * "Listen to the steps", and a note when the phone cannot speak.
 *
 * A patient who reads little cannot use written steps at all, and those are exactly the
 * patients a paper exercise sheet already failed. The words come from [SessionVoice.strings]
 * rather than from the screen, because the voice may be speaking a different language from
 * the one on screen (see [rememberSessionVoice]).
 */
@Composable
fun ListenRow(exercise: ExerciseDefinition, cameraHintRes: Int, voice: SessionVoice) {
    if (voice.status == VoiceStatus.NO_VOICE) {
        Text(
            stringResource(R.string.voice_unavailable),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    if (!voice.ready) return
    val script = remember(voice.strings, exercise.id, cameraHintRes) {
        listOf(exercise.nameRes, cameraHintRes, exercise.instructionRes)
            .mapNotNull { runCatching { voice.strings.getString(it) }.getOrNull() }
            .joinToString(" ")
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QuietButton(
            onClick = { voice.read(script) },
            modifier = Modifier.weight(1f).heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.action_listen)) }
        QuietButton(
            onClick = { voice.silence() },
            modifier = Modifier.heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.action_stop_listening)) }
    }
}

@Composable
private fun ActivePage(viewModel: SessionViewModel, state: SessionUiState, voice: SessionVoice) {
    val useFront by viewModel.useFrontCamera.collectAsStateWithLifecycle()
    val pose by viewModel.pose.collectAsStateWithLifecycle()

    // The phone is propped up across the room: the patient cannot feel a buzz or read the
    // screen, so a beep is the feedback that actually reaches them. The buzz stays for anyone
    // holding the phone, and for when sound is turned off.
    val soundOn by viewModel.soundOn.collectAsStateWithLifecycle()
    val sounds = rememberSessionSounds(soundOn)
    val haptics = LocalHapticFeedback.current
    // Breathing reminders. People hold their breath when they strain without noticing, and
    // nobody is in the room to say otherwise. The rules for how often live in
    // domain/Breathing.kt, where they can be tested; this only carries out the verdict.
    val breathingOn by viewModel.breathingCues.collectAsStateWithLifecycle()
    var breathing by remember { mutableStateOf(BreathingState()) }
    var breathingCueVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.setJustFinished) { breathing = breathing.newSet() }

    LaunchedEffect(state.repEvent) {
        if (state.repEvent > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val lastOfSet = state.reps % viewModel.repsPerSet == 0
            if (lastOfSet) sounds.setDone() else sounds.rep()
            // Counted out loud, the way a physiotherapist counts for a patient. The last rep
            // of a set is left to the "set done" announcement, which says more than a number.
            // A hold is told that it is over instead: its seconds were what was counted.
            if (!lastOfSet) {
                if (state.hold != null) voice.announce(R.string.hold_done) else voice.count(state.reps % viewModel.repsPerSet)
            }

            val repInSet = state.reps % viewModel.repsPerSet
            val due = BreathingCoach.isCueDue(
                state = breathing,
                repInSet = if (lastOfSet) viewModel.repsPerSet else repInSet,
                nowMs = SystemClock.elapsedRealtime(),
                // Holds are reminded half-way through instead, while they are straining: see HoldVoice.
                enabled = breathingOn && state.hold == null,
                correctionSpeaking = state.activeWarning != null,
            )
            if (due && !lastOfSet) {
                breathing = BreathingCoach.afterCue(breathing, repInSet, SystemClock.elapsedRealtime())
                voice.announce(Breathing.cue(viewModel.exercise.effort))
                // Shown as well as said: the reminder has to reach someone whose phone is
                // muted, and someone whose phone has no speech engine at all.
                breathingCueVisible = true
                delay(BREATHING_CUE_ON_SCREEN_MS)
                breathingCueVisible = false
            }
        }
    }
    // A different note when the form goes wrong, so it is not mistaken for a counted rep,
    // and the correction itself spoken aloud - the patient cannot read the banner from there.
    LaunchedEffect(state.activeWarning?.id) {
        state.activeWarning?.let { warning ->
            sounds.warning()
            voice.warn(warning.messageRes)
        }
    }

    val holdPose = viewModel.exercise.hold
    if (holdPose != null && state.hold != null) {
        HoldVoice(holdPose, state.hold, state, breathingOn, sounds, voice)
    }

    val gauge = gaugeFor(viewModel.exercise, state)

    val weightKg by viewModel.weightKg.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        // The figures, over the camera at the top: time, how cleanly the reps were done, and
        // the calorie estimate. The count itself is the large one over the picture. Everything here is measured as the session runs; see
        // SessionUiState.accuracy and domain/Exercising for what each one does and does not
        // claim.
        LiveStats(
            state = state,
            kilocalories = Exercising.kilocalories(viewModel.exercise.effort, weightKg, state.elapsedMs),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        // Camera area (takes all the space above the buttons). In tap mode the same
        // space holds the demo figure and the big count button instead.
        Box(Modifier.weight(1f).fillMaxWidth()) {
          if (state.countingMode == CountingMode.TAP) {
            TapCountingArea(viewModel, state)
          } else {
            CameraPermissionGate(onUseTapCounting = viewModel::switchToTapCounting, timed = state.hold != null) {
                val front = useFront ?: return@CameraPermissionGate
                CameraWithPose(
                    preferFront = front,
                    pose = pose,
                    onPose = viewModel::onPose,
                    modifier = Modifier.fillMaxSize(),
                    gauge = gauge,
                )
                StatusBanner(state, Modifier.align(Alignment.TopCenter))
                if (breathingCueVisible && state.activeWarning == null) {
                    BreathingCue(
                        stringResource(Breathing.cue(viewModel.exercise.effort)),
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                    )
                }
                OutlinedButton(
                    onClick = { viewModel.switchCamera() },
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Black.copy(alpha = 0.4f), contentColor = Color.White),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                ) { Text(stringResource(R.string.action_switch_camera)) }
            }
            // Big rep counter for the current set, e.g. "Set 2 of 3" and "7 / 10".
            val (set, repsInSet) = viewModel.setProgress(state.reps)
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                if (viewModel.sets > 1) {
                    Text(stringResource(R.string.session_set_progress, set, viewModel.sets), color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                if (holdPose != null) {
                    Text(
                        stringResource(R.string.hold_counter, repsInSet, viewModel.repsPerSet),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    if (holdPose != null) {
                        holdTime(holdPose, state.hold)
                    } else {
                        stringResource(R.string.session_rep_counter, repsInSet, viewModel.repsPerSet)
                    },
                    color = Color.White,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.popOn(state.repEvent),
                )
                // The same number the ring is drawing, for anyone close enough to read it.
                state.angle?.let { angle ->
                    Text(
                        stringResource(R.string.session_live_angle, angle.roundToInt()),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
          }
        }
    }
}

/**
 * Tap-to-count session area: the demo figure to follow, the count so far, and one big
 * button to tap after each repetition. The button is deliberately the largest thing on
 * the screen after STOP – PAIN: it is tapped mid-exercise, often without looking.
 */
@Composable
private fun TapCountingArea(viewModel: SessionViewModel, state: SessionUiState) {
    val (set, repsInSet) = viewModel.setProgress(state.reps)
    val holdPose = viewModel.exercise.hold?.takeIf { state.hold != null }
    val holding = state.hold?.status == HoldStatus.HOLDING
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Panel(Modifier.fillMaxWidth().weight(1f, fill = false), tone = PanelTone.DEEP) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DemoThumbnail(viewModel.exercise, Modifier.weight(1f, fill = false), size = 136.dp)
                if (viewModel.sets > 1) {
                    Text(
                        stringResource(R.string.session_set_progress, set, viewModel.sets),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (holdPose != null) {
                    Text(
                        stringResource(R.string.hold_counter, repsInSet, viewModel.repsPerSet),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (holdPose != null) {
                        holdTime(holdPose, state.hold)
                    } else {
                        stringResource(R.string.session_rep_counter, repsInSet, viewModel.repsPerSet)
                    },
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.popOn(state.reps),
                )
            }
        }
        Text(
            stringResource(
                when {
                    holding -> R.string.hold_keep
                    holdPose != null -> R.string.session_timer_hint
                    else -> R.string.session_tap_hint
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = when {
                holding -> viewModel::stopHoldTimer
                holdPose != null -> viewModel::startHoldTimer
                else -> viewModel::tapRep
            },
            enabled = !state.paused,
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        ) {
            Text(
                stringResource(
                    when {
                        holding -> R.string.action_stop_hold
                        holdPose != null -> R.string.action_start_hold
                        else -> R.string.action_count_rep
                    },
                ),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        QuietButton(
            onClick = viewModel::undoTapRep,
            enabled = !state.paused && !holding && state.reps > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(if (holdPose != null) R.string.action_undo_hold else R.string.action_undo_rep)) }
    }
}

/** "4 / 10 s": whole seconds held so far, out of the seconds asked for. */
@Composable
private fun holdTime(pose: HoldPose, progress: HoldProgress?): String =
    stringResource(R.string.hold_timer, ((progress?.heldMs ?: 0L) / 1000L).toInt().coerceAtMost(pose.seconds), pose.seconds)

/**
 * A hold said out loud: each second as it passes, that the timer has stopped, and what to put
 * right when somebody cannot get into position. In a plank or side-on, none of it can be read.
 */
@Composable
private fun HoldVoice(
    pose: HoldPose,
    hold: HoldProgress,
    state: SessionUiState,
    breathingOn: Boolean,
    sounds: SessionSounds,
    voice: SessionVoice,
) {
    val watched = state.countingMode == CountingMode.CAMERA && !state.paused
    val second = if (hold.status == HoldStatus.HOLDING) (hold.heldMs / 1000L).toInt() else 0
    var lastSecond by remember { mutableIntStateOf(0) }
    LaunchedEffect(second, hold.status) {
        if (breathingOn && BreathingCoach.isHoldCueDue(second, pose.seconds)) {
            voice.announce(R.string.breathe_cue_gentle)
        } else if (breathingOn && (1..BREATHE_CUE_SECONDS).any { BreathingCoach.isHoldCueDue(second - it, pose.seconds) }) {
            // Left unsaid: the next number would cut the reminder off.
        } else if (second > 0) {
            voice.count(second)
        } else if (lastSecond > 0 && hold.status == HoldStatus.WAITING && watched) {
            // Only once a second had been counted: a wobble on the way in is not a lost hold.
            sounds.warning()
            voice.announce(R.string.hold_stopped)
        }
        lastSecond = second
    }
    // Not at once: they may be on their way into position, or resting after the last one.
    val fix = hold.fix?.messageRes.takeIf { hold.status == HoldStatus.WAITING && watched }
    LaunchedEffect(fix) {
        while (fix != null) {
            delay(HOLD_HELP_EVERY_MS)
            voice.warn(fix)
        }
    }
}

/** How long somebody is left to find the position before they are told again what is missing. */
private const val HOLD_HELP_EVERY_MS = 6_000L

/** Seconds not counted aloud after the breathing reminder, while it is being said. */
private const val BREATHE_CUE_SECONDS = 2

/**
 * Turns the engine's angle into the ring drawn on the joint.
 *
 * Progress runs from the resting angle to the target angle, so a full ring means "this
 * repetition counts" whichever way the joint moves: for a squat the knee angle falls from
 * 160 to 140, for an arm raise it climbs from 30 to 80, and both fill the ring the same way.
 */
@Composable
private fun gaugeFor(exercise: ExerciseDefinition, state: SessionUiState): PoseGauge? {
    // For a hold the ring is the timer: it fills while the position is kept.
    val pose = exercise.hold
    if (pose != null && state.hold != null) {
        val heldOn = state.measuredSide ?: return null
        return PoseGauge(
            anchor = JointMeasure.gaugeAnchor(exercise.primaryAngle, heldOn),
            progress = state.hold.heldMs.toFloat() / pose.millis,
            atTarget = state.hold.status == HoldStatus.DONE,
        )
    }
    val angle = state.angle ?: return null
    val side = state.measuredSide ?: return null
    if (!state.bodyVisible) return null
    val span = exercise.targetAngle - exercise.restAngle
    if (span == 0f) return null
    val progress = ((angle - exercise.restAngle) / span).coerceIn(0f, 1f)
    return PoseGauge(
        anchor = JointMeasure.gaugeAnchor(exercise.primaryAngle, side),
        progress = progress,
        atTarget = progress >= 1f,
    )
}

/**
 * Coloured strip at the top: grey = step back, red = form warning, green = good form.
 *
 * Being out of position before or between holds is not a mistake, so what to do about it is
 * said in the calm colour. The red stays for form going wrong during a movement.
 */
@Composable
private fun StatusBanner(state: SessionUiState, modifier: Modifier = Modifier) {
    val (text, color) = when {
        !state.bodyVisible -> stringResource(R.string.session_step_back) to StatusColors.infoFill
        state.activeWarning != null -> stringResource(state.activeWarning.messageRes) to StatusColors.stopFill
        state.hold?.status == HoldStatus.DONE -> stringResource(R.string.hold_done) to StatusColors.goodFill
        state.hold?.fix != null -> stringResource(state.hold.fix.messageRes) to StatusColors.infoFill
        state.hold != null -> stringResource(R.string.hold_keep) to StatusColors.goodFill
        else -> stringResource(R.string.session_good_form) to StatusColors.goodFill
    }
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().background(color).padding(14.dp),
    )
}

@Composable
private fun SummaryPage(
    result: SessionResult,
    isHold: Boolean,
    painLevel: Int?,
    onPainLevel: (Int) -> Unit,
) {
    val s = result.summary
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (result.stoppedForPain) {
            Panel(tone = PanelTone.SAGE, padding = 0.dp) {
                Text(stringResource(R.string.summary_pain_stop), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
            }
        } else if (s.reps >= result.targetReps) {
            Panel(tone = PanelTone.DEEP) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconBadge(
                        R.drawable.ic_check,
                        Modifier.popOn(Unit, atStart = true),
                        tone = PanelTone.WHITE,
                        size = 56.dp,
                        tint = StatusColors.good,
                    )
                    Text(stringResource(R.string.summary_well_done), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
        Panel {
            Text(stringResource(R.string.summary_reps, s.reps, result.targetReps), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.summary_duration, formatDuration(result.durationMs)), style = MaterialTheme.typography.bodyLarge)
            if (result.countingMode == CountingMode.TAP) {
                Text(
                    stringResource(if (isHold) R.string.summary_timer_only else R.string.summary_tap_counted),
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else if (isHold) {
                Text(stringResource(R.string.summary_hold_checked), style = MaterialTheme.typography.bodyLarge)
            } else if (s.repsWithWarning == 0) {
                Text(stringResource(R.string.summary_no_warnings), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(stringResource(R.string.summary_reps_with_warning, s.repsWithWarning), style = MaterialTheme.typography.bodyLarge)
                s.mostCommonWarning?.let(Exercises::warningMessageRes)?.let { res ->
                    Text(stringResource(R.string.summary_most_common_warning, stringResource(res)), style = MaterialTheme.typography.bodyLarge)
                }
            }
            s.bestAngle?.let { angle ->
                Text(stringResource(R.string.summary_best_angle, angle.roundToInt()), style = MaterialTheme.typography.titleLarge)
            }
        }
        Panel { PainQuestion(painLevel, onPainLevel) }
    }
}

/**
 * STOP – PAIN, the same button in every phase a session is running in.
 *
 * Solid red is reserved for this and nothing else, and it never moves or shrinks:
 * it is tapped mid-exercise, often without looking, by somebody who is hurting.
 */
@Composable
private fun StopPainButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = StatusColors.stopFill, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().height(72.dp),
    ) { Text(stringResource(R.string.action_stop_pain), fontSize = 22.sp, fontWeight = FontWeight.Bold) }
}

/**
 * A full-screen pause with a big countdown, used before the first repetition and between sets.
 * Nothing is counted while this is on screen, so walking back to the phone costs the patient
 * nothing and the rest the doctor asked for actually happens.
 *
 * STOP – PAIN stays under it (see [SessionActions]): pain does not wait for the rest to end.
 */
@Composable
private fun CountdownPage(
    title: String,
    detail: String,
    seconds: Int,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Box(
            Modifier
                .padding(vertical = 24.dp)
                .size(232.dp)
                .background(PanelTone.DEEP.container, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                seconds.toString(),
                fontSize = 112.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.popOn(seconds),
            )
        }
        Text(detail, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

/**
 * Asked once, right after the session. Pain is the main safety signal in physiotherapy and the
 * commonest reason a plan gets changed, so the answer goes into the doctor's report.
 */
@Composable
private fun PainQuestion(selected: Int?, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.summary_pain_question), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.summary_pain_scale), style = MaterialTheme.typography.bodyMedium)
        // The usual 0-10 scale doctors ask for, in two rows of large buttons.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0..5).forEach { score ->
                PainChoice(score, selected, onSelect, Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (6..10).forEach { score ->
                PainChoice(score, selected, onSelect, Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pain_none), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.pain_worst),
                style = MaterialTheme.typography.labelMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        if (selected != null) {
            Text(stringResource(R.string.summary_pain_saved), style = MaterialTheme.typography.bodyMedium, color = StatusColors.good)
        }
    }
}

@Composable
private fun PainChoice(
    level: Int,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = level.toString()
    if (selected == level) {
        Button(onClick = { onSelect(level) }, modifier = modifier.height(64.dp), contentPadding = PaddingValues(0.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    } else {
        FilledTonalButton(onClick = { onSelect(level) }, modifier = modifier.height(64.dp), contentPadding = PaddingValues(0.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

fun sideLabel(side: Side): Int = when (side) {
    Side.LEFT -> R.string.side_left
    Side.RIGHT -> R.string.side_right
    Side.EITHER -> R.string.side_either
}

/** 95_000 ms → "1:35". */
fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/**
 * The breathing reminder over the camera.
 *
 * Deliberately not red and not alarming: nothing is wrong, and a warning colour here would
 * make someone stop an exercise they should carry on with. It sits at the foot of the picture
 * so it never covers the form warning at the top, which matters more.
 */
@Composable
private fun BreathingCue(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = StatusColors.infoFill,
        contentColor = Color.White,
        shape = MaterialTheme.shapes.large,
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** Long enough to read without covering the picture for the rest of the set. */
private const val BREATHING_CUE_ON_SCREEN_MS = 4_000L

/**
 * The figures across the top of a running session.
 *
 * Three things, all measured rather than guessed, and each one says what it is worth:
 *  - time: the clock in the view model, which stops when the session is paused
 *  - accuracy: the share of those reps with no form warning, blank until the first rep
 *  - calories: an estimate from body weight and effort, blank when no weight is known
 */
@Composable
private fun LiveStats(
    state: SessionUiState,
    kilocalories: Int,
    modifier: Modifier = Modifier,
) {
    Panel(modifier, padding = 0.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (state.paused) {
                Text(
                    stringResource(R.string.session_paused),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
            }
            Row(Modifier.fillMaxWidth()) {
                Stat(R.string.session_stat_time, clockText(state.elapsedMs), Modifier.weight(1f))
                Stat(
                    R.string.session_stat_accuracy,
                    state.accuracy?.let { stringResource(R.string.home_accuracy_value, it) }
                        ?: stringResource(R.string.session_stat_pending),
                    Modifier.weight(1f),
                )
                Stat(
                    R.string.session_stat_calories,
                    if (kilocalories > 0) "$kilocalories" else stringResource(R.string.session_stat_pending),
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Stat(labelRes: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

/** mm:ss, counting past an hour rather than wrapping round to zero. */
private fun clockText(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60, total % 60)
}
