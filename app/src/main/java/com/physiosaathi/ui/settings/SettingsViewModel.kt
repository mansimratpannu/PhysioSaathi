package com.physiosaathi.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.data.settings.UserSettings
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.data.db.PhysioDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class SettingsViewModel(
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

    fun setReportInEnglish(english: Boolean) = viewModelScope.launch { repo.setReportInEnglish(english) }

    fun setExerciseRemindersOn(on: Boolean) = viewModelScope.launch { repo.setExerciseRemindersOn(on) }

    fun setMedicineRemindersOn(on: Boolean) = viewModelScope.launch { repo.setMedicineRemindersOn(on) }

    fun setExerciseReminderTimes(times: List<Int>) = viewModelScope.launch { repo.setExerciseReminderTimes(times) }

    /** Deletes all data on this phone: the database (plan, history) and the settings. */
    fun clearAll(onDone: () -> Unit) = viewModelScope.launch {
        withContext(Dispatchers.IO) { database.clearAllTables() }
        repo.clear()
        onDone()
    }

    companion object {
        val Factory = physioViewModelFactory { SettingsViewModel(it.settingsRepository, it.database) }
    }
}
