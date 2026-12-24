package com.physiosaathi.ui.settings

import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.domain.Goal
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncOutcome
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.account.ProblemText
import com.physiosaathi.ui.caregiver.FamilySection
import com.physiosaathi.ui.caregiver.LoadingState
import com.physiosaathi.ui.caregiver.ShareIdCard
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.DateField
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.MenuRow
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.TimeChips
import com.physiosaathi.ui.components.WarningCard
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.rememberCameraPermission
import com.physiosaathi.ui.components.rememberExactAlarmPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.ui.theme.ThemeChoice
import com.physiosaathi.ui.walk.rememberLocationPermission
import com.physiosaathi.ui.walk.rememberStepPermission
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

/**
 * What each row of the settings list opens.
 *
 * One screen with an argument rather than a route each: every one of these is the same shape
 * -- a title and a handful of controls -- and a dozen near-identical nav entries would drift.
 */
enum class SettingsSection {
    DOCTOR, VISIT, NOTIFICATIONS,
    SOUNDS, CAMERA,
    ACCOUNT, FAMILY, BACKUP, GOAL,
    LANGUAGE, THEME, PERMISSIONS,
}

/**
 * Settings: the doctor first, then everything else.
 *
 * The app is about the plan a doctor sends, so the top of this page is what makes that work: the
 * ID to give them, who they are, the next visit with the report to take along, and the reminders
 * for what they asked for. How the app looks and sounds comes after it.
 *
 * Nothing here changes the plan. That is the doctor's, and My plan says so.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onOpen: (SettingsSection) -> Unit,
    onDataCleared: () -> Unit,
    onSignedOut: () -> Unit,
    onOpenCaregiver: () -> Unit = {},
    onOpenReport: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val shareId by viewModel.shareId.collectAsStateWithLifecycle()
    val planDoctor by viewModel.planDoctor.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val logOut by viewModel.logOut.collectAsStateWithLifecycle()
    LaunchedEffect(logOut) { if (logOut == LogOutState.DONE) onSignedOut() }
    if (logOut != LogOutState.IDLE) {
        LoggingOutPage()
        return
    }
    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_settings), onBack = onBack) },
        bottomBar = { PhysioTabBar(BottomTab.SETTINGS, onNavigate = onTab) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsList(
                shareId = shareId,
                planDoctor = planDoctor,
                nextVisit = settings?.nextVisit,
                goal = settings?.profile?.goal,
                email = account?.email,
                onOpen = onOpen,
                onOpenReport = onOpenReport,
                onOpenCaregiver = onOpenCaregiver,
            )
            LogOutSection(onLogOut = viewModel::signOut)
            // Last, in a card of its own, and the only row that is not a door to another page: it
            // ends in a question, because erasing everything should not be one tap away.
            ClearDataRow(onConfirm = { viewModel.clearAll(onDataCleared) })
        }
    }
}

/** The rows, in groups. Apart from the screen so that it can be drawn without a ViewModel. */
@Composable
internal fun SettingsList(
    shareId: String?,
    planDoctor: String?,
    nextVisit: LocalDate?,
    goal: Goal?,
    email: String?,
    onOpen: (SettingsSection) -> Unit,
    onOpenReport: () -> Unit,
    onOpenCaregiver: () -> Unit,
) {
    // Not there until the account has one: an empty card would only be a worry.
    if (shareId != null) ShareIdCard(shareId, AccountRole.PATIENT, withDetail = false)

    SettingsGroup(R.string.settings_group_doctor) {
        MenuRow(
            R.drawable.ic_nav_plan,
            stringResource(R.string.doctor_link_title),
            { onOpen(SettingsSection.DOCTOR) },
            // Only a doctor who has sent a plan is named here. A name typed in by the patient
            // would look as though that doctor were linked.
            subtitle = planDoctor?.ifBlank { null } ?: stringResource(R.string.settings_doctor_waiting),
        )
        MenuRow(
            R.drawable.ic_calendar,
            stringResource(R.string.label_next_visit),
            { onOpen(SettingsSection.VISIT) },
            subtitle = nextVisit?.let { formatDate(it) } ?: stringResource(R.string.profile_not_set),
        )
        MenuRow(
            R.drawable.ic_nav_progress,
            stringResource(R.string.nav_report),
            onOpenReport,
            subtitle = stringResource(R.string.settings_report_detail),
        )
        MenuRow(
            R.drawable.ic_notifications,
            stringResource(R.string.settings_reminders),
            { onOpen(SettingsSection.NOTIFICATIONS) },
            subtitle = stringResource(R.string.settings_reminders_detail),
        )
    }

    SettingsGroup(R.string.settings_group_exercise) {
        MenuRow(
            R.drawable.ic_set_sounds,
            stringResource(R.string.settings_sounds),
            { onOpen(SettingsSection.SOUNDS) },
            tone = PanelTone.MINT,
        )
        MenuRow(
            R.drawable.ic_set_camera,
            stringResource(R.string.settings_camera),
            { onOpen(SettingsSection.CAMERA) },
            tone = PanelTone.MINT,
        )
    }

    SettingsGroup(R.string.settings_group_account) {
        MenuRow(
            R.drawable.ic_set_account,
            stringResource(R.string.auth_account),
            { onOpen(SettingsSection.ACCOUNT) },
            subtitle = email,
        )
        MenuRow(
            R.drawable.ic_set_backup,
            stringResource(R.string.backup_title),
            { onOpen(SettingsSection.BACKUP) },
        )
        MenuRow(
            R.drawable.ic_set_family,
            stringResource(R.string.family_title),
            { onOpen(SettingsSection.FAMILY) },
            subtitle = stringResource(R.string.settings_family_detail),
        )
        // The other side of the same feature: this phone's owner may also be following a parent
        // or spouse. It is a door of its own because it works with no patient account at all.
        MenuRow(R.drawable.ic_profile, stringResource(R.string.caregiver_entry), onOpenCaregiver)
        MenuRow(
            R.drawable.ic_activity_walk,
            stringResource(R.string.settings_change_goal),
            { onOpen(SettingsSection.GOAL) },
            subtitle = goal?.let { stringResource(goalLabel(it)) },
        )
    }

    SettingsGroup(R.string.settings_group_phone) {
        MenuRow(
            R.drawable.ic_set_language,
            stringResource(R.string.settings_language),
            { onOpen(SettingsSection.LANGUAGE) },
        )
        MenuRow(
            R.drawable.ic_set_theme,
            stringResource(R.string.settings_theme),
            { onOpen(SettingsSection.THEME) },
        )
        MenuRow(
            R.drawable.ic_set_permissions,
            stringResource(R.string.settings_permissions),
            { onOpen(SettingsSection.PERMISSIONS) },
        )
    }
}

