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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.theme.StatusColors

/**
 * Exercise session: instructions → live session with camera → summary.
 */
@Composable
fun SessionScreen(
    onClose: () -> Unit,
    viewModel: SessionViewModel = viewModel(factory = SessionViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = stringResource(viewModel.exercise.nameRes)

    // Back during a session = finish it (the reps done so far are kept).
    BackHandler(enabled = state.phase == SessionPhase.ACTIVE) { viewModel.finish(stoppedForPain = false) }

    Scaffold(
        topBar = {
            PhysioTopBar(title, onBack = {
                if (state.phase == SessionPhase.ACTIVE) viewModel.finish(stoppedForPain = false) else onClose()
            })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (state.phase) {
                SessionPhase.INSTRUCTIONS -> InstructionsPage(viewModel)
                SessionPhase.ACTIVE -> ActivePage(viewModel, state)
                SessionPhase.SUMMARY -> state.result?.let { SummaryPage(it, onDone = onClose) }
            }
        }
    }
}

@Composable
private fun InstructionsPage(viewModel: SessionViewModel) {
    val exercise = viewModel.exercise
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            pluralStringResource(R.plurals.session_target_reps, viewModel.targetReps, viewModel.targetReps) +
                " · " + stringResource(sideLabel(viewModel.side)),
            style = MaterialTheme.typography.titleMedium,
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Text(
                stringResource(if (exercise.cameraView == CameraView.SIDE) R.string.camera_hint_side else R.string.camera_hint_front),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(16.dp),
            )
        }
        Text(stringResource(R.string.session_how_to), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(exercise.instructionRes), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = viewModel::start, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.action_start), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ActivePage(viewModel: SessionViewModel, state: SessionUiState) {
    val useFront by viewModel.useFrontCamera.collectAsStateWithLifecycle()
    val pose by viewModel.pose.collectAsStateWithLifecycle()

    // A short vibration on each completed rep, so the patient need not look at the screen.
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.repEvent) {
        if (state.repEvent > 0) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    Column(Modifier.fillMaxSize()) {
        // Camera area (takes all the space above the buttons).
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CameraPermissionGate {
                val front = useFront ?: return@CameraPermissionGate
                CameraWithPose(preferFront = front, pose = pose, onPose = viewModel::onPose, modifier = Modifier.fillMaxSize())
                StatusBanner(state, Modifier.align(Alignment.TopCenter))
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
            }
        }

        // Buttons: always visible, even without camera permission.
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { viewModel.finish(stoppedForPain = true) },
                colors = ButtonDefaults.buttonColors(containerColor = StatusColors.warning, contentColor = Color.White),
                modifier = Modifier.weight(2f).height(72.dp),
            ) { Text(stringResource(R.string.action_stop_pain), fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            FilledTonalButton(
                onClick = { viewModel.finish(stoppedForPain = false) },
                modifier = Modifier.weight(1f).height(72.dp),
            ) { Text(stringResource(R.string.action_finish)) }
        }
    }
}

/** Coloured strip at the top: grey = step back, red = form warning, green = good form. */
@Composable
private fun StatusBanner(state: SessionUiState, modifier: Modifier = Modifier) {
    val (text, color) = when {
        !state.bodyVisible -> stringResource(R.string.session_step_back) to StatusColors.info
        state.activeWarning != null -> stringResource(state.activeWarning.messageRes) to StatusColors.warning
        else -> stringResource(R.string.session_good_form) to StatusColors.good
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
private fun SummaryPage(result: SessionResult, onDone: () -> Unit) {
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
        if (s.repsWithWarning == 0) {
            Text(stringResource(R.string.summary_no_warnings), style = MaterialTheme.typography.bodyLarge)
        } else {
            Text(stringResource(R.string.summary_reps_with_warning, s.repsWithWarning), style = MaterialTheme.typography.bodyLarge)
            s.mostCommonWarning?.let(Exercises::warningMessageRes)?.let { res ->
                Text(stringResource(R.string.summary_most_common_warning, stringResource(res)), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.action_done)) }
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
