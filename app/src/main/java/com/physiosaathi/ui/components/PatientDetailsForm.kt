package com.physiosaathi.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Patient name, doctor name and next visit date.
 * Used both in onboarding and in Settings.
 */
@Composable
fun PatientDetailsForm(
    patientName: String,
    onPatientNameChange: (String) -> Unit,
    doctorName: String,
    onDoctorNameChange: (String) -> Unit,
    nextVisit: LocalDate?,
    onNextVisitChange: (LocalDate?) -> Unit,
    showNameError: Boolean,
    modifier: Modifier = Modifier,
    /**
     * False where the name has already been asked for. Onboarding collects it on the account
     * page now, and asking again two pages later reads as the app having lost it.
     */
    showName: Boolean = true,
) {
    Column(modifier, verticalArrangement = FormSpacing) {
        if (showName) PhysioField(
            value = patientName,
            onValueChange = onPatientNameChange,
            label = { Text(stringResource(R.string.label_patient_name)) },
            isError = showNameError,
            supportingText = if (showNameError) {
                { Text(stringResource(R.string.error_name_required)) }
            } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        PhysioField(
            value = doctorName,
            onValueChange = onDoctorNameChange,
            label = { Text(stringResource(R.string.label_doctor_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        DateField(
            label = stringResource(R.string.label_next_visit),
            date = nextVisit,
            onDateChange = onNextVisitChange,
        )
    }
}

/** Shows the chosen date; tapping it opens a calendar. Only today or later can be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, date: LocalDate?, onDateChange: (LocalDate?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    // The same white pill as a field, because to the person filling the form in it is one.
    Surface(
        onClick = { open = true },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(start = 22.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (date != null) formatDate(date) else stringResource(R.string.hint_pick_date),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Icon(painterResource(R.drawable.ic_calendar), contentDescription = null)
        }
    }
    if (open) {
        // The Material date picker works in UTC milliseconds at midnight.
        val todayUtcMillis = remember { LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= todayUtcMillis
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        onDateChange(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    open = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        ) {
            DatePicker(state = state)
        }
    }
}
