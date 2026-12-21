package com.physiosaathi.ui.caregiver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.Credentials
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.CaregiverSummary
import com.physiosaathi.domain.CustomExercise
import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.ProposalExercise
import com.physiosaathi.domain.ProposalProblem
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.components.CardArt
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.components.cardArt
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.history.ProgressSection
import com.physiosaathi.ui.home.DialTile
import com.physiosaathi.ui.session.DemoThumbnail
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.settings.backupErrorText
import com.physiosaathi.ui.theme.StatusColors
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlin.math.abs

/**
 * "I'm a family member" / "I'm a doctor": sign in with your own account, then follow
 * their progress.
 *
 * Reached from the sign-in screen, from onboarding, and from Settings, because a family
 * member may arrive at any of those: a fresh install, or a phone that is also a
 * patient's. Everything shown is read-only, and labelled with how old it is -- the
 * figures are as of the patient's last backup, never live.
 *
 * Drawn with the patient's own components, not a second design: the Home today-tiles,
 * the Progress charts, the Plan exercise cards with their moving thumbnails, the same
 * cards, headings and 56dp buttons. A family member who also uses the app as a patient
 * should not have to learn it twice, and a doctor glancing between the patient's phone
 * and their own should see the same figures drawn the same way.
 */
@Composable
fun CaregiverScreen(
    onBack: () -> Unit,
    entryRole: LinkRole = LinkRole.CAREGIVER,
    viewModel: CaregiverViewModel = viewModel(
        key = "caregiver-${entryRole.name}",
        factory = CaregiverViewModel.factory(entryRole),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            PhysioTopBar(
                stringResource(
                    if (entryRole == LinkRole.DOCTOR) R.string.doctor_title
                    else R.string.caregiver_title,
                ),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state.phase) {
                CaregiverPhase.LOADING -> LoadingState()
                CaregiverPhase.SIGN_IN -> SignInForm(state, viewModel)
                CaregiverPhase.DASHBOARD -> Dashboard(state, viewModel)
            }
        }
    }
}

/** Checking for a saved sign-in. A spinner with words, never a blank screen. */
@Composable
internal fun LoadingState() {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator()
        Text(stringResource(R.string.caregiver_loading), style = MaterialTheme.typography.bodyLarge)
    }
}

/** A section heading, as on Progress: large, in the brand red, nothing else red. */
@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = StatusColors.brand)
}

/** A small pill label, as the level badge on Home: filled container, bold label. */
@Composable
internal fun Pill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

// ----- sign-in ---------------------------------------------------------------------------

