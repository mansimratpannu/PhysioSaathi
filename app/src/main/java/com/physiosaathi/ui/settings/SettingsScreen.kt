package com.physiosaathi.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.Walking
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.account.ProblemText
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.components.TimeChips
import com.physiosaathi.ui.components.rememberExactAlarmPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.ui.theme.ThemeChoice
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

/**
 * What each row of the settings list opens.
 *
 * One screen with an argument rather than eight routes: every one of these is the same shape
 * -- a title and a handful of controls -- and eight near-identical nav entries would drift.
 */
enum class SettingsSection { LANGUAGE, PERMISSIONS, NOTIFICATIONS, THEME, BACKUP, SOUNDS }

/**
 * Settings: a list of rows, each opening one thing.
 *
 * It used to be every control on one scrolling page, which meant the step goal and the
 * medical disclaimer sat the same distance from the patient's eye. A list says what the app
 * can be told without making anybody read it all.
 *
 * What is NOT here is as deliberate as what is. Who the patient is, their measurements and
 * their account live in Profile; the step goal lives with the plan it belongs to. Settings is
 * for the app's own behaviour.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onOpen: (SettingsSection) -> Unit,
    onDataCleared: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_settings), onBack = onBack) },
        bottomBar = { PhysioTabBar(BottomTab.SETTINGS, onNavigate = onTab) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            SettingsRow(R.drawable.ic_set_language, R.string.settings_language) { onOpen(SettingsSection.LANGUAGE) }
            SettingsRow(R.drawable.ic_set_permissions, R.string.settings_permissions) { onOpen(SettingsSection.PERMISSIONS) }
            SettingsRow(R.drawable.ic_notification, R.string.settings_reminders) { onOpen(SettingsSection.NOTIFICATIONS) }
            SettingsRow(R.drawable.ic_set_theme, R.string.settings_theme) { onOpen(SettingsSection.THEME) }
            SettingsRow(R.drawable.ic_set_backup, R.string.backup_title) { onOpen(SettingsSection.BACKUP) }
            SettingsRow(R.drawable.ic_set_sounds, R.string.settings_sounds) { onOpen(SettingsSection.SOUNDS) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // Last, and the only row that is not a door to another page: it ends in a dialog,
            // because erasing everything should not be one tap away from changing the volume.
            ClearDataRow(onConfirm = { viewModel.clearAll(onDataCleared) })
        }
    }
}

/**
 * One row: icon, what it is, and a chevron saying it opens.
 *
 * Tall (56dp of content plus padding) on purpose. These are tapped by people whose hands
 * shake, and a cramped list is the first thing that fails them.
 */
@Composable
private fun SettingsRow(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,   // the label beside it already says this
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/** The clear-data row, red and behind a confirmation. */
@Composable
private fun ClearDataRow(onConfirm: () -> Unit) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_set_clear),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
        )
        Text(
            stringResource(R.string.settings_clear_data),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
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

/** One settings section, opened from the list. */
@Composable
fun SettingsDetailScreen(
    section: SettingsSection,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { PhysioTopBar(stringResource(sectionTitle(section)), onBack = onBack) },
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
            when (section) {
                SettingsSection.LANGUAGE -> LanguagePicker()

                SettingsSection.PERMISSIONS -> PermissionsSettings(s, viewModel)

                SettingsSection.NOTIFICATIONS -> RemindersSettings(s, viewModel)

                SettingsSection.THEME -> ThemeSettings(s, viewModel)

                SettingsSection.BACKUP -> BackupOnlySection(viewModel)

                SettingsSection.SOUNDS -> {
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
            }
        }
    }
}

@StringRes
private fun sectionTitle(section: SettingsSection): Int = when (section) {
    SettingsSection.LANGUAGE -> R.string.settings_language
    SettingsSection.PERMISSIONS -> R.string.settings_permissions
    SettingsSection.NOTIFICATIONS -> R.string.settings_reminders
    SettingsSection.THEME -> R.string.settings_theme
    SettingsSection.BACKUP -> R.string.backup_title
    SettingsSection.SOUNDS -> R.string.settings_sounds
}

/**
 * The camera choice, and whatever the phone has not granted yet.
 *
 * The warnings live here rather than beside the switches they affect: a patient who turned
 * reminders on and heard nothing needs one place to find out why.
 */
@Composable
private fun PermissionsSettings(s: UserSettings, viewModel: SettingsViewModel) {
    val notifications = rememberNotificationPermission()
    val exactAlarms = rememberExactAlarmPermission()

    Text(stringResource(R.string.settings_camera), style = MaterialTheme.typography.titleMedium)
    RadioOptions(
        options = listOf(true, false),
        selected = s.useFrontCamera,
        label = { front -> stringResource(if (front) R.string.settings_camera_front else R.string.settings_camera_back) },
        onSelect = viewModel::setUseFrontCamera,
    )

    if (!notifications.granted) {
        WarningCard(stringResource(R.string.settings_notifications_off), stringResource(R.string.action_allow_notifications), notifications.request)
    }
    if (!exactAlarms.granted) {
        WarningCard(stringResource(R.string.settings_exact_off), stringResource(R.string.action_allow_exact), exactAlarms.request)
    }
    if (notifications.granted && exactAlarms.granted) {
        Text(stringResource(R.string.settings_permissions_all_set), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Light, dark, or whatever the phone is doing. */
@Composable
private fun ThemeSettings(s: UserSettings, viewModel: SettingsViewModel) {
    RadioOptions(
        options = ThemeChoice.entries,
        selected = s.theme,
        label = { stringResource(themeLabel(it)) },
        onSelect = viewModel::setTheme,
    )
    Text(stringResource(R.string.settings_theme_hint), style = MaterialTheme.typography.bodyMedium)
}

@StringRes
private fun themeLabel(choice: ThemeChoice): Int = when (choice) {
    ThemeChoice.SYSTEM -> R.string.settings_theme_system
    ThemeChoice.LIGHT -> R.string.settings_theme_light
    ThemeChoice.DARK -> R.string.settings_theme_dark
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






/**
 * The backup row's page.
 *
 * Backup needs the signed-in email, which used to arrive because backup was drawn underneath
 * the account section. It is its own row now, so it fetches the account itself -- and shows
 * nothing at all when there is no account, because there is nowhere to back up to.
 */
@Composable
private fun BackupOnlySection(viewModel: SettingsViewModel) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val signedInAs = account
    if (signedInAs == null) {
        Text(stringResource(R.string.backup_needs_account), style = MaterialTheme.typography.bodyMedium)
        return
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
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = StatusColors.brand)
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}


