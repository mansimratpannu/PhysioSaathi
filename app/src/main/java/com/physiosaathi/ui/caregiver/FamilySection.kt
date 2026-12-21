package com.physiosaathi.ui.caregiver

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.StoredProposal
import com.physiosaathi.engine.Exercises
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedViewer
import com.physiosaathi.ui.account.GoogleProblem
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.session.DemoThumbnail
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
 *
 * Drawn like the rest of the patient side -- brand-red section headings, cards,
 * 56dp buttons, the moving exercise thumbnails on proposal lines -- and like the
 * family/doctor dashboard on the other end of the link, so both sides of the same
 * arrangement look like one feature.
 */
@Composable
fun FamilySection(
    onOpenBackup: () -> Unit,
    viewModel: FamilyViewModel = viewModel(factory = FamilyViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val connection = state.connection

    Text(stringResource(R.string.family_intro), style = MaterialTheme.typography.bodyLarge)

    if (state.loading || connection == null) {
        LoadingState()
        return
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

    if (!state.hasAccount) {
        EmptyCard(
            icon = R.drawable.ic_set_family,
            text = stringResource(R.string.family_no_account),
        )
        return
    }

    if (!connection.hasAddress) {
        FamilyNote(stringResource(R.string.family_connect_first))
        Button(
            onClick = onOpenBackup,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                stringResource(R.string.family_open_backup),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        return
    }

    if (!connection.backupAllowed) {
        // Inviting is off while backup is off, but the links below still load and can
        // still be removed: consent withdrawn must never lock the patient out of revoking.
        FamilyNote(stringResource(R.string.family_backup_turned_off))
        Button(
            onClick = onOpenBackup,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                stringResource(R.string.family_open_backup),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    } else if (connection.lastSyncedAtMillis == null) {
        FamilyNote(stringResource(R.string.family_never_backed_up))
    }

    if (state.needsSignIn) {
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.googleAccount) {
                    Text(
                        stringResource(R.string.family_google_prompt),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    Text(
                        stringResource(R.string.family_sign_in_prompt),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    PasswordField(state.password, viewModel::setPassword, R.string.auth_password)
                }
                Button(
                    onClick = { viewModel.showLinks(context) },
                    enabled = state.ready,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Text(
                        stringResource(R.string.family_show_links),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }

    // Doctor proposals first: they are the thing waiting for a decision.
    if (state.proposals.isNotEmpty()) {
        SectionTitle(stringResource(R.string.proposal_pending_title))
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
                // LocalConfiguration locale, not the default: see PatientRow.
                val locale = LocalConfiguration.current.locales[0]
                FamilyNote(
                    stringResource(
                        if (role == LinkRole.DOCTOR) R.string.family_pending_doctor
                        else R.string.family_pending_family,
                        DateFormat.getDateTimeInstance(
                            DateFormat.MEDIUM,
                            DateFormat.SHORT,
                            locale,
                        ).format(Date(pending.expiresAtMillis)),
                    ),
                )
                OutlinedButton(
                    onClick = { viewModel.cancelInvite(context, role) },
                    enabled = state.ready,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Text(
                        stringResource(R.string.family_cancel_invite),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }

    if (connection.canInvite) {
        Button(
            onClick = { viewModel.createInvite(context, LinkRole.CAREGIVER) },
            enabled = state.ready,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                stringResource(R.string.family_invite),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        OutlinedButton(
            onClick = { viewModel.createInvite(context, LinkRole.DOCTOR) },
            enabled = state.ready,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                stringResource(R.string.family_invite_doctor),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }

    state.notice?.let { notice ->
        FamilyNotice(stringResource(notice, state.noticeCount))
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
            EmptyCard(
                icon = R.drawable.ic_set_family,
                text = stringResource(R.string.family_none_linked),
            )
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
    SectionTitle(stringResource(titleRes))
    viewers.forEach { viewer ->
        LinkedViewerRow(viewer = viewer, enabled = enabled, onRevoke = { onRevoke(viewer.email) })
    }
}

/**
 * One doctor proposal, in plain language: the note, then each exercise change as a
 * sentence beside its moving figure, so the patient can see which exercise is meant
 * without having to know its name. The sentences are [proposalLine], the same words
 * the doctor previewed before sending. Accepting updates the plan; declining changes
 * nothing. Medicines are note-only, and the card says so whenever there is a note.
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            stored.doctorEmail?.let { email ->
                Text(
                    stringResource(R.string.proposal_from, email),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (stored.proposal.note.isNotBlank()) {
                Text(stored.proposal.note, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.proposal_medicines_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            stored.proposal.exercises.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Exercises.byId(item.exerciseId)?.let { definition ->
                        DemoThumbnail(definition)
                    }
                    Text(
                        proposalLine(item),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Button(
                onClick = onAccept,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(
                    stringResource(R.string.proposal_accept),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            OutlinedButton(
                onClick = onDecline,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(
                    stringResource(R.string.proposal_decline),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/** The code, big enough to read aloud, with a share button carrying the instructions. */
@Composable
private fun InviteCodeCard(code: String, expiresAtMillis: Long, address: String, role: LinkRole) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val expires = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        .format(Date(expiresAtMillis))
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.family_invite_code_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Pill(
                    stringResource(
                        if (role == LinkRole.DOCTOR) R.string.doctor_title
                        else R.string.caregiver_title,
                    ),
                )
            }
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
                style = MaterialTheme.typography.bodyLarge,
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
            ) {
                Text(
                    stringResource(R.string.family_share),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/** One linked viewer as a card row, like the doctor's patient list on the other side. */
@Composable
private fun LinkedViewerRow(
    viewer: LinkedViewer,
    enabled: Boolean,
    onRevoke: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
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
                    viewer.email,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (viewer.linkedAtMillis > 0) {
                    Text(
                        stringResource(
                            R.string.family_linked_since,
                            DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
                                .format(Date(viewer.linkedAtMillis)),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(
                onClick = { confirming = true },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.family_revoke))
            }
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

/**
 * A note in a card. These used to be bare lines of text, which on a screen of cards
 * read as leftovers; an empty, stale or waiting state deserves the same shape as the
 * content it stands in for.
 */
@Composable
internal fun FamilyNote(text: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** A warning in the tertiary-container card the patient side uses for warnings. */
@Composable
internal fun FamilyWarning(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** A success, said in the good colour inside the same card shape. */
@Composable
internal fun FamilyNotice(text: String) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = StatusColors.good,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = StatusColors.good,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
