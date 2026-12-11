package com.physiosaathi.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.theme.StatusColors

/**
 * First-launch screens: 1) disclaimer, 2) language, 3) patient details.
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // The phone's Back button goes to the previous onboarding page.
    BackHandler(enabled = state.step != OnboardingStep.DISCLAIMER) { viewModel.back() }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, color = StatusColors.brand)

            when (state.step) {
                OnboardingStep.DISCLAIMER -> DisclaimerPage(onAccept = viewModel::next)
                OnboardingStep.LANGUAGE -> LanguagePage(onBack = viewModel::back, onNext = viewModel::next)
                OnboardingStep.DETAILS -> {
                    Text(stringResource(R.string.details_title), style = MaterialTheme.typography.headlineSmall)
                    PatientDetailsForm(
                        patientName = state.patientName,
                        onPatientNameChange = viewModel::setPatientName,
                        doctorName = state.doctorName,
                        onDoctorNameChange = viewModel::setDoctorName,
                        nextVisit = state.nextVisit,
                        onNextVisitChange = viewModel::setNextVisit,
                        showNameError = state.showNameError,
                    )
                    NavButtons(
                        onBack = viewModel::back,
                        nextLabel = stringResource(R.string.action_get_started),
                        onNext = { viewModel.finish(onFinished) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DisclaimerPage(onAccept: () -> Unit) {
    Text(stringResource(R.string.disclaimer_title), style = MaterialTheme.typography.headlineSmall)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Text(
            stringResource(R.string.disclaimer_text),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(20.dp),
        )
    }
    Text(stringResource(R.string.disclaimer_privacy), style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(8.dp))
    Button(onClick = onAccept, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(stringResource(R.string.action_i_understand))
    }
}

@Composable
private fun LanguagePage(onBack: () -> Unit, onNext: () -> Unit) {
    Text(stringResource(R.string.language_title), style = MaterialTheme.typography.headlineSmall)
    LanguagePicker()
    NavButtons(onBack = onBack, nextLabel = stringResource(R.string.action_next), onNext = onNext)
}

@Composable
private fun NavButtons(onBack: () -> Unit, nextLabel: String, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(56.dp)) {
            Text(stringResource(R.string.action_back))
        }
        Button(onClick = onNext, modifier = Modifier.weight(1f).height(56.dp)) {
            Text(nextLabel)
        }
    }
}
