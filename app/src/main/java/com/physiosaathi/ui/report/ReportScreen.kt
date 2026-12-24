package com.physiosaathi.ui.report

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.theme.PanelTone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Report: choose the period, see a preview of the PDF page, share it. */
@Composable
fun ReportScreen(
    onBack: () -> Unit,
    viewModel: ReportViewModel = viewModel(factory = ReportViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pickingDates by rememberSaveable { mutableStateOf(false) }
    val chooserTitle = stringResource(R.string.report_share_title)

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_report), onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val from = state.fromDay
            val to = state.toDay
            if (from != null && to != null) {
                Panel(tone = PanelTone.LAVENDER) {
                    Text(stringResource(R.string.report_range), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.report_period_short, formatDate(LocalDate.ofEpochDay(from)), formatDate(LocalDate.ofEpochDay(to))),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (state.lastVisitDay == from) {
                        Text(stringResource(R.string.report_since_last_visit), style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(onClick = { pickingDates = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.report_change_dates)) }
                }
            }

            Button(
                onClick = { state.file?.let { ReportFiles.share(context, it, chooserTitle) } },
                enabled = state.file != null && !state.creating,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            ) { Text(stringResource(R.string.action_share_whatsapp), style = MaterialTheme.typography.titleMedium) }

            SectionHeading(stringResource(R.string.report_preview))
            Box(
                Modifier.fillMaxWidth().aspectRatio(595f / 842f)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    state.creating -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.report_creating))
                    }
                    state.error -> Text(stringResource(R.string.report_error), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                    state.preview != null -> Image(
                        bitmap = state.preview!!.asImageBitmap(),
                        contentDescription = stringResource(R.string.report_preview),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (pickingDates && state.fromDay != null && state.toDay != null) {
        RangePickerDialog(
            initialFrom = state.fromDay!!,
            initialTo = state.toDay!!,
            onDismiss = { pickingDates = false },
            onConfirm = { f, t -> pickingDates = false; viewModel.setRange(f, t) },
        )
    }
}

/** Material date-range picker. Only dates up to today can be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangePickerDialog(initialFrom: Long, initialTo: Long, onDismiss: () -> Unit, onConfirm: (Long, Long) -> Unit) {
    fun Long.toUtcMillis() = LocalDate.ofEpochDay(this).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.utcMillisToDay() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
    val todayMillis = LocalDate.now().toEpochDay().toUtcMillis()

    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialFrom.toUtcMillis(),
        initialSelectedEndDateMillis = initialTo.toUtcMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMillis
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val start = state.selectedStartDateMillis
                    val end = state.selectedEndDateMillis ?: start
                    if (start != null && end != null) onConfirm(start.utcMillisToDay(), end.utcMillisToDay())
                },
                enabled = state.selectedStartDateMillis != null,
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DateRangePicker(state = state, modifier = Modifier.weight(1f), title = null, headline = null, showModeToggle = true)
    }
}
