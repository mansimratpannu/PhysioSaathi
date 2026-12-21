package com.physiosaathi.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.physiosaathi.domain.Exercising
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import android.os.SystemClock
import androidx.compose.material3.Surface
import com.physiosaathi.domain.Breathing
import com.physiosaathi.domain.BreathingCoach
import com.physiosaathi.domain.BreathingState
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.JointMeasure
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.theme.StatusColors
import kotlin.math.roundToInt

/**
 * Exercise session: instructions → live session with camera → summary.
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
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (state.phase) {
                SessionPhase.INSTRUCTIONS -> InstructionsPage(viewModel, voice)
                SessionPhase.GET_READY -> CountdownPage(
                    title = stringResource(R.string.session_get_ready),
                    detail = stringResource(
                        when {
                            state.countingMode == CountingMode.TAP -> R.string.session_tap_hint
                            viewModel.exercise.cameraView == CameraView.SIDE -> R.string.camera_hint_side
                            else -> R.string.camera_hint_front
                        },
                    ),
                    seconds = state.secondsLeft,
                    actionLabel = stringResource(R.string.action_start_now),
                    onSkip = viewModel::skipCountdown,
                    onStopPain = { viewModel.finish(stoppedForPain = true) },
                )
                SessionPhase.ACTIVE -> ActivePage(viewModel, state, voice)
                SessionPhase.RESTING -> CountdownPage(
                    title = stringResource(R.string.session_set_done, state.setJustFinished, viewModel.sets),
                    detail = stringResource(R.string.session_rest_detail),
                    seconds = state.secondsLeft,
                    actionLabel = stringResource(R.string.action_skip_rest),
                    onSkip = viewModel::skipCountdown,
                    onStopPain = { viewModel.finish(stoppedForPain = true) },
                )
                SessionPhase.SUMMARY -> state.result?.let {
                    SummaryPage(it, state.painLevel, viewModel::setPainLevel, onDone = onClose)
                }
            }
        }
    }
}

@Composable
private fun InstructionsPage(viewModel: SessionViewModel, voice: SessionVoice) {
    val exercise = viewModel.exercise
    val cameraHintRes = if (exercise.cameraView == CameraView.SIDE) R.string.camera_hint_side else R.string.camera_hint_front
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            pluralStringResource(R.plurals.session_target_reps, viewModel.targetReps, viewModel.targetReps) +
                " · " + stringResource(sideLabel(viewModel.side)),
            style = MaterialTheme.typography.titleMedium,
        )
        if (viewModel.isCustom) {
            // The doctor's own exercise. The app has no picture and no camera
            // thresholds for it, and inventing either would be prescribing.
            Text(
                stringResource(R.string.session_custom_detail),
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = viewModel::startTapCounting, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text(stringResource(R.string.action_start_tapping), style = MaterialTheme.typography.titleMedium)
            }
            return@Column
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Text(
                stringResource(cameraHintRes),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(16.dp),
            )
        }
        // Why this one, before how to do it. Somebody who knows what an exercise is for does
        // it properly and keeps doing it; somebody following steps for no stated reason stops
        // the first week they feel better.
        WhyThisExercise(exercise)
        Text(stringResource(R.string.session_how_to), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(exercise.instructionRes), style = MaterialTheme.typography.bodyLarge)
        BreathingGuidance(exercise)
        DemoAnimation(exercise, Modifier.fillMaxWidth())
        ListenRow(exercise, cameraHintRes, voice)
        Button(onClick = viewModel::start, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.action_start_camera), style = MaterialTheme.typography.titleMedium)
        }
        // For when the camera cannot be used: permission refused, poor light, no room
        // to stand back. The session still counts, rests and saves exactly the same;
        // only the form checking is missing, and the note says so.
        OutlinedButton(onClick = viewModel::startTapCounting, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.action_start_tapping), style = MaterialTheme.typography.titleMedium)
        }
        Text(
            stringResource(R.string.session_tap_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
/** What this exercise helps with, in two sentences, before the steps. */
@Composable
fun WhyThisExercise(exercise: ExerciseDefinition, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.why_this_exercise),
                style = MaterialTheme.typography.titleMedium,
                color = StatusColors.brand,
            )
            Text(stringResource(exercise.whyRes), style = MaterialTheme.typography.bodyLarge)
            // The app does not prescribe, and a paragraph explaining what an exercise is for
            // reads like advice unless it says plainly that it is not.
            Text(
                stringResource(R.string.why_general_note),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** How to breathe through this exercise, said once before it starts. */
@Composable
private fun BreathingGuidance(exercise: ExerciseDefinition) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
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

@Composable
private fun ListenRow(exercise: ExerciseDefinition, cameraHintRes: Int, voice: SessionVoice) {
    if (voice.status == VoiceStatus.NO_VOICE) {
        Text(
            stringResource(R.string.voice_unavailable),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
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
        FilledTonalButton(
            onClick = { voice.read(script) },
            modifier = Modifier.weight(1f).height(56.dp),
        ) { Text(stringResource(R.string.action_listen)) }
        OutlinedButton(
            onClick = { voice.silence() },
            modifier = Modifier.height(56.dp),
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
            if (!lastOfSet) voice.count(state.reps % viewModel.repsPerSet)

            val repInSet = state.reps % viewModel.repsPerSet
            val due = BreathingCoach.isCueDue(
                state = breathing,
                repInSet = if (lastOfSet) viewModel.repsPerSet else repInSet,
                nowMs = SystemClock.elapsedRealtime(),
                enabled = breathingOn,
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

    val gauge = gaugeFor(viewModel.exercise, state)

    val weightKg by viewModel.weightKg.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        // The figures, over the camera at the top: time, reps, how cleanly they were done,
        // and the calorie estimate. Everything here is measured as the session runs; see
        // SessionUiState.accuracy and domain/Exercising for what each one does and does not
        // claim.
        LiveStats(
            state = state,
            setLabel = viewModel.setProgress(state.reps).let { (set, _) ->
                if (viewModel.sets > 1) stringResource(R.string.session_set_progress, set, viewModel.sets) else null
            },
            repsPerSet = viewModel.repsPerSet,
            repsInSet = viewModel.setProgress(state.reps).second,
            kilocalories = Exercising.kilocalories(viewModel.exercise.effort, weightKg, state.elapsedMs),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )

        // Camera area (takes all the space above the buttons). In tap mode the same
        // space holds the demo figure and the big count button instead.
        Box(Modifier.weight(1f).fillMaxWidth()) {
          if (state.countingMode == CountingMode.TAP) {
            TapCountingArea(viewModel, state)
          } else {
            CameraPermissionGate(onUseTapCounting = viewModel::switchToTapCounting) {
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
                Text(
                    stringResource(R.string.session_rep_counter, repsInSet, viewModel.repsPerSet),
                    color = Color.White,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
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

        // Buttons: always visible, even without camera permission.
        //
        // STOP-PAIN keeps the full width and the only red on the screen. The mockup this
        // layout came from puts a red "End Session" beside a dark "Pause"; that is not done
        // here, because red in this app means one thing only and a second red button beside
        // the first would cost a patient in pain the half second it takes to tell them
        // apart. Pause and End session are ordinary buttons underneath.
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StopPainButton(onClick = { viewModel.finish(stoppedForPain = true) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = viewModel::togglePause,
                    modifier = Modifier.weight(1f).height(56.dp),
                ) {
                    Text(stringResource(if (state.paused) R.string.session_resume else R.string.session_pause))
                }
                OutlinedButton(
                    onClick = { viewModel.finish(stoppedForPain = false) },
                    modifier = Modifier.weight(1f).height(56.dp),
                ) { Text(stringResource(R.string.action_end_session)) }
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
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DemoThumbnail(viewModel.exercise, Modifier.weight(1f, fill = false))
        if (viewModel.sets > 1) {
            Text(
                stringResource(R.string.session_set_progress, set, viewModel.sets),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Text(
            stringResource(R.string.session_rep_counter, repsInSet, viewModel.repsPerSet),
            fontSize = 64.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.session_tap_hint),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = viewModel::tapRep,
            enabled = !state.paused,
            modifier = Modifier.fillMaxWidth().height(96.dp),
        ) {
            Text(stringResource(R.string.action_count_rep), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = viewModel::undoTapRep,
            enabled = !state.paused && state.reps > 0,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(stringResource(R.string.action_undo_rep)) }
    }
}

/**
 * Turns the engine's angle into the ring drawn on the joint.
 *
 * Progress runs from the resting angle to the target angle, so a full ring means "this
 * repetition counts" whichever way the joint moves: for a squat the knee angle falls from
 * 160 to 140, for an arm raise it climbs from 30 to 80, and both fill the ring the same way.
 */
@Composable
private fun gaugeFor(exercise: ExerciseDefinition, state: SessionUiState): PoseGauge? {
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

/** Coloured strip at the top: grey = step back, red = form warning, green = good form. */
@Composable
private fun StatusBanner(state: SessionUiState, modifier: Modifier = Modifier) {
    val (text, color) = when {
        !state.bodyVisible -> stringResource(R.string.session_step_back) to StatusColors.infoFill
        state.activeWarning != null -> stringResource(state.activeWarning.messageRes) to StatusColors.stopFill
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
    painLevel: Int?,
    onPainLevel: (Int) -> Unit,
    onDone: () -> Unit,
) {
    val s = result.summary
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.summary_title), style = MaterialTheme.typography.headlineSmall)
        if (result.stoppedForPain) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(stringResource(R.string.summary_pain_stop), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
            }
        } else if (s.reps >= result.targetReps) {
            Text(stringResource(R.string.summary_well_done), style = MaterialTheme.typography.headlineMedium, color = StatusColors.good)
        }
        Text(stringResource(R.string.summary_reps, s.reps, result.targetReps), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.summary_duration, formatDuration(result.durationMs)), style = MaterialTheme.typography.bodyLarge)
        if (result.countingMode == CountingMode.TAP) {
            Text(stringResource(R.string.summary_tap_counted), style = MaterialTheme.typography.bodyLarge)
        }
        if (s.repsWithWarning == 0 && result.countingMode != CountingMode.TAP) {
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
        PainQuestion(painLevel, onPainLevel)
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.action_done)) }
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
 * STOP – PAIN is here too, in the flow under the skip button rather than over the
 * countdown: pain does not wait for the rest to end, and a patient who hurts during
 * it should not have to skip into the next set to reach the button that stops.
 */
@Composable
private fun CountdownPage(
    title: String,
    detail: String,
    seconds: Int,
    actionLabel: String,
    onSkip: () -> Unit,
    onStopPain: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            seconds.toString(),
            fontSize = 140.sp,
            fontWeight = FontWeight.Bold,
            color = StatusColors.brand,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Text(detail, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Button(
            onClick = onSkip,
            modifier = Modifier.padding(top = 32.dp).fillMaxWidth().height(64.dp),
        ) { Text(actionLabel, style = MaterialTheme.typography.titleMedium) }
        Spacer(Modifier.height(12.dp))
        StopPainButton(onClick = onStopPain)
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
        Button(onClick = { onSelect(level) }, modifier = modifier.height(64.dp)) { Text(label) }
    } else {
        FilledTonalButton(onClick = { onSelect(level) }, modifier = modifier.height(64.dp)) { Text(label) }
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
 * Four things, all measured rather than guessed, and each one says what it is worth:
 *  - time: the clock in the view model, which stops when the session is paused
 *  - reps: counted by the camera, shown against the target for the current set
 *  - accuracy: the share of those reps with no form warning, blank until the first rep
 *  - calories: an estimate from body weight and effort, blank when no weight is known
 */
@Composable
private fun LiveStats(
    state: SessionUiState,
    setLabel: String?,
    repsPerSet: Int,
    repsInSet: Int,
    kilocalories: Int,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (setLabel != null || state.paused) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    setLabel?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    if (state.paused) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.session_paused),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(R.string.session_stat_time, clockText(state.elapsedMs))
                Stat(R.string.session_stat_reps, "$repsInSet/$repsPerSet")
                Stat(
                    R.string.session_stat_accuracy,
                    state.accuracy?.let { stringResource(R.string.home_accuracy_value, it) }
                        ?: stringResource(R.string.session_stat_pending),
                )
                Stat(
                    R.string.session_stat_calories,
                    if (kilocalories > 0) "$kilocalories" else stringResource(R.string.session_stat_pending),
                )
            }
        }
    }
}

@Composable
private fun Stat(labelRes: Int, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
