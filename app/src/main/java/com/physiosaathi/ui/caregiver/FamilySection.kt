package com.physiosaathi.ui.caregiver

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.StoredProposal
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedViewer
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.settings.backupErrorText
import com.physiosaathi.ui.theme.StatusColors
import java.text.DateFormat
import java.util.Date

/**
 * Settings -> Family & doctor, from the patient's side.
 *
 * The consent wording comes first and stays on the screen: who can see what, that they
 * cannot change anything themselves (a doctor can only propose), and that removing
 * them is always possible. Inviting needs the backup connection, because family and
 * doctor read the backup; seeing and removing existing links does not wait for backup
 * to be turned back on.
 */
@Composable
fun FamilySection(
    onOpenBackup: () -> Unit,
    viewModel: FamilyViewModel = viewModel(factory = FamilyViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val connection = state.connection

    Text(stringResource(R.string.family_intro), style = MaterialTheme.typography.bodyMedium)

    if (state.loading || connection == null) return

    if (!state.hasAccount) {
        FamilyNote(stringResource(R.string.family_no_account))
        return
    }

    if (!connection.hasAddress) {
        FamilyNote(stringResource(R.string.family_connect_first))
        Button(onClick = onOpenBackup, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.family_open_backup))
        }
        return
    }

    if (!connection.backupAllowed) {
        // Inviting is off while backup is off, but the links below still load and can
        // still be removed: consent withdrawn must never lock the patient out of revoking.
        FamilyNote(stringResource(R.string.family_backup_turned_off))
        Button(onClick = onOpenBackup, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.family_open_backup))
        }
    } else if (connection.lastSyncedAtMillis == null) {
        FamilyNote(stringResource(R.string.family_never_backed_up))
    }

    if (state.needsSignIn) {
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        if (state.googleAccount) {
            Text(stringResource(R.string.family_google_prompt), style = MaterialTheme.typography.bodySmall)
        } else {
            Text(stringResource(R.string.family_sign_in_prompt), style = MaterialTheme.typography.bodySmall)
            PasswordField(state.password, viewModel::setPassword, R.string.auth_password)
        }
        Button(
            onClick = { viewModel.showLinks(context) },
            enabled = state.ready,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.family_show_links)) }
    }

    // Doctor proposals first: they are the thing waiting for a decision.
    if (state.proposals.isNotEmpty()) {
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(stringResource(R.string.proposal_pending_title), style = MaterialTheme.typography.titleMedium)
        state.proposals.forEach { stored ->
            ProposalCard(
                stored = stored,
                enabled = state.ready,
                onAccept = { viewModel.acceptProposal(context, stored) },
                onDecline = { viewModel.declineProposal(context, stored) },
            )
        }
    }

    state.invite?.let { invite ->
        InviteCodeCard(
            code = invite.code,
            expiresAtMillis = invite.expiresAtMillis,
            address = connection.address,
            role = invite.role,
        )
    }

    val links = state.links
    if (links != null && state.invite == null) {
        LinkRole.entries.forEach { role ->
            links.pending(role)?.let { pending ->
                FamilyNote(
                    stringResource(
                        if (role == LinkRole.DOCTOR) R.string.family_pending_doctor
                        else R.string.family_pending_family,
                        DateFormat.getDateTimeInstance().format(Date(pending.expiresAtMillis)),
                    ),
                )
                OutlinedButton(
                    onClick = { viewModel.cancelInvite(context, role) },
                    enabled = state.ready,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.family_cancel_invite))
                }
            }
        }
    }

    if (connection.canInvite) {
        Button(
            onClick = { viewModel.createInvite(context, LinkRole.CAREGIVER) },
            enabled = state.ready,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(stringResource(R.string.family_invite)) }
        OutlinedButton(
            onClick = { viewModel.createInvite(context, LinkRole.DOCTOR) },
            enabled = state.ready,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(stringResource(R.string.family_invite_doctor)) }
    }

    state.notice?.let { notice ->
        Text(
            stringResource(notice, state.noticeCount),
            style = MaterialTheme.typography.bodyMedium,
            color = StatusColors.good,
        )
    }
    state.googleProblem?.let { problem ->
        FamilyWarning(
            stringResource(
                when (problem) {
                    GoogleProblem.NO_ACCOUNT -> R.string.auth_google_no_account
                    GoogleProblem.FAILED -> R.string.backup_google_sheet_failed
                    GoogleProblem.DIFFERENT_ACCOUNT -> R.string.auth_google_different_account
                },
            ),
        )
    }
    state.error?.let { kind ->
        FamilyWarning(stringResource(backupErrorText(kind, state.googleAccount)))
    }

    if (links != null) {
        LinkedList(
            titleRes = R.string.family_linked_title,
            viewers = links.linked(LinkRole.CAREGIVER),
            enabled = state.ready,
            onRevoke = { viewModel.revoke(context, it) },
        )
        LinkedList(
            titleRes = R.string.family_linked_doctors_title,
            viewers = links.linked(LinkRole.DOCTOR),
            enabled = state.ready,
            onRevoke = { viewModel.revoke(context, it) },
        )
        if (links.links.isEmpty()) {
            Text(stringResource(R.string.family_none_linked), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun LinkedList(
    titleRes: Int,
    viewers: List<LinkedViewer>,
    enabled: Boolean,
    onRevoke: (String) -> Unit,
) {
    if (viewers.isEmpty()) return
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
    viewers.forEach { viewer ->
        LinkedViewerRow(viewer = viewer, enabled = enabled, onRevoke = { onRevoke(viewer.email) })
    }
}

/**
 * One doctor proposal, in plain language: the note, then each exercise change as a
 * sentence. Accepting updates the plan; declining changes nothing. Medicines are
 * note-only, and the card says so whenever there is a note to read.
 */
@Composable
private fun ProposalCard(
    stored: StoredProposal,
    enabled: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            stored.doctorEmail?.let { email ->
                Text(
                    stringResource(R.string.proposal_from, email),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (stored.proposal.note.isNotBlank()) {
                Text(stored.proposal.note, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.proposal_medicines_note),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            stored.proposal.exercises.forEach { item ->
                val name = Exercises.byId(item.exerciseId)?.let { stringResource(it.nameRes) }
                    ?: item.exerciseId.removePrefix("custom:")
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
                Text("• $line$side", style = MaterialTheme.typography.bodyLarge)
            }
            Button(
                onClick = onAccept,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.proposal_accept)) }
            OutlinedButton(
                onClick = onDecline,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.proposal_decline)) }
        }
    }
}

