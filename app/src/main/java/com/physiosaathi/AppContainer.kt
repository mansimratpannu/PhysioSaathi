package com.physiosaathi

import android.content.Context
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.data.settings.settingsDataStore
import com.physiosaathi.reminders.ReminderScheduler

/**
 * Creates every repository exactly once and hands them to ViewModels.
 * When a ViewModel needs something, it asks the container for it.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext.settingsDataStore)
    }

    /** The Room database. Created on first use ("lazy"). */
    val database: PhysioDatabase by lazy { PhysioDatabase.create(appContext) }

    val planRepository: PlanRepository by lazy { PlanRepository(database) }

    val historyRepository: HistoryRepository by lazy { HistoryRepository(database) }

    val reminderScheduler: ReminderScheduler by lazy { ReminderScheduler(appContext, settingsRepository, database) }
}