@Composable
private fun SignInForm(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    val context = LocalContext.current

    // The same opening as the patient's sign-in: a brand-red headline, then the fields.
    Text(
        stringResource(
            if (viewModel.entryRole == LinkRole.DOCTOR) R.string.doctor_title
            else R.string.caregiver_title,
        ),
        style = MaterialTheme.typography.headlineSmall,
        color = StatusColors.brand,
    )
    Text(
        stringResource(
            if (viewModel.entryRole == LinkRole.DOCTOR) R.string.doctor_intro
            else R.string.caregiver_intro,
        ),
        style = MaterialTheme.typography.bodyLarge,
    )

    OutlinedTextField(
        value = state.address,
        onValueChange = viewModel::setAddress,
        label = { Text(stringResource(R.string.backup_address)) },
        placeholder = { Text(stringResource(R.string.backup_address_hint)) },
        supportingText = { Text(stringResource(R.string.caregiver_address_detail)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.email,
        onValueChange = viewModel::setEmail,
        label = { Text(stringResource(R.string.auth_email)) },
        isError = state.emailMalformed,
        supportingText = if (state.emailMalformed) {
            { Text(stringResource(R.string.err_email_malformed)) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(
        value = state.password,
        onChange = viewModel::setPassword,
        label = R.string.auth_password,
        isError = state.passwordTooShort,
        supportingText = if (state.passwordTooShort) {
            stringResource(R.string.err_password_short, Credentials.MIN_PASSWORD)
        } else {
            stringResource(R.string.caregiver_password_detail, Credentials.MIN_PASSWORD)
        },
    )
    InviteCodeField(
        value = state.inviteCode,
        onChange = viewModel::setInviteCode,
        detail = stringResource(R.string.caregiver_code_detail),
        formatError = state.codeFormatError,
    )

    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Button(
        onClick = viewModel::signInWithPassword,
        enabled = state.signInReady,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(
            stringResource(
                if (state.createAccount) R.string.caregiver_create_action else R.string.auth_sign_in,
            ),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    TextButton(
        onClick = { viewModel.setCreateAccount(!state.createAccount) },
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(
            stringResource(
                if (state.createAccount) R.string.caregiver_have_account
                else R.string.caregiver_new_here,
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
    }

    if (viewModel.googleOffered) {
        HorizontalDivider()
        OutlinedButton(
            onClick = { viewModel.signInWithGoogle(context) },
            enabled = state.googleReady,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(stringResource(R.string.auth_google), style = MaterialTheme.typography.titleMedium) }
    }

    CaregiverMessages(state)
}

// ----- dashboard -------------------------------------------------------------------------

@Composable
private fun Dashboard(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    // Refreshing or switching patient keeps the figures on screen under a progress
    // bar, rather than blanking a dashboard somebody is in the middle of reading.
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

    if (state.patients.size > 1) {
        SectionTitle(
            stringResource(
                if (viewModel.entryRole == LinkRole.DOCTOR) R.string.doctor_patients_title
                else R.string.caregiver_patients_title,
            ),
        )
        state.patients.forEach { patient ->
            PatientRow(
                patient = patient,
                selected = patient.email == state.selectedEmail,
                enabled = !state.busy,
                onClick = { viewModel.selectPatient(patient.email) },
            )
        }
    }

    val patient = state.patient
    if (state.patients.isEmpty()) {
        EmptyCard(
            icon = R.drawable.ic_set_family,
            text = stringResource(R.string.caregiver_no_patients),
        )
    } else if (patient != null) {
        PatientDashboard(patient)
        if (patient.patient.role == LinkRole.DOCTOR) {
            DoctorProposalComposer(state, viewModel)
        }
    }

    CaregiverMessages(state)

    FilledTonalButton(
        onClick = viewModel::refresh,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(stringResource(R.string.caregiver_refresh), style = MaterialTheme.typography.titleMedium)
    }

    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    SectionTitle(stringResource(R.string.caregiver_link_another))
    InviteCodeField(
        value = state.linkCode,
        onChange = viewModel::setLinkCode,
        detail = stringResource(R.string.caregiver_code_detail),
        formatError = state.codeFormatError,
    )
    OutlinedButton(
        onClick = viewModel::linkWithCode,
        enabled = !state.busy && state.linkCode.isNotBlank(),
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(stringResource(R.string.caregiver_link_action), style = MaterialTheme.typography.titleMedium)
    }

    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    OutlinedButton(
        onClick = viewModel::signOut,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(stringResource(R.string.auth_sign_out), style = MaterialTheme.typography.titleMedium)
    }
    Text(
        stringResource(R.string.caregiver_sign_out_detail),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * One person in the selector: a full-width card row, like the Settings list, rather
 * than a chip that truncates an email address. The selected row carries a brand-red
 * border (a thin mark, which the red rule allows) and a tick.
 */
@Composable
private fun PatientRow(
    patient: LinkedPatient,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // LocalConfiguration, not Locale.getDefault(): the latter is not observed by
    // composition, so dates would keep the old language (lint: NonObservableLocale).
    val locale = LocalConfiguration.current.locales[0]
    Card(
        onClick = onClick,
        enabled = enabled,
        border = if (selected) BorderStroke(2.dp, StatusColors.brand) else null,
        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected },
    ) {
        Row(
            Modifier.padding(16.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_profile),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    patient.email,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        if (patient.role == LinkRole.DOCTOR) R.string.doctor_title
                        else R.string.caregiver_title,
                    ) + " · " + (
                        patient.backupUpdatedAtMillis?.let { updatedAt ->
                            stringResource(
                                R.string.caregiver_backup_on,
                                DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
                                    .format(Date(updatedAt)),
                            )
                        } ?: stringResource(R.string.caregiver_no_backup_short)
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = StatusColors.brand,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/** An empty state in a card, with the same icon-in-a-circle the other cards use. */
@Composable
internal fun EmptyCard(icon: Int, text: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * One patient's progress. No edit controls anywhere: this screen only looks. (The
 * doctor's composer below the dashboard proposes; it does not edit either.)
 */
@Composable
private fun PatientDashboard(patient: DashboardPatient) {
    val locale = LocalConfiguration.current.locales[0]
    val summary = patient.summary

    // Who this is, how they are linked, and how old the figures are -- before any
    // figure, so nothing below can be mistaken for live.
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.cardArt(CardArt.PLAN).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                patient.name ?: patient.patient.email,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (patient.name != null) {
                Text(
                    patient.patient.email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(
                    stringResource(
                        if (patient.patient.role == LinkRole.DOCTOR) R.string.doctor_title
                        else R.string.caregiver_title,
                    ),
                )
                Pill(stringResource(R.string.caregiver_read_only))
            }
            patient.backupUpdatedAtMillis?.let { updatedAt ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_clock),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        stringResource(
                            R.string.caregiver_as_of_backup,
                            DateFormat.getDateTimeInstance(
                                DateFormat.MEDIUM,
                                DateFormat.SHORT,
                                locale,
                            ).format(Date(updatedAt)),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    patient.fetchedAtMillis?.let { fetchedAt ->
        FamilyWarning(
            stringResource(
                R.string.caregiver_offline_cached,
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                    .format(Date(fetchedAt)),
            ),
        )
    }
    patient.backupUpdatedAtMillis?.let { updatedAt ->
        if (CaregiverSummary.isStale(updatedAt, System.currentTimeMillis())) {
            FamilyWarning(stringResource(R.string.caregiver_stale))
        }
    }

    if (patient.noBackupYet || summary == null) {
        EmptyCard(
            icon = R.drawable.ic_set_backup,
            text = stringResource(R.string.caregiver_no_backup_yet),
        )
        return
    }

    TodayTiles(patient, summary)
    WeekCard(patient, summary)
    PainCard(summary)

    // The patient's own Progress charts, drawn by the patient's own code from the
    // backup: weekly adherence, range of motion, steps.
    patient.trends?.let { trends -> ProgressSection(trends) }

    PlanCard(patient)
    MedicinesCard(patient)
    if (patient.patient.role == LinkRole.DOCTOR) {
        RomCard(summary)
    }
}

/**
 * Today at a glance, in Home's tiles: the same dials the patient sees, so "3 of 4"
 * means the same thing on both phones.
 */
@Composable
private fun TodayTiles(patient: DashboardPatient, summary: CaregiverSummary) {
    val locale = LocalConfiguration.current.locales[0]
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.home_overview_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        patient.nextVisitEpochDay?.let { day ->
            Text(
                stringResource(
                    R.string.home_overview_visit,
                    formatDate(LocalDate.ofEpochDay(day)),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val tiles = buildList<@Composable (Modifier) -> Unit> {
        add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_today_exercises),
                icon = R.drawable.ic_activity_exercise,
                fraction = fractionOf(summary.exercisesTodayDone, summary.exercisesTodayPlanned),
                value = summary.exercisesTodayDone.toString(),
                unit = stringResource(R.string.home_meds_of, summary.exercisesTodayPlanned),
                caption = if (summary.exercisesTodayPlanned == 0) {
                    stringResource(R.string.caregiver_nothing_planned)
                } else {
                    stringResource(R.string.caregiver_exercises_7d) + ": " + stringResource(
                        R.string.caregiver_done_of,
                        summary.exercisesWeekDone,
                        summary.exercisesWeekPlanned,
                    )
                },
                spoken = stringResource(R.string.caregiver_today_exercises) + ": " +
                    stringResource(
                        R.string.caregiver_done_of,
                        summary.exercisesTodayDone,
                        summary.exercisesTodayPlanned,
                    ),
                art = CardArt.RESUME,
                modifier = m,
            )
        }
        add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_today_medicines),
                icon = R.drawable.ic_medicine,
                fraction = fractionOf(summary.medicinesTodayTaken, summary.medicinesTodayPlanned),
                value = summary.medicinesTodayTaken.toString(),
                unit = stringResource(R.string.home_meds_of, summary.medicinesTodayPlanned),
                caption = if (summary.medicinesTodayPlanned == 0) {
                    stringResource(R.string.caregiver_nothing_planned)
                } else {
                    stringResource(R.string.caregiver_medicines_7d) + ": " + stringResource(
                        R.string.caregiver_done_of,
                        summary.medicinesWeekTaken,
                        summary.medicinesWeekPlanned,
                    ) + (summary.medicineAdherenceWeekPercent?.let { percent ->
                        " (" + stringResource(R.string.caregiver_percent, percent) + ")"
                    } ?: "")
                },
                spoken = stringResource(R.string.caregiver_today_medicines) + ": " +
                    stringResource(
                        R.string.caregiver_done_of,
                        summary.medicinesTodayTaken,
                        summary.medicinesTodayPlanned,
                    ),
                art = CardArt.MEDS,
                modifier = m,
            )
        }
        add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_streak),
                icon = R.drawable.ic_streak_flame,
                fraction = null,
                value = summary.streakDays.toString(),
                unit = null,
                caption = summary.lastSessionDay?.let { day ->
                    stringResource(
                        R.string.caregiver_last_session_on,
                        formatDate(LocalDate.ofEpochDay(day)),
                    )
                } ?: stringResource(R.string.caregiver_never_session),
                spoken = pluralStringResource(
                    R.plurals.home_streak_days,
                    summary.streakDays,
                    summary.streakDays,
                ),
                art = CardArt.STREAK,
                modifier = m,
            )
        }
        add { m ->
            DialTile(
                title = stringResource(R.string.caregiver_pain_latest),
                icon = R.drawable.ic_check,
                fraction = summary.latestPainScore?.let { it / 10f },
                value = summary.latestPainScore?.toString()
                    ?: stringResource(R.string.session_stat_pending),
                unit = summary.latestPainScore?.let { stringResource(R.string.caregiver_of_10) },
                caption = summary.painAverageWeek?.let { average ->
                    stringResource(R.string.caregiver_pain_avg_7) + ": " +
                        String.format(locale, "%.1f", average)
                } ?: stringResource(R.string.caregiver_pain_none),
                spoken = stringResource(R.string.caregiver_pain_latest) + ": " +
                    (summary.latestPainScore?.let { score ->
                        stringResource(R.string.caregiver_pain_of_10, score)
                    } ?: stringResource(R.string.caregiver_pain_none)),
                art = CardArt.ACCURACY,
                modifier = m,
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun fractionOf(done: Int, planned: Int): Float? =
    if (planned <= 0) null else (done.toFloat() / planned).coerceIn(0f, 1f)

/** The week behind today, as bars against the plan rather than bare fractions. */
@Composable
private fun WeekCard(patient: DashboardPatient, summary: CaregiverSummary) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.caregiver_week_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            BarRow(
                label = stringResource(R.string.caregiver_exercises_7d),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.exercisesWeekDone,
                    summary.exercisesWeekPlanned,
                ),
                fraction = fractionOf(summary.exercisesWeekDone, summary.exercisesWeekPlanned),
            )
            BarRow(
                label = stringResource(R.string.caregiver_medicines_7d),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.medicinesWeekTaken,
                    summary.medicinesWeekPlanned,
                ) + (summary.medicineAdherenceWeekPercent?.let { percent ->
                    " (" + stringResource(R.string.caregiver_percent, percent) + ")"
                } ?: ""),
                fraction = fractionOf(summary.medicinesWeekTaken, summary.medicinesWeekPlanned),
            )
            if (patient.patient.role == LinkRole.DOCTOR) {
                SummaryRow(
                    label = stringResource(R.string.doctor_sessions_7d),
                    value = summary.sessionsWeek.toString(),
                )
                SummaryRow(
                    label = stringResource(R.string.doctor_sessions_30d),
                    value = summary.sessionsMonth.toString(),
                )
            }
            SummaryRow(
                label = stringResource(R.string.caregiver_last_session),
                value = summary.lastSessionDay?.let { day ->
                    formatDate(LocalDate.ofEpochDay(day))
                } ?: stringResource(R.string.caregiver_never_session),
            )
            patient.nextVisitEpochDay?.let { day ->
                SummaryRow(
                    label = stringResource(R.string.caregiver_next_visit),
                    value = formatDate(LocalDate.ofEpochDay(day)),
                )
            }
        }
    }
}

/**
 * Pain on its 0-10 scale, latest and the two weekly averages as bars on the same
 * scale, so a change is visible before it is read. The bar is a thin caution-coloured
 * mark, never a red block: red still means stop, and a pain score is a report, not
 * an instruction.
 */
@Composable
private fun PainCard(summary: CaregiverSummary) {
    val locale = LocalConfiguration.current.locales[0]
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.caregiver_pain_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (summary.latestPainScore == null &&
                summary.painAverageWeek == null &&
                summary.painAveragePreviousWeek == null
            ) {
                Text(
                    stringResource(R.string.caregiver_pain_none),
                    style = MaterialTheme.typography.bodyLarge,
                )
                return@Column
            }
            summary.latestPainScore?.let { score ->
                BarRow(
                    label = stringResource(R.string.caregiver_pain_latest),
                    value = stringResource(R.string.caregiver_pain_of_10, score),
                    fraction = score / 10f,
                    barColor = StatusColors.caution,
                )
            }
            summary.painAverageWeek?.let { average ->
                BarRow(
                    label = stringResource(R.string.caregiver_pain_avg_7),
                    value = String.format(locale, "%.1f", average),
                    fraction = (average / 10.0).toFloat().coerceIn(0f, 1f),
                    barColor = StatusColors.caution,
                )
            }
            summary.painAveragePreviousWeek?.let { average ->
                BarRow(
                    label = stringResource(R.string.caregiver_pain_avg_prev),
                    value = String.format(locale, "%.1f", average),
                    fraction = (average / 10.0).toFloat().coerceIn(0f, 1f),
                    barColor = StatusColors.caution,
                )
            }
            val week = summary.painAverageWeek
            val previous = summary.painAveragePreviousWeek
            if (week != null && previous != null) {
                Text(
                    stringResource(
                        when {
                            abs(week - previous) < 0.05 -> R.string.caregiver_pain_same
                            week < previous -> R.string.caregiver_pain_lower
                            else -> R.string.caregiver_pain_higher
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (week < previous - 0.05) {
                        StatusColors.good
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

/** The current plan, drawn as the patient's Plan cards: moving figure, name, numbers. */
@Composable
private fun PlanCard(patient: DashboardPatient) {
    SectionTitle(stringResource(R.string.doctor_current_plan))
    if (patient.planItems.isEmpty()) {
        FamilyNote(stringResource(R.string.doctor_no_plan))
        return
    }
    patient.planItems.forEach { item ->
        val definition = Exercises.byId(item.exerciseId)
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (definition != null) DemoThumbnail(definition)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        exerciseName(item.exerciseId),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (definition?.oneSided == true) {
                        Text(
                            stringResource(sideLabel(item.side)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        stringResource(
                            R.string.plan_item_summary,
                            item.sets,
                            item.repsPerSet,
                            item.timesPerDay,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

/** The current medicines, with their times, as the patient sees them listed. */
@Composable
private fun MedicinesCard(patient: DashboardPatient) {
    SectionTitle(stringResource(R.string.doctor_current_medicines))
    if (patient.medicines.isEmpty()) {
        FamilyNote(stringResource(R.string.doctor_no_medicines))
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            patient.medicines.forEachIndexed { index, medicine ->
                if (index > 0) HorizontalDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_medicine),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            medicine.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        val detail = listOf(
                            medicine.dose.takeIf { it.isNotBlank() },
                            medicine.timesOfDay
                                .map { formatTimeOfDay(it) }
                                .joinToString(", ")
                                .takeIf { it.isNotBlank() },
                        ).filterNotNull().joinToString(" · ")
                        if (detail.isNotBlank()) {
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The doctor's exact range-of-motion numbers, under the Progress chart of the same
 * angles: the chart shows the direction, this card the degrees. Custom exercises,
 * which the chart cannot draw, still appear here.
 */
@Composable
private fun RomCard(summary: CaregiverSummary) {
    SectionTitle(stringResource(R.string.doctor_rom_title))
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (summary.romTrends.isEmpty()) {
                Text(
                    stringResource(R.string.doctor_rom_none),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            summary.romTrends.forEach { trend ->
                SummaryRow(
                    label = exerciseName(trend.exerciseId),
                    value = stringResource(
                        R.string.doctor_rom_values,
                        trend.latestAngle.toInt(),
                        trend.earlierAverageAngle.toInt(),
                    ),
                )
            }
        }
    }
}

// ----- doctor proposal composer ----------------------------------------------------------

/**
 * Composing a plan-change proposal: a note (where medicine changes belong), and
 * exercise add/change/remove items picked from the catalog. Sending changes nothing
 * on the patient's phone; they accept or decline.
 *
 * The composer shows its working: every draft item says what the plan says now and
 * what is proposed instead, and a preview card repeats the proposal in the patient's
 * own wording before it is sent. A doctor should never have to guess what the patient
 * is about to read.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoctorProposalComposer(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    val planItems = state.patient?.planItems.orEmpty()
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    SectionTitle(stringResource(R.string.doctor_propose_title))
    Text(
        stringResource(R.string.doctor_propose_detail),
        style = MaterialTheme.typography.bodyLarge,
    )

    val noteTooLong = state.proposalNote.length > DoctorProposal.MAX_NOTE_LENGTH
    OutlinedTextField(
        value = state.proposalNote,
        onValueChange = viewModel::setProposalNote,
        label = { Text(stringResource(R.string.doctor_note_label)) },
        isError = noteTooLong,
        supportingText = {
            Text(
                if (noteTooLong) {
                    stringResource(R.string.doctor_note_too_long, DoctorProposal.MAX_NOTE_LENGTH)
                } else {
                    stringResource(
                        R.string.doctor_proposal_note_count,
                        state.proposalNote.length,
                        DoctorProposal.MAX_NOTE_LENGTH,
                    )
                },
            )
        },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
    )

    Text(
        stringResource(R.string.doctor_add_exercise),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
    Exercises.ALL.forEach { exercise ->
        val draftIndex = state.draftExercises.indexOfFirst { it.exerciseId == exercise.id }
        val inPlan = planItems.firstOrNull { it.exerciseId == exercise.id }
        Card(
            onClick = {
                if (draftIndex >= 0) viewModel.removeDraftExercise(draftIndex)
                else viewModel.addDraftExercise(exercise.id)
            },
            border = if (draftIndex >= 0) BorderStroke(2.dp, StatusColors.brand) else null,
            modifier = Modifier.fillMaxWidth().semantics { selected = draftIndex >= 0 },
        ) {
            Row(
                Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DemoThumbnail(exercise)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(exercise.nameRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (inPlan != null) {
                            stringResource(R.string.doctor_in_plan) + ": " + planLine(inPlan)
                        } else {
                            stringResource(R.string.doctor_not_in_plan)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (draftIndex >= 0) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = StatusColors.brand,
                        modifier = Modifier.size(28.dp),
                    )
                } else {
                    Text(
                        "+",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    state.draftExercises.forEachIndexed { index, item ->
        DraftExerciseCard(
            item = item,
            current = planItems.firstOrNull {
                it.exerciseId == item.exerciseId && it.side == item.side
            } ?: planItems.singleOrNull { it.exerciseId == item.exerciseId },
            onUpdate = { viewModel.updateDraftExercise(index, it) },
            onRemove = { viewModel.removeDraftExercise(index) },
        )
    }

    if (state.proposalNote.isNotBlank() || state.draftExercises.isNotEmpty()) {
        ProposalPreview(state)
    }

    state.proposalProblem?.let { problem ->
        FamilyWarning(proposalProblemText(problem))
    }

    Button(
        onClick = viewModel::sendProposal,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(
            stringResource(R.string.doctor_send_proposal),
            style = MaterialTheme.typography.titleMedium,
        )
    }

    if (state.sentProposals.isNotEmpty()) {
        SectionTitle(stringResource(R.string.doctor_sent_title))
        state.sentProposals.forEach { stored ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(
                                when {
                                    stored.isPending -> R.string.doctor_status_pending
                                    stored.status.equals("ACCEPTED", ignoreCase = true) ->
                                        R.string.doctor_status_accepted
                                    stored.status.equals("DECLINED", ignoreCase = true) ->
                                        R.string.doctor_status_declined
                                    else -> R.string.doctor_status_pending
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                stored.status.equals("ACCEPTED", ignoreCase = true) ->
                                    StatusColors.good
                                stored.status.equals("DECLINED", ignoreCase = true) ->
                                    StatusColors.warning
                                else -> StatusColors.caution
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (stored.createdAtMillis > 0) {
                            Text(
                                formatDate(
                                    java.time.Instant.ofEpochMilli(stored.createdAtMillis)
                                        .atZone(java.time.ZoneId.systemDefault())
                                        .toLocalDate(),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (stored.proposal.note.isNotBlank()) {
                        Text(stored.proposal.note, style = MaterialTheme.typography.bodyLarge)
                    }
                    stored.proposal.exercises.forEach { item ->
                        Text("• " + proposalLine(item), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/** One draft change: action, steppers, side, and the before -> after it amounts to. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftExerciseCard(
    item: ProposalExercise,
    current: PlanExerciseEntity?,
    onUpdate: (ProposalExercise) -> Unit,
    onRemove: () -> Unit,
) {
    val definition = Exercises.byId(item.exerciseId)
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (definition != null) DemoThumbnail(definition)
                Text(
                    exerciseName(item.exerciseId),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(
                        stringResource(R.string.action_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProposalAction.entries.forEach { action ->
                    FilterChip(
                        selected = item.action == action,
                        onClick = { onUpdate(item.copy(action = action)) },
                        label = {
                            Text(
                                stringResource(
                                    when (action) {
                                        ProposalAction.ADD -> R.string.doctor_action_add
                                        ProposalAction.CHANGE -> R.string.doctor_action_change
                                        ProposalAction.REMOVE -> R.string.doctor_action_remove
                                    },
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            if (item.action != ProposalAction.REMOVE) {
                Stepper(
                    label = stringResource(R.string.plan_sets),
                    value = item.sets,
                    range = DoctorProposal.SETS_RANGE,
                    onValueChange = { onUpdate(item.copy(sets = it)) },
                )
                Stepper(
                    label = stringResource(R.string.plan_reps),
                    value = item.reps,
                    range = DoctorProposal.REPS_RANGE,
                    onValueChange = { onUpdate(item.copy(reps = it)) },
                )
                Stepper(
                    label = stringResource(R.string.plan_times_per_day),
                    value = item.timesPerDay,
                    range = DoctorProposal.TIMES_RANGE,
                    onValueChange = { onUpdate(item.copy(timesPerDay = it)) },
                )
                if (definition?.oneSided != false) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Side.entries.forEach { side ->
                            FilterChip(
                                selected = item.side == side,
                                onClick = { onUpdate(item.copy(side = side)) },
                                label = {
                                    Text(
                                        stringResource(sideLabel(side)),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
            }

            // Before -> after, in the same numbers the steppers above are editing.
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(
                        R.string.doctor_diff_now,
                        current?.let { planLine(it) }
                            ?: stringResource(R.string.doctor_not_in_plan),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "→ " + stringResource(
                        R.string.doctor_diff_proposed,
                        if (item.action == ProposalAction.REMOVE) {
                            stringResource(R.string.doctor_diff_removed)
                        } else {
                            proposalNumbers(item)
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (current != null && item.action != ProposalAction.REMOVE &&
                    current.sets == item.sets && current.repsPerSet == item.reps &&
                    current.timesPerDay == item.timesPerDay && current.side == item.side
                ) {
                    Text(
                        stringResource(R.string.doctor_diff_no_change),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusColors.caution,
                    )
                }
            }
        }
    }
}

/**
 * The proposal exactly as the patient will read it, in the card colour their
 * proposal card uses, so the doctor sends what they have already seen.
 */
@Composable
private fun ProposalPreview(state: CaregiverUiState) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.doctor_diff_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (state.proposalNote.isNotBlank()) {
                Text(state.proposalNote.trim(), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.proposal_medicines_note),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.draftExercises.forEach { item ->
                Text("• " + proposalLine(item), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Why a proposal cannot be sent, said specifically rather than as one vague refusal. */
@Composable
private fun proposalProblemText(problem: ProposalProblem): String = stringResource(
    when (problem) {
        ProposalProblem.EMPTY -> R.string.doctor_proposal_empty
        ProposalProblem.NOTE_TOO_LONG -> R.string.doctor_note_too_long
        ProposalProblem.TOO_MANY_EXERCISES -> R.string.doctor_proposal_too_many
        ProposalProblem.DUPLICATE_EXERCISE -> R.string.doctor_proposal_duplicate
        ProposalProblem.UNKNOWN_EXERCISE -> R.string.doctor_proposal_unknown
        ProposalProblem.NUMBERS_OUT_OF_RANGE -> R.string.doctor_proposal_numbers
    },
    DoctorProposal.MAX_NOTE_LENGTH,
)

// ----- shared pieces ---------------------------------------------------------------------

/** An exercise's name, custom exercises included, as the Plan screen names them. */
@Composable
internal fun exerciseName(exerciseId: String): String =
    CustomExercise.nameOf(exerciseId)
        ?: Exercises.byId(exerciseId)?.let { stringResource(it.nameRes) }
        ?: exerciseId.removePrefix("custom:")

/** "Sets: 3 · Reps: 10 · Times a day: 2", with the side when the exercise has one. */
@Composable
private fun planLine(item: PlanExerciseEntity): String {
    val numbers = stringResource(
        R.string.plan_item_summary,
        item.sets,
        item.repsPerSet,
        item.timesPerDay,
    )
    val oneSided = Exercises.byId(item.exerciseId)?.oneSided == true
    return if (oneSided) numbers + " · " + stringResource(sideLabel(item.side)) else numbers
}

/** The same line for a proposed item, so before and after can be compared word for word. */
@Composable
private fun proposalNumbers(item: ProposalExercise): String {
    val numbers = stringResource(
        R.string.plan_item_summary,
        item.sets,
        item.reps,
        item.timesPerDay,
    )
    val oneSided = Exercises.byId(item.exerciseId)?.oneSided == true
    return if (oneSided) numbers + " · " + stringResource(sideLabel(item.side)) else numbers
}

/**
 * One proposal change in the patient's plain language. Shared with the patient's
 * proposal card, so the doctor's preview and the patient's card cannot drift apart.
 */
@Composable
internal fun proposalLine(item: ProposalExercise): String {
    val name = exerciseName(item.exerciseId)
    val line = when (item.action) {
        ProposalAction.ADD -> stringResource(
            R.string.proposal_add_line, name, item.sets, item.reps, item.timesPerDay,
        )
        ProposalAction.CHANGE -> stringResource(
            R.string.proposal_change_line, name, item.sets, item.reps, item.timesPerDay,
        )
        ProposalAction.REMOVE -> stringResource(R.string.proposal_remove_line, name)
    }
    val side = when (item.side) {
        Side.LEFT -> " " + stringResource(R.string.proposal_side_left)
        Side.RIGHT -> " " + stringResource(R.string.proposal_side_right)
        Side.EITHER -> ""
    }
    return line + side
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** A labelled figure with its bar under it, in the Level card's bar style. */
@Composable
private fun BarRow(
    label: String,
    value: String,
    fraction: Float?,
    barColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SummaryRow(label, value)
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                color = barColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .semantics { contentDescription = "$label: $value" },
            )
        }
    }
}

@Composable
private fun InviteCodeField(
    value: String,
    onChange: (String) -> Unit,
    detail: String?,
    formatError: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.caregiver_code_label)) },
        isError = formatError,
        supportingText = when {
            formatError -> ({ Text(stringResource(R.string.err_code_format)) })
            detail != null -> ({ Text(detail) })
            else -> null
        },
        // Monospace, like the code on the patient's invite card: the two ends of the
        // same code should look like the same code.
        textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CaregiverMessages(state: CaregiverUiState) {
    state.notice?.let { notice ->
        FamilyNotice(stringResource(notice, state.noticeEmail.orEmpty()))
    }
    state.googleProblem?.let { problem ->
        FamilyWarning(
            stringResource(
                when (problem) {
                    GoogleProblem.NO_ACCOUNT -> R.string.auth_google_no_account
                    GoogleProblem.FAILED -> R.string.auth_google_failed
                    GoogleProblem.DIFFERENT_ACCOUNT -> R.string.auth_google_different_account
                },
            ),
        )
    }
    // A malformed invite code is already said inline under its field; repeating it
    // here would put the same sentence on the screen twice.
    state.error?.let { kind ->
        if (!state.codeFormatError) {
            FamilyWarning(stringResource(backupErrorText(kind, google = false)))
        }
    }
}
