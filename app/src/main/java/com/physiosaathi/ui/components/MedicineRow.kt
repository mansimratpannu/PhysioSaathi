package com.physiosaathi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.theme.PanelTone

/**
 * One medicine, the same on the patient's phone and the doctor's: its name, when it is taken, and
 * under that how much. [end] is what goes on the right, such as the box to tick.
 */
@Composable
fun MedicineRow(
    name: String,
    dose: String,
    times: List<Int>,
    modifier: Modifier = Modifier,
    badge: PanelTone = PanelTone.SAGE,
    end: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBadge(R.drawable.ic_medicine, tone = badge)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(
                times.map { formatTimeOfDay(it) }.joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            doseWords(dose, times.size)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        end()
    }
}

/**
 * "Total dose: 1 tablet", or null when no dose was written. With several times beside it, it says
 * that this much is for each one: "total" alone could be read as the amount for the whole day.
 */
@Composable
fun doseWords(dose: String, timesADay: Int): String? = when {
    dose.isBlank() -> null
    timesADay > 1 -> stringResource(R.string.med_total_dose_each, dose)
    else -> stringResource(R.string.med_total_dose, dose)
}
