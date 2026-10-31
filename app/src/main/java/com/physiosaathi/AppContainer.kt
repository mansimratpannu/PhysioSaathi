package com.physiosaathi

import android.content.Context
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.data.settings.settingsDataStore

/**
 * Creates every repository exactly once and hands them to ViewModels.
 * When a ViewModel needs something, it asks the container for it.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext.settingsDataStore)
    }
}