/** A heading and its rows in one card. */
@Composable
private fun SettingsGroup(@StringRes title: Int, rows: @Composable ColumnScope.() -> Unit) {
    SectionHeading(stringResource(title), Modifier.padding(top = 8.dp))
    Panel(padding = 0.dp, spacing = 0.dp, content = rows)
}

/** Logging out. Not red and not behind a question, because it deletes nothing. */
@Composable
private fun LogOutSection(onLogOut: () -> Unit) {
    OutlinedButton(
        onClick = onLogOut,
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text(stringResource(R.string.auth_sign_out), style = MaterialTheme.typography.titleMedium)
    }
    // Said plainly, because "log out" sounds like "delete my things" to anybody who has
    // ever lost a photo album to an app.
    Text(
        stringResource(R.string.auth_sign_out_detail),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * The few seconds the last save can take. Nothing here leads away and Back waits, because leaving
 * Settings would call the logout off while the patient believes it is done.
 */
@Composable
private fun LoggingOutPage() {
    BackHandler {}
    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_settings), onBack = null) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            LoadingState(stringResource(R.string.auth_signing_out))
        }
    }
}

/** The clear-data row, red and behind a confirmation. */
@Composable
private fun ClearDataRow(onConfirm: () -> Unit) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    Panel(Modifier.padding(top = 8.dp), padding = 0.dp) {
        MenuRow(
            R.drawable.ic_set_clear,
            stringResource(R.string.settings_clear_data),
            { showDialog = true },
            tone = PanelTone.BLUSH,
            danger = true,
        )
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.settings_clear_confirm_title)) },
            text = { Text(stringResource(R.string.settings_clear_confirm_text)) },
            confirmButton = {
                TextButton(onClick = { showDialog = false; onConfirm() }) {
                    Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error)
                }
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
    onSignedOut: () -> Unit,
    onOpenBackup: () -> Unit = {},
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
                SettingsSection.ACCOUNT -> AccountSettings(viewModel)
                SettingsSection.GOAL -> GoalSettings(s, viewModel)
                SettingsSection.LANGUAGE -> LanguagePicker()

                SettingsSection.PERMISSIONS -> PermissionsSettings(s, viewModel)

                SettingsSection.NOTIFICATIONS -> RemindersSettings(s, viewModel)

                SettingsSection.THEME -> ThemeSettings(s, viewModel)

                SettingsSection.CAMERA -> CameraSettings(s, viewModel)
                SettingsSection.DOCTOR -> FamilySection(LinkRole.DOCTOR, onOpenBackup)
                SettingsSection.FAMILY -> FamilySection(LinkRole.CAREGIVER, onOpenBackup)
                SettingsSection.VISIT -> VisitSettings(s, viewModel)

                SettingsSection.BACKUP -> {
                    BackupSection(s, viewModel, onAccountDeleted = onSignedOut)
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    ExportSection(viewModel)
                }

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
    SettingsSection.ACCOUNT -> R.string.auth_account
    SettingsSection.GOAL -> R.string.settings_change_goal
    SettingsSection.LANGUAGE -> R.string.settings_language
    SettingsSection.PERMISSIONS -> R.string.settings_permissions
    SettingsSection.NOTIFICATIONS -> R.string.settings_reminders
    SettingsSection.THEME -> R.string.settings_theme
    SettingsSection.CAMERA -> R.string.settings_camera
    SettingsSection.BACKUP -> R.string.backup_title
    SettingsSection.FAMILY -> R.string.family_title
    SettingsSection.DOCTOR -> R.string.doctor_link_title
    SettingsSection.VISIT -> R.string.label_next_visit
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
    val camera = rememberCameraPermission()
    val steps = rememberStepPermission()
    val notifications = rememberNotificationPermission()
    val exactAlarms = rememberExactAlarmPermission()
    val location = rememberLocationPermission()

    // Every permission the patient can actually grant or refuse, each saying plainly what it
    // is for and whether it is on. The install-time ones (internet, network state, starting
    // at boot) are deliberately not listed: nobody can change them, and a row that cannot be
    // acted on only makes the ones that can harder to find.
    PermissionRow(R.string.perm_camera, R.string.perm_camera_why, camera)
    PermissionRow(R.string.perm_steps, R.string.perm_steps_why, steps)
    PermissionRow(R.string.perm_location, R.string.perm_location_why, location)
    PermissionRow(R.string.perm_notifications, R.string.perm_notifications_why, notifications)
    PermissionRow(R.string.perm_exact, R.string.perm_exact_why, exactAlarms)

    if (camera.granted && steps.granted && notifications.granted && exactAlarms.granted && location.granted) {
        Text(stringResource(R.string.settings_permissions_all_set), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * One permission: what it is, what it is for, and whether it is on.
 *
 * Refused ones are not hidden or pushed to the bottom. Somebody who said no to the camera six
 * weeks ago and cannot work out why the exercise screen is blank needs to find that here.
 */
@Composable
private fun PermissionRow(
    @StringRes name: Int,
    @StringRes why: Int,
    state: PermissionState,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    stringResource(if (state.granted) R.string.perm_allowed else R.string.perm_denied),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.granted) StatusColors.good else StatusColors.warning,
                )
            }
            Text(stringResource(why), style = MaterialTheme.typography.bodySmall)
            if (!state.granted) {
                OutlinedButton(onClick = state.request, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.perm_allow))
                }
            }
        }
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
    SwitchRow(stringResource(R.string.settings_animations_on), s.animationsOn, viewModel::setAnimationsOn)
    Text(stringResource(R.string.settings_animations_detail), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.settings_text_size), style = MaterialTheme.typography.titleMedium)
    RadioOptions(
        options = com.physiosaathi.ui.theme.TextSize.entries,
        selected = s.textSize,
        label = { stringResource(textSizeLabel(it)) },
        onSelect = viewModel::setTextSize,
    )
}

