package com.physiosaathi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.VisitStatus
import com.physiosaathi.util.visitStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

data class HomeUiState(
    val patientName: String = "",
    val visit: VisitStatus = VisitStatus.NotSet,
    val streakDays: Int = 0,           // filled in properly in milestone M4
    val hasPlan: Boolean = false,      // filled in properly in milestone M4
)

class HomeViewModel(settings: SettingsRepository) : ViewModel() {

    val state: StateFlow<HomeUiState> = settings.settings
        .map { s ->
            HomeUiState(
                patientName = s.patientName,
                visit = visitStatus(LocalDate.now(), s.nextVisit),
            )
        }
        // stateIn turns the Flow into a StateFlow the screen can read at any time.
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    companion object {
        val Factory = physioViewModelFactory { HomeViewModel(it.settingsRepository) }
    }
}
