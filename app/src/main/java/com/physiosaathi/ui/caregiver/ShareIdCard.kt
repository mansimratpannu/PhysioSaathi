package com.physiosaathi.ui.caregiver

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.theme.PanelTone

/** Somebody's own ID, big enough to read out across a desk, with a button to send it. */
@Composable
internal fun ShareIdCard(
    shareId: String?,
    role: AccountRole,
    /** What the ID is for. Left out where it is only being looked up. */
    withDetail: Boolean = true,
) {
    val context = LocalContext.current
    val doctor = role == AccountRole.DOCTOR
    Panel(tone = PanelTone.LAVENDER, spacing = 12.dp) {
        Text(
            stringResource(if (doctor) R.string.share_id_title_doctor else R.string.share_id_title_patient),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        if (shareId == null) {
            Text(stringResource(R.string.share_id_unavailable), style = MaterialTheme.typography.bodyLarge)
            return@Panel
        }
        ShareIdText(shareId, MaterialTheme.typography.headlineSmall)
        if (withDetail) {
            Text(
                stringResource(if (doctor) R.string.share_id_detail_doctor else R.string.share_id_detail_patient),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        val message = stringResource(
            if (doctor) R.string.share_id_text_doctor else R.string.share_id_text_patient,
            shareId,
        )
        OutlinedButton(
            onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                }
                context.startActivity(Intent.createChooser(send, null))
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.share_id_share))
        }
    }
}

/** An ID as it is always drawn: even widths, can be copied, and spelled out by a screen reader. */
@Composable
internal fun ShareIdText(shareId: String, style: TextStyle) {
    val spelled = shareId.filter { it != '-' }.toList().joinToString(" ")
    SelectionContainer {
        Text(
            shareId,
            style = style,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { contentDescription = spelled },
        )
    }
}
