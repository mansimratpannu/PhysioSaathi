package com.physiosaathi.ui.caregiver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.Credentials
import com.physiosaathi.domain.CaregiverSummary
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.ProposalProblem
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.ui.components.Stepper
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.settings.backupErrorText
import com.physiosaathi.ui.theme.StatusColors
import java.text.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/**
 * "I'm a family member": sign in with your own account, then follow their progress.
 *
 * Reached from the sign-in screen, from onboarding, and from Settings, because a family
 * member may arrive at any of those: a fresh install, or a phone that is also a
 * patient's. Everything shown is read-only, and labelled with how old it is -- the
 * figures are as of the patient's last backup, never live.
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
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (state.phase) {
                CaregiverPhase.LOADING -> Unit
                CaregiverPhase.SIGN_IN -> SignInForm(state, viewModel)
                CaregiverPhase.DASHBOARD -> Dashboard(state, viewModel)
            }
        }
    }
}

@Composable
private fun SignInForm(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    val context = LocalContext.current

    Text(
        stringResource(
            if (viewModel.entryRole == LinkRole.DOCTOR) R.string.doctor_intro
            else R.string.caregiver_intro,
        ),
        style = MaterialTheme.typography.bodyMedium,
    )

    OutlinedTextField(
        value = state.address,
        onValueChange = viewModel::setAddress,
        label = { Text(stringResource(R.string.backup_address)) },
        placeholder = { Text(stringResource(R.string.backup_address_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(stringResource(R.string.caregiver_address_detail), style = MaterialTheme.typography.bodySmall)

    OutlinedTextField(
        value = state.email,
        onValueChange = viewModel::setEmail,
        label = { Text(stringResource(R.string.auth_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(state.password, viewModel::setPassword, R.string.auth_password)
    Text(
        stringResource(R.string.caregiver_password_detail, Credentials.MIN_PASSWORD),
        style = MaterialTheme.typography.bodySmall,
    )
    if (state.emailMalformed) {
        FamilyWarning(stringResource(R.string.err_email_malformed))
    }
    if (state.passwordTooShort) {
        FamilyWarning(stringResource(R.string.err_password_short, Credentials.MIN_PASSWORD))
    }

    InviteCodeField(
        value = state.inviteCode,
        onChange = viewModel::setInviteCode,
        detail = stringResource(R.string.caregiver_code_detail),
    )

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
    ) {
        Text(
            stringResource(
                if (state.createAccount) R.string.caregiver_have_account
                else R.string.caregiver_new_here,
            ),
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

@Composable
private fun Dashboard(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    if (state.patients.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.patients.forEach { patient ->
                FilterChip(
                    selected = patient.email == state.selectedEmail,
                    onClick = { viewModel.selectPatient(patient.email) },
                    label = { Text(patient.email) },
                )
            }
        }
    }

    val patient = state.patient
    if (state.patients.isEmpty()) {
        Text(stringResource(R.string.caregiver_no_patients), style = MaterialTheme.typography.bodyLarge)
    } else if (patient != null) {
        PatientCard(patient)
        if (patient.patient.role == LinkRole.DOCTOR) {
            DoctorProposalComposer(state, viewModel)
        }
    }

    CaregiverMessages(state)

    Button(
        onClick = viewModel::refresh,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text(stringResource(R.string.caregiver_refresh)) }

    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(stringResource(R.string.caregiver_link_another), style = MaterialTheme.typography.titleMedium)
    InviteCodeField(value = state.linkCode, onChange = viewModel::setLinkCode, detail = null)
    OutlinedButton(
        onClick = viewModel::linkWithCode,
        enabled = !state.busy && state.linkCode.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.caregiver_link_action)) }

    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    OutlinedButton(
        onClick = viewModel::signOut,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.auth_sign_out)) }
    Text(stringResource(R.string.caregiver_sign_out_detail), style = MaterialTheme.typography.bodySmall)
}

/** One patient's progress. No edit controls anywhere: this screen only looks. */
@Composable
private fun PatientCard(patient: DashboardPatient) {
    // LocalConfiguration, not Locale.getDefault(): the latter is not observed by
    // composition, so dates/numbers would keep the old language (lint: NonObservableLocale).
    val locale = LocalConfiguration.current.locales[0]
    val summary = patient.summary

    Text(
        patient.name ?: patient.patient.email,
        style = MaterialTheme.typography.headlineSmall,
        color = StatusColors.brand,
    )
    Text(stringResource(R.string.caregiver_read_only), style = MaterialTheme.typography.bodySmall)

    if (patient.noBackupYet || summary == null) {
        FamilyNote(stringResource(R.string.caregiver_no_backup_yet))
        return
    }

    patient.fetchedAtMillis?.let { fetchedAt ->
        FamilyWarning(
            stringResource(
                R.string.caregiver_offline_cached,
                DateFormat.getDateTimeInstance().format(Date(fetchedAt)),
            ),
        )
    }
    patient.backupUpdatedAtMillis?.let { updatedAt ->
        Text(
            stringResource(
                R.string.caregiver_as_of_backup,
                DateFormat.getDateTimeInstance().format(Date(updatedAt)),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (CaregiverSummary.isStale(updatedAt, System.currentTimeMillis())) {
            FamilyWarning(stringResource(R.string.caregiver_stale))
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SummaryRow(
                label = stringResource(R.string.caregiver_today_exercises),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.exercisesTodayDone,
                    summary.exercisesTodayPlanned,
                ),
            )
            SummaryRow(
                label = stringResource(R.string.caregiver_today_medicines),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.medicinesTodayTaken,
                    summary.medicinesTodayPlanned,
                ),
            )
            SummaryRow(
                label = stringResource(R.string.caregiver_exercises_7d),
                value = stringResource(
                    R.string.caregiver_done_of,
                    summary.exercisesWeekDone,
                    summary.exercisesWeekPlanned,
                ),
            )
            SummaryRow(
                label = stringResource(R.string.caregiver_medicines_7d),
                value = buildString {
                    append(
                        stringResource(
                            R.string.caregiver_done_of,
                            summary.medicinesWeekTaken,
                            summary.medicinesWeekPlanned,
                        ),
                    )
                    summary.medicineAdherenceWeekPercent?.let { percent ->
                        append(" (")
                        append(stringResource(R.string.caregiver_percent, percent))
                        append(")")
                    }
                },
            )
            SummaryRow(
                label = stringResource(R.string.caregiver_streak),
                value = summary.streakDays.toString(),
            )
            SummaryRow(
                label = stringResource(R.string.caregiver_last_session),
                value = summary.lastSessionDay?.let { day ->
                    LocalDate.ofEpochDay(day)
                        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
                } ?: stringResource(R.string.caregiver_never_session),
            )
            if (summary.latestPainScore == null &&
                summary.painAverageWeek == null &&
                summary.painAveragePreviousWeek == null
            ) {
                SummaryRow(
                    label = stringResource(R.string.caregiver_pain_latest),
                    value = stringResource(R.string.caregiver_pain_none),
                )
            } else {
                summary.latestPainScore?.let { score ->
                    SummaryRow(
                        label = stringResource(R.string.caregiver_pain_latest),
                        value = stringResource(R.string.caregiver_pain_of_10, score),
                    )
                }
                summary.painAverageWeek?.let { average ->
                    SummaryRow(
                        label = stringResource(R.string.caregiver_pain_avg_7),
                        value = String.format(locale, "%.1f", average),
                    )
                }
                summary.painAveragePreviousWeek?.let { average ->
                    SummaryRow(
                        label = stringResource(R.string.caregiver_pain_avg_prev),
                        value = String.format(locale, "%.1f", average),
                    )
                }
            }
            patient.nextVisitEpochDay?.let { day ->
                SummaryRow(
                    label = stringResource(R.string.caregiver_next_visit),
                    value = LocalDate.ofEpochDay(day)
                        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)),
                )
            }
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
        }
    }

    if (patient.patient.role == LinkRole.DOCTOR) {
        ClinicalCard(patient)
    }
}

