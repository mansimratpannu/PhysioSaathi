package com.physiosaathi.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.physiosaathi.ui.account.ProblemText
import com.physiosaathi.ui.account.PasswordField
import androidx.compose.material3.TextButton
import androidx.annotation.StringRes
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncOutcome
import java.text.DateFormat
import java.util.Date
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.domain.Walking
import com.physiosaathi.domain.Goal
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.components.TimeChips
import com.physiosaathi.ui.components.rememberExactAlarmPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onDataCleared: () -> Unit,
    onSignedOut: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_settings), onBack = onBack) },
        bottomBar = { PhysioTabBar(BottomTab.SETTINGS, onNavigate = onTab) },
    ) { padding ->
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

            AccountSection(viewModel, onSignedOut)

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
                SwitchRow(
                    stringResource(R.string.settings_breathing),
                    s.breathingCues,
                    viewModel::setBreathingCues,
                )
                Text(
                    stringResource(R.string.settings_breathing_detail),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (s.voiceOn) {
                    Text(stringResource(R.string.settings_voice_hint), style = MaterialTheme.typography.bodyMedium)
                }
            }

            Section(stringResource(R.string.settings_about_you)) {
                Text(stringResource(R.string.settings_about_you_why), style = MaterialTheme.typography.bodyMedium)
                BodyMeasurementFields(s.profile, viewModel::setProfile)

                // Onboarding promises the goal can be changed here, so it has to be here.
                Text(stringResource(R.string.goal_title), style = MaterialTheme.typography.titleSmall)
                // Goal? on purpose: somebody who onboarded before this question existed has
                // no goal, and none of the buttons should look chosen for them.
                RadioOptions<Goal?>(
                    options = Goal.entries,
                    selected = s.profile.goal,
                    label = { stringResource(goalLabel(it ?: Goal.RECOVER)) },
                    onSelect = { chosen -> chosen?.let { viewModel.setProfile(s.profile.copy(goal = it)) } },
                )

                // Follows the goal, like every other place these are asked. Balance does change
                // over time, which is why it is editable here at all -- but somebody whose goal is
                // to stay active is not asked whether they feel dizzy on their feet. If their
                // situation changes, the goal picker directly above is the honest place to say so,
                // and these questions appear with it.
                if (s.profile.goal?.asksAboutStanding == true) {
                    StandingFields(s.profile, viewModel::setProfile)
                }
            }

            Section(stringResource(R.string.settings_walking)) {
                Text(stringResource(R.string.settings_step_goal), style = MaterialTheme.typography.bodyLarge)
                Stepper(
                    label = stringResource(R.string.settings_step_goal_value, s.stepGoal),
                    value = s.stepGoal / STEP_GOAL_STEP,
                    range = (Walking.MIN_STEP_GOAL / STEP_GOAL_STEP)..(Walking.MAX_STEP_GOAL / STEP_GOAL_STEP),
                    onValueChange = { viewModel.setStepGoal(it * STEP_GOAL_STEP) },
                )
                Text(stringResource(R.string.settings_step_goal_hint), style = MaterialTheme.typography.bodyMedium)
                StrideField(s.strideCm, viewModel::setStrideCm)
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

/**
 * The patient's own measured step length, if they paced one out: ten steps along a known
 * length, divided by ten, is more accurate than anything we can work out from a height.
 * Left empty, distances come from the height instead.
 */
@Composable
private fun StrideField(stride: Float?, onChange: (Float?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(stride?.toInt()?.toString() ?: "") }
    val parsed = text.trim().replace(',', '.').toFloatOrNull()
    val bad = text.isNotBlank() && (parsed == null || parsed !in Walking.MIN_STRIDE_CM..Walking.MAX_STRIDE_CM)
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val now = typed.trim().replace(',', '.').toFloatOrNull()
            when {
                typed.isBlank() -> onChange(null)
                now != null && now in Walking.MIN_STRIDE_CM..Walking.MAX_STRIDE_CM -> onChange(now)
                else -> Unit
            }
        },
        label = { Text(stringResource(R.string.settings_stride)) },
        isError = bad,
        supportingText = {
            Text(stringResource(if (bad) R.string.advisor_bad_number else R.string.settings_stride_hint))
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The goal moves in hundreds of steps: one tap per step would be unusable. */
private const val STEP_GOAL_STEP = 100

/**
 * The account: who is signed in, changing the password, signing out.
 *
 * Shown only when an account exists. An app upgraded from a version before accounts is not
 * nagged into making one: somebody halfway through a course of treatment should not meet a
 * sign-up form where their exercises used to be.
 */
@Composable
private fun AccountSection(viewModel: SettingsViewModel, onSignedOut: () -> Unit) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val change by viewModel.passwordChange.collectAsStateWithLifecycle()
    val signedInAs = account ?: return
    var changing by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }

    Section(stringResource(R.string.auth_account)) {
        Text(
            stringResource(R.string.auth_signed_in_as, signedInAs.email),
            style = MaterialTheme.typography.bodyLarge,
        )

        if (!changing) {
            OutlinedButton(onClick = { changing = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.auth_change_password))
            }
        } else {
            PasswordField(current, { current = it }, R.string.auth_password_current)
            PasswordField(fresh, { fresh = it }, R.string.auth_password_new)
            PasswordField(repeat, { repeat = it }, R.string.auth_password_repeat)
            when (val c = change) {
                is PasswordChangeState.Problems -> c.problems.forEach { ProblemText(it) }
                PasswordChangeState.WrongPassword -> Text(
                    stringResource(R.string.err_wrong_credentials),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusColors.warning,
                )
                PasswordChangeState.Changed -> Text(
                    stringResource(R.string.auth_password_changed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusColors.good,
                )
                else -> Unit
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        changing = false
                        current = ""
                        fresh = ""
                        repeat = ""
                        viewModel.dismissPasswordChange()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = { viewModel.changePassword(current, fresh, repeat) },
                    enabled = change != PasswordChangeState.Busy &&
                        current.isNotBlank() && fresh.isNotBlank() && repeat.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_save)) }
            }
        }

        OutlinedButton(
            onClick = { viewModel.signOut(onSignedOut) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.auth_sign_out)) }
        // Said plainly, because "sign out" sounds like "delete my things" to anybody who has
        // ever lost a photo album to an app.
        Text(stringResource(R.string.auth_sign_out_detail), style = MaterialTheme.typography.bodySmall)
    }

    BackupSection(viewModel, signedInAs.email)
}