/** The code, big enough to read aloud, with a share button carrying the instructions. */
@Composable
private fun InviteCodeCard(code: String, expiresAtMillis: Long, address: String, role: LinkRole) {
    val context = LocalContext.current
    val expires = DateFormat.getDateTimeInstance().format(Date(expiresAtMillis))
    val shareText = stringResource(
        if (role == LinkRole.DOCTOR) R.string.doctor_share_text else R.string.family_share_text,
        code,
        address,
        expires,
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.family_invite_code_title), style = MaterialTheme.typography.titleMedium)
            SelectionContainer {
                Text(
                    code,
                    style = MaterialTheme.typography.headlineLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                stringResource(R.string.family_invite_code_detail, expires),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = {
                    // The address travels with the code: on the other phone there is
                    // no backup connection to read it from.
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(send, null))
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.family_share)) }
        }
    }
}

@Composable
private fun LinkedViewerRow(
    viewer: LinkedViewer,
    enabled: Boolean,
    onRevoke: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(viewer.email, style = MaterialTheme.typography.bodyLarge)
            if (viewer.linkedAtMillis > 0) {
                Text(
                    stringResource(
                        R.string.family_linked_since,
                        DateFormat.getDateInstance().format(Date(viewer.linkedAtMillis)),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(onClick = { confirming = true }, enabled = enabled) {
            Text(stringResource(R.string.family_revoke))
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.family_revoke_title, viewer.email)) },
            text = { Text(stringResource(R.string.family_revoke_body)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onRevoke() }) {
                    Text(stringResource(R.string.family_revoke), color = StatusColors.warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
internal fun FamilyNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun FamilyWarning(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = StatusColors.warning)
}
