package com.physiosaathi.ui.medicines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.DoseDay
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.util.todayEpochDay
import com.physiosaathi.util.todayFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MedicinesViewModel(private val history: HistoryRepository) : ViewModel() {

    /** Today's doses (null while loading). Rolls over at midnight. */
    val todayDoses: StateFlow<List<DoseSlot>?> = todayFlow()
        .flatMapLatest { today -> history.observeDay(today).map { it.doses } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The 13 days before today. */
    val pastDays: StateFlow<List<DoseDay>> = todayFlow()
        .flatMapLatest { today -> history.observeDoseHistory(today - 13, today - 1) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Tap on a dose: taken ↔ not taken. */
    fun toggle(slot: DoseSlot) = viewModelScope.launch {
        history.setDoseTaken(slot.medicine.id, todayEpochDay(), slot.timeOfDay, !slot.taken, System.currentTimeMillis())
    }

    /** Sets the tablet count for a medicine, or null to stop counting. */
    fun setTabletsLeft(medicineId: Long, count: Int?) = viewModelScope.launch {
        history.setTabletsLeft(medicineId, count)
    }

    companion object {
        val Factory = physioViewModelFactory { MedicinesViewModel(it.historyRepository) }
    }
}
