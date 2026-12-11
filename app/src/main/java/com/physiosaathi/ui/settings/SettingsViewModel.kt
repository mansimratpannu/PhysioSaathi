package com.physiosaathi.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class SettingsViewModel(
    private val appContext: Context,
    private val repo: SettingsRepository,
    private val database: PhysioDatabase,
) : ViewModel() {

    /** null until the settings have been loaded from disk. */
    val settings: StateFlow<UserSettings?> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun saveDetails(name: String, doctor: String, visit: LocalDate?) = viewModelScope.launch {
        repo.updatePatientDetails(name, doctor, visit)
    }

    fun setUseFrontCamera(front: Boolean) = viewModelScope.launch { repo.setUseFrontCamera(front) }

    fun setSoundOn(on: Boolean) = viewModelScope.launch { repo.setSoundOn(on) }

    fun setVoiceOn(on: Boolean) = viewModelScope.launch { repo.setVoiceOn(on) }

    fun setProfile(profile: PatientProfile) = viewModelScope.launch { repo.setProfile(profile) }

    fun setStepGoal(steps: Int) = viewModelScope.launch { repo.setStepGoal(steps) }

    fun setStrideCm(stride: Float?) = viewModelScope.launch { repo.setStrideCm(stride) }

    fun setReportInEnglish(english: Boolean) = viewModelScope.launch { repo.setReportInEnglish(english) }

    fun setExerciseRemindersOn(on: Boolean) = viewModelScope.launch { repo.setExerciseRemindersOn(on) }

    fun setMedicineRemindersOn(on: Boolean) = viewModelScope.launch { repo.setMedicineRemindersOn(on) }

    fun setExerciseReminderTimes(times: List<Int>) = viewModelScope.launch { repo.setExerciseReminderTimes(times) }

    /** Deletes all data on this phone: the database (plan, history), the settings and any saved report. */
    fun clearAll(onDone: () -> Unit) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            database.clearAllTables()
            ReportFiles.deleteAll(appContext)
        }
        repo.clear()
        onDone()
    }

    companion object {
        val Factory = physioViewModelFactory { SettingsViewModel(it.appContext, it.settingsRepository, it.database) }
    }
}
