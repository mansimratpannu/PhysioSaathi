package com.physiosaathi.ui.caregiver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.MedicineNames
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.TimeChips

/** Dialog to add or change a medicine: name, dose and the times of day. */
@Composable
internal fun MedicineEditorDialog(
    editing: PlanMedicine?,
    onDismiss: () -> Unit,
    onSave: (PlanMedicine) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(editing?.name ?: "") }
    var dose by rememberSaveable { mutableStateOf(editing?.dose ?: "") }
    var times by rememberSaveable { mutableStateOf(editing?.times ?: listOf(8 * 60, 20 * 60)) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    val nameMissing = name.isBlank()
    // Unlike the patient copying a sheet, the doctor is the one who knows the dose, and there is
    // no sheet left for the patient to look it up on.
    val doseMissing = dose.isBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (editing == null) R.string.plan_add_medicine else R.string.plan_edit_medicine)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PhysioField(
                    value = name,
                    onValueChange = { name = it.take(DoctorPlan.MAX_MEDICINE_TEXT) },
                    label = { Text(stringResource(R.string.plan_medicine_name)) },
                    supportingText = {
                        Text(
                            stringResource(
                                if (showErrors && nameMissing) R.string.plan_medicine_needs_name
                                else R.string.plan_medicine_name_hint,
                            ),
                        )
                    },
                    isError = showErrors && nameMissing,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MedicineNameSuggestions(typed = name, onPick = { name = it })
                PhysioField(
                    value = dose,
                    onValueChange = { dose = it.take(DoctorPlan.MAX_MEDICINE_TEXT) },
                    label = { Text(stringResource(R.string.plan_medicine_dose)) },
                    supportingText = if (showErrors && doseMissing) {
                        { Text(stringResource(R.string.plan_medicine_needs_dose)) }
                    } else {
                        null
                    },
                    isError = showErrors && doseMissing,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.plan_medicine_times), style = MaterialTheme.typography.titleSmall)
                TimeChips(times = times, onChange = { times = it.take(DoctorPlan.MEDICINE_TIMES_RANGE.last) })
                if (showErrors && times.isEmpty()) {
                    Text(stringResource(R.string.plan_medicine_needs_time), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (nameMissing || doseMissing || times.isEmpty()) showErrors = true
                    else onSave(PlanMedicine(name.trim(), dose.trim(), times.sorted()))
                },
            ) { Text(stringResource(if (editing == null) R.string.action_add else R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * Common medicine names matching what has been typed, to tap instead of typing the rest.
 * Names only (see domain/MedicineNames.kt): the dose is always the doctor's to write.
 */
@Composable
private fun MedicineNameSuggestions(typed: String, onPick: (String) -> Unit) {
    val suggestions = remember(typed) { MedicineNames.search(typed) }
    if (suggestions.isEmpty()) return
    Column {
        Text(stringResource(R.string.plan_medicine_suggestions), style = MaterialTheme.typography.labelLarge)
        suggestions.forEach { suggestion ->
            TextButton(onClick = { onPick(suggestion) }, modifier = Modifier.fillMaxWidth()) {
                Text(suggestion, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