@StringRes
private fun textSizeLabel(size: com.physiosaathi.ui.theme.TextSize): Int = when (size) {
    com.physiosaathi.ui.theme.TextSize.NORMAL -> R.string.settings_text_normal
    com.physiosaathi.ui.theme.TextSize.LARGE -> R.string.settings_text_large
    com.physiosaathi.ui.theme.TextSize.EXTRA_LARGE -> R.string.settings_text_extra_large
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

    // Only the notification warning stays. Exact alarms are asked for on the Permissions page
    // with every other permission; a reminder that will arrive a few minutes late is still a
    // reminder, so it does not belong here beside the switches that decide whether to send one.
    if (!notifications.granted) {
        WarningCard(stringResource(R.string.settings_notifications_off), stringResource(R.string.action_allow_notifications), notifications.request)
    }

    SwitchRow(stringResource(R.string.settings_exercise_reminders), s.exerciseRemindersOn, viewModel::setExerciseRemindersOn)
    if (s.exerciseRemindersOn) {
        Text(stringResource(R.string.settings_exercise_reminders_hint), style = MaterialTheme.typography.bodyMedium)
        TimeChips(times = s.exerciseReminderTimes, onChange = viewModel::setExerciseReminderTimes)
    }
    SwitchRow(stringResource(R.string.settings_medicine_reminders), s.medicineRemindersOn, viewModel::setMedicineRemindersOn)
    Text(stringResource(R.string.settings_medicine_reminders_hint), style = MaterialTheme.typography.bodyMedium)

    // Battery savers on some phones quietly stop reminder alarms. There is no way to
    // detect that from inside the app, so say it plainly when the phone is optimising
    // this app, and let the patient prove reminders work with a test one.
    val context = LocalContext.current
    val batteryOptimised = remember(context) {
        val power = context.getSystemService(PowerManager::class.java)
        power != null && !power.isIgnoringBatteryOptimizations(context.packageName)
    }
    if (batteryOptimised) {
        WarningCard(
            stringResource(R.string.settings_battery_warning),
            stringResource(R.string.action_open_battery_settings),
        ) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    OutlinedButton(
        onClick = { com.physiosaathi.reminders.SnoozeReceiver.scheduleTest(context) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text(stringResource(R.string.settings_test_reminder)) }
    Text(stringResource(R.string.settings_test_reminder_detail), style = MaterialTheme.typography.bodySmall)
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

/**
 * Saving the patient's records to their account (Firestore).
 *
 * First the one decision -- whether a copy may leave this phone at all -- and only when that is
 * on, the controls that act on it. The switch is a real opt-out: SyncRepository refuses to
 * send or fetch anything while it is off, so it cannot quietly mean nothing.
 *
 * Changes are saved by themselves; the button is there for "now". Nobody is asked for a
 * password here, because they are already logged in -- except to delete the account.
 */
@Composable
private fun BackupSection(s: UserSettings, viewModel: SettingsViewModel, onAccountDeleted: () -> Unit) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SwitchRow(stringResource(R.string.backup_allowed), s.backupAllowed, viewModel::setBackupAllowed)
    Text(
        stringResource(if (s.backupAllowed) R.string.backup_allowed_on else R.string.backup_allowed_off),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (s.backupAllowed) SavingControls(s, backup, viewModel)

    when (val outcome = backup.outcome) {
        is SyncOutcome.UploadedAt -> BackupGood(R.string.backup_uploaded)
        SyncOutcome.Restored -> BackupGood(R.string.backup_restored)
        SyncOutcome.AlreadyUpToDate -> BackupGood(R.string.backup_up_to_date)
        SyncOutcome.BackupDeleted -> BackupGood(R.string.backup_deleted)
        // They are on the login page by now.
        SyncOutcome.AccountDeleted -> Unit
        SyncOutcome.NotAllowed -> BackupBad(R.string.backup_allowed_off)
        is SyncOutcome.Failed -> BackupBad(backupErrorText(outcome.kind, account?.googleSubject != null))
        // Never resolved for them: picking a side here means silently deleting somebody's
        // exercise history, and they would not find out until they went looking for it.
        is SyncOutcome.BothChanged -> {
            BackupBad(R.string.backup_both_changed)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = viewModel::keepThisPhone,
                    enabled = !backup.busy,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.backup_keep_phone)) }
                OutlinedButton(
                    onClick = viewModel::useTheBackup,
                    enabled = !backup.busy,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.backup_use_backup)) }
            }
        }
        null -> Unit
    }

    // Offered whether or not saving is allowed: somebody who just turned it off may well want
    // what was already sent to go too.
    DeleteFromServer(
        enabled = !backup.busy,
        google = account?.googleSubject != null,
        onDeleteBackup = viewModel::deleteBackup,
        onDeleteAccount = { password ->
            if (account?.googleSubject != null) viewModel.deleteGoogleAccount(context, onAccountDeleted)
            else viewModel.deleteAccount(password, onAccountDeleted)
        },
    )
}

