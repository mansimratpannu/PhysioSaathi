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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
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
 * The doctor's page for adding a patient: type their ID, send a request, and see what became
 * of the earlier ones. An invite code from the patient still works, lower down.
 */
@Composable
internal fun AddPatientPage(state: CaregiverUiState, viewModel: CaregiverViewModel) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

    Panel(spacing = 12.dp) {
        Text(stringResource(R.string.doctor_add_detail), style = MaterialTheme.typography.bodyLarge)
        PhysioField(
            value = state.patientId,
            onValueChange = viewModel::setPatientId,
            label = { Text(stringResource(R.string.doctor_patient_id_label)) },
            isError = state.patientIdInvalid,
            supportingText = {
                Text(
                    stringResource(
                        if (state.patientIdInvalid) R.string.doctor_patient_id_invalid
                        else R.string.doctor_patient_id_hint,
                        ShareId.EXAMPLE,
                    ),
                )
            },
            textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = viewModel::sendRequest,
            enabled = !state.busy && state.patientId.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(R.string.doctor_request_send), style = MaterialTheme.typography.titleMedium)
        }
    }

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

/** One request. The ID is all there is to call them by: a name comes only with a yes. */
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
