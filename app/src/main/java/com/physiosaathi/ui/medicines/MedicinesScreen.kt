package com.physiosaathi.ui.medicines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.DoseDay
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate

/** Today's doses (tap to mark taken) and the last 14 days. */
@Composable
fun MedicinesScreen(
    onBack: () -> Unit,
    onManage: () -> Unit,
    viewModel: MedicinesViewModel = viewModel(factory = MedicinesViewModel.Factory),
) {
    val today by viewModel.todayDoses.collectAsStateWithLifecycle()
    val past by viewModel.pastDays.collectAsStateWithLifecycle()

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_medicines), onBack = onBack) }) { padding ->
        val doses = today ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.med_today), style = MaterialTheme.typography.titleLarge)
            if (doses.isEmpty()) {
                Text(stringResource(R.string.med_empty), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(stringResource(R.string.med_tap_hint), style = MaterialTheme.typography.bodyMedium)
                doses.forEach { slot -> DoseRow(slot) { viewModel.toggle(slot) } }
            }
            FilledTonalButton(onClick = onManage) { Text(stringResource(R.string.action_manage_medicines)) }

            if (past.isNotEmpty()) {
                Text(stringResource(R.string.med_history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                past.forEach { PastDayCard(it) }
            }
        }
    }
}

/** A big tappable row with a check box. Taken doses turn green. */
@Composable
fun DoseRow(slot: DoseSlot, onToggle: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (slot.taken) StatusColors.good.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .toggleable(value = slot.taken, role = Role.Checkbox, onValueChange = { onToggle() })
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = slot.taken, onCheckedChange = null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("${formatTimeOfDay(slot.timeOfDay)} · ${slot.medicine.name}", style = MaterialTheme.typography.titleMedium)
                Text(slot.medicine.dose, style = MaterialTheme.typography.bodyMedium)
            }
            Text(stringResource(if (slot.taken) R.string.cd_dose_taken else R.string.cd_dose_not_taken), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun PastDayCard(day: DoseDay) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(formatDate(LocalDate.ofEpochDay(day.day)), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.med_history_line, day.taken, day.slots.size))
            day.slots.forEach { s ->
                Text((if (s.taken) "✓ " else "✗ ") + "${formatTimeOfDay(s.timeOfDay)} · ${s.medicine.name}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
