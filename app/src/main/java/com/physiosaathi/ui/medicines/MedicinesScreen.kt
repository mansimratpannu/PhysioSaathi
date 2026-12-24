package com.physiosaathi.ui.medicines

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.DoseDay
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.MedicineStock
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.fadeSpec
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate

/** Today's doses (tap to mark taken) and the last 14 days. */
@Composable
fun MedicinesScreen(
    onBack: () -> Unit,
    onOpenPlan: () -> Unit,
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
            SectionHeading(stringResource(R.string.med_today))
            if (doses.isEmpty()) {
                Panel(spacing = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconBadge(R.drawable.ic_medicine, tone = PanelTone.BLUSH)
                        Text(stringResource(R.string.med_empty), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            } else {
                Panel(tone = PanelTone.BLUSH, spacing = 10.dp) {
                    Text(stringResource(R.string.med_tap_hint), style = MaterialTheme.typography.bodyMedium)
                    doses.forEach { slot ->
                        DoseRow(slot, untaken = PanelTone.WHITE.container) { viewModel.toggle(slot) }
                    }
                }
            }
            // Tablets left, for the medicines due today. Counting is optional; when
            // it is on, marking a dose taken counts down and a low strip warns here.
            val medicinesToday = medicinesDueToday(doses)
            var counting by remember { mutableStateOf<MedicineEntity?>(null) }
            if (medicinesToday.isNotEmpty()) {
                SectionHeading(stringResource(R.string.med_tablets_title))
                Panel(spacing = 14.dp) {
                    medicinesToday.forEach { medicine ->
                        val left = medicine.tabletsLeft
                        val low = MedicineStock.isLow(left, medicine.timesOfDay.size)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(medicine.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when {
                                        left == null -> stringResource(R.string.med_tablets_not_counted)
                                        low -> stringResource(R.string.med_tablets_low, left)
                                        else -> stringResource(R.string.med_tablets_left, left)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (low) StatusColors.caution else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FilledTonalButton(onClick = { counting = medicine }) {
                                Text(stringResource(R.string.action_count_tablets))
                            }
                        }
                    }
                }
            }
            counting?.let { medicine ->
                CountTabletsDialog(
                    medicine = medicine,
                    onDismiss = { counting = null },
                    onSave = { count -> viewModel.setTabletsLeft(medicine.id, count); counting = null },
                    onStop = { viewModel.setTabletsLeft(medicine.id, null); counting = null },
                )
            }

            OutlinedButton(onClick = onOpenPlan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.action_see_plan)) }

            if (past.isNotEmpty()) {
                SectionHeading(stringResource(R.string.med_history))
                past.forEach { PastDayCard(it) }
            }
        }
    }
}

/** A big tappable row with a check box. Taken doses turn green. */
@Composable
fun DoseRow(
    slot: DoseSlot,
    /** The row before it is ticked. Grey inside a white card; white on a coloured one. */
    untaken: Color = MaterialTheme.colorScheme.surfaceVariant,
    onToggle: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = animateColorAsState(
                if (slot.taken) PanelTone.MINT.container else untaken, fadeSpec(), label = "dose",
            ).value,
        ),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .toggleable(value = slot.taken, role = Role.Checkbox, onValueChange = { onToggle() })
                .heightIn(min = 56.dp)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = slot.taken, onCheckedChange = null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("${formatTimeOfDay(slot.timeOfDay)} · ${slot.medicine.name}", style = MaterialTheme.typography.titleMedium)
                Text(slot.medicine.dose, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PastDayCard(day: DoseDay) {
    Panel(spacing = 4.dp) {
        Text(formatDate(LocalDate.ofEpochDay(day.day)), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.med_history_line, day.taken, day.slots.size))
        day.slots.forEach { s ->
            Text((if (s.taken) "✓ " else "✗ ") + "${formatTimeOfDay(s.timeOfDay)} · ${s.medicine.name}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CountTabletsDialog(
    medicine: MedicineEntity,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
    onStop: () -> Unit,
) {
    var text by remember(medicine.id) { mutableStateOf(medicine.tabletsLeft?.toString() ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(medicine.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.med_tablets_hint), style = MaterialTheme.typography.bodyMedium)
                PhysioField(
                    value = text,
                    onValueChange = { text = tabletCountInput(it) },
                    label = { Text(stringResource(R.string.med_tablets_title)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { tabletCount(text)?.let(onSave) },
                enabled = tabletCount(text) != null,
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (medicine.tabletsLeft != null) {
                    TextButton(onClick = onStop) { Text(stringResource(R.string.action_stop_counting)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** The medicines due today, once each however many doses of them there are. */
fun medicinesDueToday(doses: List<DoseSlot>): List<MedicineEntity> =
    doses.map { it.medicine }.distinctBy { it.id }

/** What the tablet-count field accepts: digits only, at most four of them. */
fun tabletCountInput(text: String): String = text.filter { it.isDigit() }.take(4)

/** The count typed, or null while the field is empty (Save stays disabled). */
fun tabletCount(text: String): Int? = text.toIntOrNull()
