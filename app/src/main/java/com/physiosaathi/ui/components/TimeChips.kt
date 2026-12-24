package com.physiosaathi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.physiosaathi.R

private const val CLOSED = -1
private const val ADDING = -2

/**
 * A row of time chips ("8:00 am ✕", "8:00 pm ✕") plus an "+ Add time" chip.
 * Tap a time to change it; tap its ✕ to remove it.
 * Times are minutes after midnight and are kept sorted.
 */
@Composable
fun TimeChips(times: List<Int>, onChange: (List<Int>) -> Unit, modifier: Modifier = Modifier) {
    // CLOSED = no dialog, ADDING = adding a new time, 0.. = index of the time being changed
    var editingIndex by rememberSaveable { mutableIntStateOf(CLOSED) }

    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        times.forEachIndexed { index, minutes ->
            val label = formatTimeOfDay(minutes)
            val removeLabel = stringResource(R.string.cd_remove_time, label)
            // One pill holding two buttons: the time, and the cross that removes it.
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clickable(role = Role.Button) { editingIndex = index }
                        .heightIn(min = 48.dp)
                        .wrapContentHeight()
                        .padding(start = 18.dp, end = 4.dp),
                )
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onChange(times - minutes) }
                        .semantics { contentDescription = removeLabel },
                    contentAlignment = Alignment.Center,
                ) { Text("✕") }
            }
        }
        ChoicePill(
            selected = false,
            onClick = { editingIndex = ADDING },
            label = { Text("+ " + stringResource(R.string.plan_add_time)) },
        )
    }

    if (editingIndex != CLOSED) {
        TimePickDialog(
            initialMinutes = times.getOrNull(editingIndex) ?: (12 * 60),
            onDismiss = { editingIndex = CLOSED },
            onConfirm = { minutes ->
                val updated = times.toMutableList()
                if (editingIndex >= 0) updated[editingIndex] = minutes else updated += minutes
                onChange(updated.distinct().sorted())
                editingIndex = CLOSED
            },
        )
    }
}