@Composable
private fun SavingControls(s: UserSettings, backup: BackupUiState, viewModel: SettingsViewModel) {
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(stringResource(R.string.backup_explain), style = MaterialTheme.typography.bodyMedium)

    Button(
        onClick = viewModel::backUpNow,
        enabled = !backup.busy,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.backup_now)) }

    Text(
        backup.lastSyncedAt?.let {
            stringResource(R.string.backup_last, DateFormat.getDateTimeInstance().format(Date(it)))
        } ?: stringResource(R.string.backup_never),
        style = MaterialTheme.typography.bodySmall,
    )

    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    SwitchRow(stringResource(R.string.backup_auto), s.autoBackupOn, viewModel::setAutoBackupOn)
    Text(
        stringResource(if (s.autoBackupOn) R.string.backup_auto_on else R.string.backup_auto_off),
        style = MaterialTheme.typography.bodyMedium,
    )
    s.lastAutoBackupAt?.let { at ->
        Text(
            stringResource(
                if (s.lastAutoBackupSucceeded == true) R.string.backup_auto_last_ok
                else R.string.backup_auto_last_failed,
                DateFormat.getDateTimeInstance().format(Date(at)),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }

}

/**
 * Deleting what is in the cloud.
 *
 * Google Play requires an app that lets people create an account to let them delete it, and a
 * rehabilitation app holding somebody's history should honour that whether or not a store asked.
 *
 * Deleting the account asks for the password again, or for Google: a phone left unlocked on a
 * table must not be enough. Both confirm first, and the confirmation says what is NOT deleted, because the fear worth
 * answering here is "will this wipe my exercises?" -- it will not.
 */
@Composable
private fun DeleteFromServer(
    enabled: Boolean,
    google: Boolean,
    onDeleteBackup: () -> Unit,
    /** Given the password they typed, or nothing for a [google] account. */
    onDeleteAccount: (String) -> Unit,
) {
    var confirming by remember { mutableStateOf<DeleteWhat?>(null) }
    var password by remember { mutableStateOf("") }
    val close = {
        confirming = null
        password = ""
    }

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
            onDismissRequest = close,
            title = {
                Text(
                    stringResource(
                        if (what == DeleteWhat.BACKUP) R.string.backup_confirm_backup_title
                        else R.string.backup_confirm_account_title
                    )
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(
                            if (what == DeleteWhat.BACKUP) R.string.backup_confirm_backup_body
                            else R.string.backup_confirm_account_body
                        )
                    )
                    if (what == DeleteWhat.ACCOUNT) {
                        if (google) {
                            Text(stringResource(R.string.backup_delete_google_prompt))
                        } else {
                            PasswordField(password, { password = it }, R.string.auth_password, ImeAction.Done)
                        }
                    }
                }
            },
            confirmButton = {
                val ready = what == DeleteWhat.BACKUP || google || password.isNotEmpty()
                TextButton(
                    enabled = ready,
                    onClick = {
                        val typed = password
                        close()
                        if (what == DeleteWhat.BACKUP) onDeleteBackup() else onDeleteAccount(typed)
                    },
                ) {
                    Text(
                        stringResource(R.string.action_delete),
                        color = if (ready) StatusColors.warning else Color.Unspecified,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = close) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@StringRes
internal fun backupErrorText(kind: SyncErrorKind, google: Boolean): Int = when (kind) {
    SyncErrorKind.OFFLINE -> R.string.backup_err_offline
    SyncErrorKind.CANNOT_REACH_SERVER -> R.string.backup_err_server
    SyncErrorKind.SIGN_IN_REFUSED -> R.string.backup_err_refused
    SyncErrorKind.SIGNED_OUT -> R.string.backup_err_signed_out
    SyncErrorKind.TOO_SOON -> R.string.backup_err_too_soon
    SyncErrorKind.TOO_MANY_TRIES -> R.string.backup_err_too_many_tries
    SyncErrorKind.SERVER_PROBLEM -> R.string.backup_err_problem
    SyncErrorKind.BACKUP_TOO_NEW -> R.string.backup_err_too_new
    SyncErrorKind.CLOUD_NOT_SET_UP -> R.string.backup_err_cloud_not_set_up
    SyncErrorKind.EMAIL_NOT_VERIFIED -> R.string.backup_err_email_not_verified
    SyncErrorKind.VERIFY_EMAIL_NOT_SENT -> R.string.err_verify_email_not_sent
    SyncErrorKind.LINK_GONE -> R.string.err_link_gone
    SyncErrorKind.SHARE_ID_NOT_FOUND -> R.string.err_share_id_not_found
    SyncErrorKind.PATIENT_EMAIL_NOT_FOUND -> R.string.err_patient_email_not_found
    SyncErrorKind.REQUEST_WAITING -> R.string.err_request_waiting
    SyncErrorKind.REQUEST_DECLINED -> R.string.err_request_declined
    SyncErrorKind.REQUEST_TOO_SOON -> R.string.err_request_too_soon
    SyncErrorKind.REQUEST_GONE -> R.string.err_request_gone
    SyncErrorKind.PLAN_CHANGED -> R.string.err_plan_changed
    SyncErrorKind.PLAN_TOO_SOON -> R.string.err_plan_too_soon
    SyncErrorKind.NO_BACKUP_THERE ->
        if (google) R.string.backup_err_no_backup_google else R.string.backup_err_no_backup
    SyncErrorKind.PASSWORD_ACCOUNT_EXISTS -> R.string.backup_err_password_account_exists
    SyncErrorKind.GOOGLE_REFUSED -> R.string.backup_err_google_refused
    SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT -> R.string.backup_err_different_google
    SyncErrorKind.INVITE_INVALID -> R.string.err_invite_invalid
    SyncErrorKind.ALREADY_LINKED -> R.string.err_already_linked
    SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER -> R.string.err_account_exists_server
}

@Composable
private fun BackupGood(@StringRes res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.bodyMedium, color = StatusColors.good)
}

@Composable
private fun BackupBad(@StringRes res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.bodyMedium, color = StatusColors.warning)
}

private enum class DeleteWhat { BACKUP, ACCOUNT }

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = StatusColors.brand)
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

