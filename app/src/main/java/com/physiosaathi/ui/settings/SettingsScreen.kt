package com.physiosaathi.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.TimeChips
import com.physiosaathi.ui.components.rememberExactAlarmPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import java.time.LocalDate

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onDataCleared: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_settings), onBack = onBack) }) { padding ->
        val s = settings ?: return@Scaffold   // still loading
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section(stringResource(R.string.settings_language)) { LanguagePicker() }

            Section(stringResource(R.string.details_title)) { DetailsEditor(s, viewModel::saveDetails) }

            Section(stringResource(R.string.settings_camera)) {
                RadioOptions(
                    options = listOf(true, false),
                    selected = s.useFrontCamera,
                    label = { front -> stringResource(if (front) R.string.settings_camera_front else R.string.settings_camera_back) },
                    onSelect = viewModel::setUseFrontCamera,
                )
            }

            Section(stringResource(R.string.settings_sounds)) {
                SwitchRow(stringResource(R.string.settings_sound_on), s.soundOn, viewModel::setSoundOn)
                SwitchRow(stringResource(R.string.settings_voice_on), s.voiceOn, viewModel::setVoiceOn)
                if (s.voiceOn) {
                    Text(stringResource(R.string.settings_voice_hint), style = MaterialTheme.typography.bodyMedium)
                }
            }

            Section(stringResource(R.string.settings_report_language)) {
                RadioOptions(
                    options = listOf(true, false),
                    selected = s.reportInEnglish,
                    label = { english -> stringResource(if (english) R.string.settings_report_english else R.string.settings_report_app_language) },
                    onSelect = viewModel::setReportInEnglish,
                )
            }

            Section(stringResource(R.string.settings_reminders)) {
                RemindersSettings(s, viewModel)
            }

            Section(stringResource(R.string.settings_clear_data)) {
                ClearDataButton(onConfirm = { viewModel.clearAll(onDataCleared) })
            }

            Section(stringResource(R.string.settings_about)) {
                Text(stringResource(R.string.settings_version, appVersion()))
                Text(stringResource(R.string.disclaimer_text))
                Text(stringResource(R.string.disclaimer_privacy))
            }
        }
    }
}

/** Reminder switches, exercise reminder times, and permission warnings. */
@Composable
private fun RemindersSettings(s: UserSettings, viewModel: SettingsViewModel) {
    val notifications = rememberNotificationPermission()
    val exactAlarms = rememberExactAlarmPermission()

    if (!notifications.granted) {
        WarningCard(stringResource(R.string.settings_notifications_off), stringResource(R.string.action_allow_notifications), notifications.request)
    }
    if (!exactAlarms.granted) {
        WarningCard(stringResource(R.string.settings_exact_off), stringResource(R.string.action_allow_exact), exactAlarms.request)
    }

    SwitchRow(stringResource(R.string.settings_exercise_reminders), s.exerciseRemindersOn, viewModel::setExerciseRemindersOn)
    if (s.exerciseRemindersOn) {
        Text(stringResource(R.string.settings_exercise_times), style = MaterialTheme.typography.bodyMedium)
        TimeChips(times = s.exerciseReminderTimes, onChange = viewModel::setExerciseReminderTimes)
    }
    SwitchRow(stringResource(R.string.settings_medicine_reminders), s.medicineRemindersOn, viewModel::setMedicineRemindersOn)
    Text(stringResource(R.string.settings_medicine_reminders_hint), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Yellow-ish card explaining a problem, with a button to fix it. */
@Composable
fun WarningCard(text: String, action: String, onAction: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onAction) { Text(action) }
        }
    }
}

/** Editable copy of the patient details; saved only when "Save" is pressed. */
@Composable
private fun DetailsEditor(s: UserSettings, onSave: (String, String, LocalDate?) -> Unit) {
    var name by rememberSaveable { mutableStateOf(s.patientName) }
    var doctor by rememberSaveable { mutableStateOf(s.doctorName) }
    var visitEpochDay by rememberSaveable { mutableStateOf(s.nextVisit?.toEpochDay()) }
    var nameError by rememberSaveable { mutableStateOf(false) }

    PatientDetailsForm(
        patientName = name,
        onPatientNameChange = { name = it; nameError = false },
        doctorName = doctor,
        onDoctorNameChange = { doctor = it },
        nextVisit = visitEpochDay?.let(LocalDate::ofEpochDay),
        onNextVisitChange = { visitEpochDay = it?.toEpochDay() },
        showNameError = nameError,
    )
    Button(
        onClick = {
            if (name.isBlank()) nameError = true
            else onSave(name, doctor, visitEpochDay?.let(LocalDate::ofEpochDay))
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.action_save)) }
}

@Composable
private fun ClearDataButton(onConfirm: () -> Unit) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { showDialog = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_clear_data), color = MaterialTheme.colorScheme.error)
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.settings_clear_confirm_title)) },
            text = { Text(stringResource(R.string.settings_clear_confirm_text)) },
            confirmButton = {
                Button(
                    onClick = { showDialog = false; onConfirm() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.action_clear)) }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
}