/**
 * Backing the patient's records up to a server of their choosing.
 *
 * Nothing here happens by itself. There is no automatic sync: data leaves the phone when
 * somebody presses the button, and at no other time.
 */
@Composable
private fun BackupSection(viewModel: SettingsViewModel, email: String) {
    val backup by viewModel.backup.collectAsStateWithLifecycle()

    Section(stringResource(R.string.backup_title)) {
        Text(stringResource(R.string.backup_explain), style = MaterialTheme.typography.bodyMedium)

        OutlinedTextField(
            value = backup.serverAddress,
            onValueChange = viewModel::setServerAddress,
            label = { Text(stringResource(R.string.backup_address)) },
            placeholder = { Text(stringResource(R.string.backup_address_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.backup_password_prompt), style = MaterialTheme.typography.bodySmall)
        PasswordField(backup.password, viewModel::setBackupPassword, R.string.auth_password)

        Button(
            onClick = { viewModel.backUpNow(email) },
            enabled = backup.ready,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.backup_now)) }

        Text(
            backup.lastSyncedAt?.let {
                stringResource(R.string.backup_last, DateFormat.getDateTimeInstance().format(Date(it)))
            } ?: stringResource(R.string.backup_never),
            style = MaterialTheme.typography.bodySmall,
        )

        when (val outcome = backup.outcome) {
            is SyncOutcome.UploadedAt -> Good(R.string.backup_uploaded)
            SyncOutcome.Restored -> Good(R.string.backup_restored)
            SyncOutcome.AlreadyUpToDate -> Good(R.string.backup_up_to_date)
            SyncOutcome.BackupDeleted -> Good(R.string.backup_deleted)
            SyncOutcome.AccountDeleted -> Good(R.string.backup_account_deleted)
            is SyncOutcome.Failed -> Bad(backupErrorText(outcome.kind))
            // Never resolved for them: picking a side here means silently deleting somebody's
            // exercise history, and they would not find out until they went looking for it.
            is SyncOutcome.BothChanged -> {
                Bad(R.string.backup_both_changed)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.keepThisPhone(email) },
                        enabled = !backup.busy,
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.backup_keep_phone)) }
                    OutlinedButton(
                        onClick = { viewModel.useTheBackup(email) },
                        enabled = !backup.busy,
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.backup_use_backup)) }
                }
            }
            null -> Unit
        }

        DeleteFromServer(
            enabled = backup.ready,
            onDeleteBackup = { viewModel.deleteBackup(email) },
            onDeleteAccount = { viewModel.deleteAccount(email) },
        )
    }
}

