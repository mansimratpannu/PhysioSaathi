package com.physiosaathi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.physiosaathi.AppContainer
import com.physiosaathi.PhysioApp

/**
 * Small helper so every ViewModel can be built from the [AppContainer].
 *
 * Usage inside a ViewModel:
 *   companion object { val Factory = physioViewModelFactory { HomeViewModel(it.settingsRepository) } }
 */
inline fun <reified VM : ViewModel> physioViewModelFactory(
    crossinline create: (AppContainer) -> VM,
): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val app = this[APPLICATION_KEY] as PhysioApp
        create(app.container)
    }
}
