package com.physiosaathi.ui.caregiver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.sync.FoundPatient
import com.physiosaathi.sync.LinkRequest
import com.physiosaathi.sync.ShareId
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.theme.PanelTone
import java.text.DateFormat
import java.util.Date

/**
 * The doctor's page for adding a patient: find them by email address or ID, send a request, and
 * see what became of the earlier ones. An invite code from the patient still works, lower down.
 */
@Composable
internal fun AddPatientPage(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    val keyboard = LocalSoftwareKeyboardController.current
    val search = {
        // Or it would cover the patient it finds.
        keyboard?.hide()
        viewModel.findPatient()
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

    Panel(spacing = 12.dp) {
        Text(stringResource(R.string.doctor_add_detail), style = MaterialTheme.typography.bodyLarge)
        PhysioField(
            value = state.patientQuery,
            onValueChange = viewModel::setPatientQuery,
            label = { Text(stringResource(R.string.doctor_find_label)) },
            isError = state.patientQueryInvalid,
            supportingText = {
                Text(
                    stringResource(
                        if (state.patientQueryInvalid) R.string.doctor_find_invalid
                        else R.string.doctor_find_hint,
                        ShareId.EXAMPLE,
                    ),
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        // One ink button at a time: once somebody is found, the next step is asking them.
        if (state.found == null) {
            Button(
                onClick = search,
                enabled = !state.busy && state.patientQuery.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(stringResource(R.string.doctor_find_action), style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    state.found?.let { FoundPatientCard(it, enabled = !state.busy, onSend = viewModel::sendRequest) }

    CaregiverMessages(state)

    if (state.requests.isNotEmpty()) {
        SectionHeading(stringResource(R.string.doctor_requests_title))
        state.requests.forEach { request ->
            SentRequestRow(request, enabled = !state.busy, onWithdraw = { viewModel.withdrawRequest(request) })
        }
        FilledTonalButton(
            onClick = viewModel::refresh,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(R.string.caregiver_refresh), style = MaterialTheme.typography.titleMedium)
        }
    }

    ShareIdCard(state.shareId, AccountRole.DOCTOR)

    SectionHeading(stringResource(R.string.doctor_by_code_title))
    InviteCodeField(
        value = state.linkCode,
        onChange = viewModel::setLinkCode,
        detail = stringResource(R.string.doctor_by_code_detail),
        formatError = state.codeFormatError,
    )
    OutlinedButton(
        onClick = viewModel::linkWithCode,
        enabled = !state.busy && state.linkCode.isNotBlank(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text(stringResource(R.string.caregiver_link_action), style = MaterialTheme.typography.titleMedium)
    }
}

/** Whom the search found, to be compared with the patient across the desk before asking them. */
@Composable
private fun FoundPatientCard(patient: FoundPatient, enabled: Boolean, onSend: () -> Unit) {
    Panel(tone = PanelTone.LAVENDER, spacing = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(R.drawable.ic_profile, tone = PanelTone.WHITE)
            Text(
                stringResource(R.string.doctor_found_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        Column {
            Text(stringResource(R.string.doctor_patient_id_label), style = MaterialTheme.typography.bodyMedium)
            ShareIdText(patient.shareId, MaterialTheme.typography.titleMedium)
        }
        if (patient.email != null) {
            Column {
                Text(stringResource(R.string.auth_email), style = MaterialTheme.typography.bodyMedium)
                Text(patient.email, style = MaterialTheme.typography.titleMedium)
            }
        } else {
            Text(stringResource(R.string.doctor_found_email_later), style = MaterialTheme.typography.bodyLarge)
        }
        Button(
            onClick = onSend,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(R.string.doctor_request_send), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** One request, called by what the doctor knows of them: a name comes only with a yes. */
@Composable
private fun SentRequestRow(request: LinkRequest, enabled: Boolean, onWithdraw: () -> Unit) {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM, LocalConfiguration.current.locales[0])
    val declinedAt = request.declinedAtMillis
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(
                if (declinedAt == null) R.drawable.ic_clock else R.drawable.ic_close,
                tone = if (declinedAt == null) PanelTone.PEACH else PanelTone.LAVENDER,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ShareIdText(request.patientShareId, MaterialTheme.typography.titleMedium)
                request.patientEmail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(
                    if (declinedAt == null) {
                        stringResource(R.string.doctor_request_waiting, date.format(Date(request.sentAtMillis)))
                    } else {
                        stringResource(R.string.doctor_request_declined, date.format(Date(declinedAt)))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (declinedAt == null) {
            TextButton(
                onClick = onWithdraw,
                enabled = enabled,
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.doctor_request_withdraw))
            }
        }
    }
}