/** The account: who is signed in, and changing the password. */
@Composable
private fun AccountSettings(viewModel: SettingsViewModel) {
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

        if (signedInAs.googleSubject != null) {
            // Their password is Google's to change; there is none here.
            Text(stringResource(R.string.auth_google_account_note), style = MaterialTheme.typography.bodyMedium)
        } else if (!changing) {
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
                is PasswordChangeState.Failed -> BackupBad(backupErrorText(c.kind, google = false))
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
    }

}

/**
 * Which camera watches the exercise.
 *
 * This used to sit on the permissions page because it was camera-shaped, which made the
 * permissions page a place where two unrelated kinds of thing lived.
 */
@Composable
private fun CameraSettings(s: UserSettings, viewModel: SettingsViewModel) {
    RadioOptions(
        options = listOf(true, false),
        selected = s.useFrontCamera,
        label = { front -> stringResource(if (front) R.string.settings_camera_front else R.string.settings_camera_back) },
        onSelect = viewModel::setUseFrontCamera,
    )
}

/**
 * A locked copy of everything, in a file the patient keeps.
 *
 * Works with no account and no server, which is the point: the server backup asks a
 * family to run a server, and most will not. The password is asked for each time and
 * never saved.
 */
@Composable
private fun ExportSection(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val message by viewModel.exportMessage.collectAsStateWithLifecycle()
    var password by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf<String?>(null) }  // "export" or "import"
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }

    val createFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) viewModel.exportToFile(context, uri, password)
        password = ""
    }
    val openFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingImport = uri
            asking = "import"
        }
    }

    Text(stringResource(R.string.export_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.export_detail), style = MaterialTheme.typography.bodyMedium)
    Button(
        onClick = { asking = "export" },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.action_export_file)) }
    OutlinedButton(
        onClick = { openFile.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.action_import_file)) }
    message?.let {
        Text(stringResource(it), style = MaterialTheme.typography.bodyMedium)
    }

    asking?.let { mode ->
        AlertDialog(
            onDismissRequest = { asking = null; password = "" },
            title = {
                Text(
                    stringResource(
                        if (mode == "export") R.string.export_password_title
                        else R.string.import_password_title,
                    ),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (mode == "import") {
                        Text(stringResource(R.string.import_warning), style = MaterialTheme.typography.bodyMedium)
                    }
                    PasswordField(password, { password = it }, R.string.auth_password)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = password.length >= 6,
                    onClick = {
                        if (mode == "export") {
                            createFile.launch("physio-saathi-copy.txt")
                        } else {
                            pendingImport?.let { uri -> viewModel.importFromFile(context, uri, password) }
                            password = ""
                        }
                        asking = null
                    },
                ) { Text(stringResource(R.string.action_next)) }
            },
            dismissButton = {
                TextButton(onClick = { asking = null; password = "" }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}


/** The next visit, which Home shows and the report is for. */
@Composable
private fun VisitSettings(s: UserSettings, viewModel: SettingsViewModel) {
    Panel {
        DateField(
            label = stringResource(R.string.label_next_visit),
            date = s.nextVisit,
            onDateChange = { viewModel.saveDetails(s.patientName, s.doctorName, it) },
        )
        if (s.nextVisit != null) {
            TextButton(
                onClick = { viewModel.saveDetails(s.patientName, s.doctorName, null) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.profile_clear_visit))
            }
        }
        Text(
            stringResource(R.string.settings_visit_detail),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Why they use the app. It decides which charts Progress shows and never touches the plan,
 * which the note says first.
 */
@Composable
private fun GoalSettings(s: UserSettings, viewModel: SettingsViewModel) {
    Text(stringResource(R.string.profile_goal_note), style = MaterialTheme.typography.bodyLarge)
    Goal.entries.forEach { goal ->
        val chosen = s.profile.goal == goal
        Panel(outlined = chosen, onClick = { viewModel.setProfile(s.profile.copy(goal = goal)) }) {
            Row(
                Modifier.semantics { selected = chosen },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(goalLabel(goal)), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(goalDetail(goal)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (chosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
            }
        }
    }
}

@StringRes
private fun goalLabel(goal: Goal): Int = when (goal) {
    Goal.RECOVER -> R.string.goal_recover
    Goal.LOSE_WEIGHT -> R.string.goal_lose_weight
    Goal.GET_STRONGER -> R.string.goal_get_stronger
    Goal.STAY_HEALTHY -> R.string.goal_stay_healthy
    Goal.MANAGE_CONDITION -> R.string.goal_manage_condition
}

@StringRes
private fun goalDetail(goal: Goal): Int = when (goal) {
    Goal.RECOVER -> R.string.goal_recover_detail
    Goal.LOSE_WEIGHT -> R.string.goal_lose_weight_detail
    Goal.GET_STRONGER -> R.string.goal_get_stronger_detail
    Goal.STAY_HEALTHY -> R.string.goal_stay_healthy_detail
    Goal.MANAGE_CONDITION -> R.string.goal_manage_condition_detail
}
