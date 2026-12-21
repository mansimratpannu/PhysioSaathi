package com.physiosaathi.ui.report

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.ReportBuilder
import com.physiosaathi.report.PdfReportWriter
import com.physiosaathi.report.ReportFiles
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
import kotlinx.coroutines.withContext
import java.io.File

data class ReportUiState(
    val fromDay: Long? = null,
    val toDay: Long? = null,
    /** The previous doctor visit, if known (shown as "Since last visit"). */
    val lastVisitDay: Long? = null,
    val creating: Boolean = true,
    val preview: Bitmap? = null,
    val file: File? = null,
    val error: Boolean = false,
)

class ReportViewModel(
    private val appContext: Context,
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
    /**
     * Builds the PDF for a period and renders its preview. A seam only so tests can
     * check the period/state logic without Android's PDF machinery; the factory
     * always uses the real builder below.
     */
    private val buildReport: suspend (fromDay: Long, toDay: Long) -> Pair<File, Bitmap> = { from, to ->
        val s = settings.settings.first()
        withContext(Dispatchers.IO) {
            val data = history.buildReport(s.patientName, s.doctorName, from, to, todayEpochDay())
            val file = ReportFiles.newReportFile(appContext, to)
            PdfReportWriter(appContext, english = s.reportInEnglish).write(data, file)
            file to ReportFiles.renderPreview(file)
        }
    },
) : ViewModel() {

    private val _state = MutableStateFlow(ReportUiState())
    val state: StateFlow<ReportUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        // Default period: since the last visit (or since the plan started) until today.
        viewModelScope.launch {
            val today = todayEpochDay()
            val lastVisit = settings.settings.first().lastVisit?.toEpochDay()
            val from = ReportBuilder.defaultFromDay(today, lastVisit, history.planStartDays())
            _state.update { it.copy(lastVisitDay = lastVisit) }
            setRange(from, today)
        }
    }

    /** Builds the PDF for a new period and renders the preview. */
    fun setRange(fromDay: Long, toDay: Long) {
        _state.update { it.copy(fromDay = fromDay, toDay = toDay, creating = true, error = false) }
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val (file, preview) = buildReport(fromDay, toDay)
                _state.update { it.copy(creating = false, preview = preview, file = file) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ReportViewModel", "Report failed", e)
                _state.update { it.copy(creating = false, error = true, file = null) }
            }
        }
    }

    companion object {
        val Factory = physioViewModelFactory { ReportViewModel(it.appContext, it.settingsRepository, it.historyRepository) }
    }
}