/**
 * The doctor's clinical view: current plan and medicines as of the backup, and the
 * range-of-motion trend per exercise. Report-style and read-only; proposing a change
 * is the composer below, and even that changes nothing until the patient accepts.
 */
@Composable
private fun ClinicalCard(patient: DashboardPatient) {
    val summary = patient.summary ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.doctor_current_plan), style = MaterialTheme.typography.titleMedium)
            if (patient.planItems.isEmpty()) {
                Text(stringResource(R.string.doctor_no_plan), style = MaterialTheme.typography.bodyMedium)
            }
            patient.planItems.forEach { item ->
                val name = Exercises.byId(item.exerciseId)?.let { stringResource(it.nameRes) }
                    ?: item.exerciseId.removePrefix("custom:")
                Text(
                    stringResource(
                        R.string.doctor_plan_line,
                        name,
                        item.sets,
                        item.repsPerSet,
                        item.timesPerDay,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            HorizontalDivider()
            Text(stringResource(R.string.doctor_current_medicines), style = MaterialTheme.typography.titleMedium)
            if (patient.medicines.isEmpty()) {
                Text(stringResource(R.string.doctor_no_medicines), style = MaterialTheme.typography.bodyMedium)
            }
            patient.medicines.forEach { medicine ->
                Text(
                    stringResource(R.string.doctor_medicine_line, medicine.name, medicine.dose),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            HorizontalDivider()
            Text(stringResource(R.string.doctor_rom_title), style = MaterialTheme.typography.titleMedium)
            if (summary.romTrends.isEmpty()) {
                Text(stringResource(R.string.doctor_rom_none), style = MaterialTheme.typography.bodyMedium)
            }
            summary.romTrends.forEach { trend ->
                val name = Exercises.byId(trend.exerciseId)?.let { stringResource(it.nameRes) }
                    ?: trend.exerciseId.removePrefix("custom:")
                Text(
                    stringResource(
                        R.string.doctor_rom_row,
                        name,
                        trend.latestAngle.toInt(),
                        trend.earlierAverageAngle.toInt(),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

/**
 * Composing a plan-change proposal: a note (where medicine changes belong), and
 * exercise add/change/remove items picked from the catalog. Sending changes nothing
 * on the patient's phone; they accept or decline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoctorProposalComposer(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(stringResource(R.string.doctor_propose_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.doctor_propose_detail), style = MaterialTheme.typography.bodyMedium)

    OutlinedTextField(
        value = state.proposalNote,
        onValueChange = viewModel::setProposalNote,
        label = { Text(stringResource(R.string.doctor_note_label)) },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
    )

    Text(stringResource(R.string.doctor_add_exercise), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Exercises.ALL.forEach { exercise ->
            FilterChip(
                selected = state.draftExercises.any { it.exerciseId == exercise.id },
                onClick = { viewModel.addDraftExercise(exercise.id) },
                label = { Text(stringResource(exercise.nameRes)) },
            )
        }
    }

    state.draftExercises.forEachIndexed { index, item ->
        val name = Exercises.byId(item.exerciseId)?.let { stringResource(it.nameRes) }
            ?: item.exerciseId
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { viewModel.removeDraftExercise(index) }) {
                        Text(stringResource(R.string.action_remove))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProposalAction.entries.forEach { action ->
                        FilterChip(
                            selected = item.action == action,
                            onClick = { viewModel.updateDraftExercise(index, item.copy(action = action)) },
                            label = {
                                Text(
                                    stringResource(
                                        when (action) {
                                            ProposalAction.ADD -> R.string.doctor_action_add
                                            ProposalAction.CHANGE -> R.string.doctor_action_change
                                            ProposalAction.REMOVE -> R.string.doctor_action_remove
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
                if (item.action != ProposalAction.REMOVE) {
                    Stepper(
                        label = stringResource(R.string.plan_sets),
                        value = item.sets,
                        range = 1..10,
                        onValueChange = { viewModel.updateDraftExercise(index, item.copy(sets = it)) },
                    )
                    Stepper(
                        label = stringResource(R.string.plan_reps),
                        value = item.reps,
                        range = 1..100,
                        onValueChange = { viewModel.updateDraftExercise(index, item.copy(reps = it)) },
                    )
                    Stepper(
                        label = stringResource(R.string.plan_times_per_day),
                        value = item.timesPerDay,
                        range = 1..6,
                        onValueChange = {
                            viewModel.updateDraftExercise(index, item.copy(timesPerDay = it))
                        },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Side.entries.forEach { side ->
                            FilterChip(
                                selected = item.side == side,
                                onClick = {
                                    viewModel.updateDraftExercise(index, item.copy(side = side))
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            when (side) {
                                                Side.LEFT -> R.string.side_left
                                                Side.RIGHT -> R.string.side_right
                                                Side.EITHER -> R.string.side_either
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    state.proposalProblem?.let { problem ->
        FamilyWarning(
            stringResource(
                if (problem == ProposalProblem.EMPTY) R.string.doctor_proposal_empty
                else R.string.doctor_proposal_invalid,
            ),
        )
    }

    Button(
        onClick = viewModel::sendProposal,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text(stringResource(R.string.doctor_send_proposal)) }

    if (state.sentProposals.isNotEmpty()) {
        Text(stringResource(R.string.doctor_sent_title), style = MaterialTheme.typography.titleMedium)
        state.sentProposals.forEach { stored ->
            val status = stringResource(
                when {
                    stored.isPending -> R.string.doctor_status_pending
                    stored.status.equals("ACCEPTED", ignoreCase = true) ->
                        R.string.doctor_status_accepted
                    stored.status.equals("DECLINED", ignoreCase = true) ->
                        R.string.doctor_status_declined
                    else -> R.string.doctor_status_pending
                },
            )
            val firstLine = stored.proposal.note.ifBlank {
                stored.proposal.exercises.firstOrNull()?.exerciseId.orEmpty()
            }
            Text("$status — $firstLine", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun InviteCodeField(value: String, onChange: (String) -> Unit, detail: String?) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.caregiver_code_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun CaregiverMessages(state: CaregiverUiState) {
    state.notice?.let { notice ->
        Text(
            stringResource(notice, state.noticeEmail.orEmpty()),
            style = MaterialTheme.typography.bodyMedium,
            color = StatusColors.good,
        )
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
    state.error?.let { kind ->
        FamilyWarning(
            if (state.codeFormatError) stringResource(R.string.err_code_format)
            else stringResource(backupErrorText(kind, google = false)),
        )
    }
}