/**
 * Deleting what is on the server.
 *
 * Google Play requires an app that lets people create an account to let them delete it, and a
 * rehabilitation app holding somebody's history should honour that whether or not a store asked.
 *
 * Both buttons need the password already typed above, which is the same thing a backup needs:
 * deleting is a thing the server does, and the server only listens to somebody who can sign in.
 * Both confirm first, and the confirmation says what is NOT deleted, because the fear worth
 * answering here is "will this wipe my exercises?" -- it will not.
 */
@Composable
private fun DeleteFromServer(
    enabled: Boolean,
    onDeleteBackup: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    var confirming by remember { mutableStateOf<DeleteWhat?>(null) }

    Text(
        stringResource(R.string.backup_delete_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 8.dp),
    )
    Text(
        stringResource(R.string.backup_delete_detail),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = { confirming = DeleteWhat.BACKUP },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        ) { Text(stringResource(R.string.backup_delete_backup)) }
        OutlinedButton(
            onClick = { confirming = DeleteWhat.ACCOUNT },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        ) { Text(stringResource(R.string.backup_delete_account)) }
    }

    confirming?.let { what ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = {
                Text(
                    stringResource(
                        if (what == DeleteWhat.BACKUP) R.string.backup_confirm_backup_title
                        else R.string.backup_confirm_account_title
                    )
                )
            },
            text = {
                Text(
                    stringResource(
                        if (what == DeleteWhat.BACKUP) R.string.backup_confirm_backup_body
                        else R.string.backup_confirm_account_body
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = null
                    if (what == DeleteWhat.BACKUP) onDeleteBackup() else onDeleteAccount()
                }) {
                    // Warning-coloured, because this is the button that cannot be undone.
                    Text(stringResource(R.string.action_delete), color = StatusColors.warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private enum class DeleteWhat { BACKUP, ACCOUNT }

@StringRes
private fun backupErrorText(kind: SyncErrorKind): Int = when (kind) {
    SyncErrorKind.OFFLINE -> R.string.backup_err_offline
    SyncErrorKind.CANNOT_REACH_SERVER -> R.string.backup_err_server
    SyncErrorKind.SIGN_IN_REFUSED -> R.string.backup_err_refused
    SyncErrorKind.SERVER_PROBLEM -> R.string.backup_err_problem
    SyncErrorKind.BACKUP_TOO_NEW -> R.string.backup_err_too_new
    SyncErrorKind.INSECURE_ADDRESS -> R.string.backup_err_insecure
    SyncErrorKind.NO_BACKUP_THERE -> R.string.backup_err_no_backup
}

@Composable
private fun Good(@StringRes res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.bodyMedium, color = StatusColors.good)
}

@Composable
private fun Bad(@StringRes res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.bodyMedium, color = StatusColors.warning)
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = StatusColors.brand)
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
}

/** The same wording as the onboarding question, so the two screens cannot drift apart. */
private fun goalLabel(goal: Goal): Int = when (goal) {
    Goal.RECOVER -> R.string.goal_recover
    Goal.LOSE_WEIGHT -> R.string.goal_lose_weight
    Goal.GET_STRONGER -> R.string.goal_get_stronger
    Goal.STAY_HEALTHY -> R.string.goal_stay_healthy
    Goal.MANAGE_CONDITION -> R.string.goal_manage_condition
}
