package com.physiosaathi.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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

    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        times.forEachIndexed { index, minutes ->
            val label = formatTimeOfDay(minutes)
            val removeLabel = stringResource(R.string.cd_remove_time, label)
            InputChip(
                selected = false,
                onClick = { editingIndex = index },
                label = { Text(label) },
                trailingIcon = {
                    Text(
                        "✕",
                        modifier = Modifier
                            .clickable { onChange(times - minutes) }
                            .semantics { contentDescription = removeLabel }
                            .padding(4.dp),
                    )
                },
            )
        }
        AssistChip(onClick = { editingIndex = ADDING }, label = { Text("+ " + stringResource(R.string.plan_add_time)) })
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
