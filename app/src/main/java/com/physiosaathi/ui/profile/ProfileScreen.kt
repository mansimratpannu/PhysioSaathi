package com.physiosaathi.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.settings.SettingsViewModel

/**
 * The patient's own record: who they are, who is treating them, and their body measurements.
 *
 * Reached from the person icon in the top-left corner of Home. These same fields can also be
 * reached through Settings, which is a duplication worth tidying up: both write to the same
 * place, so neither can go stale, but two doors to one room is two things to keep in step.
 */
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val saved by viewModel.settings.collectAsStateWithLifecycle()
    val s = saved ?: return

    // Typing is held here and written when the field loses focus, through the same saveDetails
    // the settings screen uses. Writing on every keystroke would put a DataStore edit behind
    // every letter of somebody's name.
    var name by rememberSaveable(s.patientName) { mutableStateOf(s.patientName) }
    var doctor by rememberSaveable(s.doctorName) { mutableStateOf(s.doctorName) }

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_profile), onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.profile_who), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    viewModel.saveDetails(it, doctor, s.nextVisit)
                },
                label = { Text(stringResource(R.string.label_patient_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = doctor,
                onValueChange = {
                    doctor = it
                    viewModel.saveDetails(name, it, s.nextVisit)
                },
                label = { Text(stringResource(R.string.label_doctor_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(stringResource(R.string.profile_body), style = MaterialTheme.typography.titleMedium)
            BodyMeasurementFields(s.profile, viewModel::setProfile)

            Text(stringResource(R.string.profile_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}
