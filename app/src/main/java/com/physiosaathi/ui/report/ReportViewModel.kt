package com.physiosaathi.ui.report

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.PeriodChoice
import com.physiosaathi.domain.ReportBuilder
import com.physiosaathi.domain.ReportData
import com.physiosaathi.domain.ReportPeriod
import com.physiosaathi.report.OwnReportSource
import com.physiosaathi.report.PatientReportSource
import com.physiosaathi.report.PdfReportWriter
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.report.ReportSource
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** One finished report: the figures for the screen, the PDF to send, and a picture of each of its pages. */
class BuiltReport(val data: ReportData, val file: File, val pages: List<Bitmap>)

data class ReportUiState(
    /** Whose report it is. Empty until their records have been read. */
    val patientName: String = "",
    /** The last day anything is known about: today, or the day a patient's phone last saved its records. */
    val lastDay: Long? = null,
    /** The periods offered as one tap. Empty until the plan and the last visit have been read. */
    val choices: List<PeriodChoice> = emptyList(),
    val period: ReportPeriod? = null,
    val fromDay: Long? = null,
    val toDay: Long? = null,
    /** The report for exactly [fromDay] to [toDay], or null while it is being made or when it failed. */
    val report: BuiltReport? = null,
    val error: Boolean = false,
)

class ReportViewModel(
    private val appContext: Context,
    private val settings: SettingsRepository,
    private val source: ReportSource,
    /**
     * Builds the PDF for a period and renders its pages. A seam only so tests can
     * check the period/state logic without Android's PDF machinery; the factory
     * always uses the real builder below.
     */
    private val buildReport: suspend (fromDay: Long, toDay: Long) -> BuiltReport = { from, to ->
        val english = settings.settings.first().reportInEnglish
        withContext(Dispatchers.IO) {
            // One at a time. Changing the dates twice quickly cancels the first build, but one that
            // is already drawing cannot stop, and both write to the same folder.
            writing.withLock {
                val data = source.report(from, to)
                val file = ReportFiles.newReportFile(appContext, data.patientName, to)
                PdfReportWriter(appContext, english = english).write(data, file)
                BuiltReport(data, file, ReportFiles.renderPages(file))
            }
        }
    },
) : ViewModel() {

    private val _state = MutableStateFlow(ReportUiState())
    val state: StateFlow<ReportUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        start()
    }

    /** Opens on the default period: since the last visit (or since the plan started) until the last day known. */
    private fun start() {
        _state.update { it.copy(error = false) }
        viewModelScope.launch {
            try {
                val basis = source.basis()
                val choices = ReportBuilder.periodChoices(basis.lastDay, basis.lastVisit, basis.planStarts)
                _state.update { it.copy(patientName = basis.patientName, choices = choices, lastDay = basis.lastDay) }
                build(ReportBuilder.defaultPeriod(basis.lastDay, basis.lastVisit, basis.planStarts), basis.lastDay)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ReportViewModel", "No records to report on", e)
                _state.update { it.copy(error = true) }
            }
        }
    }

    /** One of the ready-made periods, always up to the last day known. */
    fun choose(choice: PeriodChoice) = build(choice, _state.value.lastDay ?: todayEpochDay())

    /** They want to pick the dates. The report stays as it is until they do. */
    fun chooseOther() = _state.update { it.copy(period = ReportPeriod.OTHER) }

    fun setDates(fromDay: Long, toDay: Long) = build(PeriodChoice(ReportPeriod.OTHER, fromDay), toDay)

    fun tryAgain() {
        val s = _state.value
        if (s.period != null && s.fromDay != null && s.toDay != null) build(PeriodChoice(s.period, s.fromDay), s.toDay)
        else start()
    }

    private fun build(choice: PeriodChoice, toDay: Long) {
        _state.update { it.copy(period = choice.period, fromDay = choice.fromDay, toDay = toDay, report = null, error = false) }
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val report = buildReport(choice.fromDay, toDay)
                _state.update { it.copy(report = report) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ReportViewModel", "Report failed", e)
                _state.update { it.copy(error = true) }
            }
        }
    }

    companion object {
        private val writing = Mutex()

        val Factory = physioViewModelFactory {
            ReportViewModel(it.appContext, it.settingsRepository, OwnReportSource(it.settingsRepository, it.historyRepository))
        }

        /** The report about a patient linked to the doctor signed in here. */
        fun factory(patientEmail: String) = physioViewModelFactory {
            ReportViewModel(it.appContext, it.settingsRepository, PatientReportSource(it.caregiverRepository, patientEmail))
        }
    }
}
