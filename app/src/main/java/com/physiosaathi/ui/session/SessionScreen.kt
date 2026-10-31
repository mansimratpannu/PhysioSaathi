package com.physiosaathi.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.theme.StatusColors

/**
 * Exercise session.
 * Milestone M2: camera preview + live skeleton + "step back" prompt + camera switch.
 * (Rep counting, form warnings and the Stop - Pain button are added in M3.)
 */
@Composable
fun SessionScreen(
    onBack: () -> Unit,
    viewModel: SessionViewModel = viewModel(factory = SessionViewModel.Factory),
) {
    val useFront by viewModel.useFrontCamera.collectAsStateWithLifecycle()
    val pose by viewModel.pose.collectAsStateWithLifecycle()

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_session), onBack = onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            CameraPermissionGate {
                val front = useFront ?: return@CameraPermissionGate   // wait for settings
                CameraWithPose(
                    preferFront = front,
                    pose = pose,
                    onPose = viewModel::onPose,
                    modifier = Modifier.fillMaxSize(),
                )

                // Status banner at the top.
                val visible = viewModel.isFullBodyVisible(pose)
                Text(
                    text = stringResource(if (visible) R.string.session_body_visible else R.string.session_step_back),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(if (visible) StatusColors.good else StatusColors.info)
                        .padding(12.dp),
                )

                FilledTonalButton(
                    onClick = { viewModel.switchCamera() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                ) { Text(stringResource(R.string.action_switch_camera)) }
            }
        }
    }
}
