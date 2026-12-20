package com.physiosaathi

import android.app.Application
import com.physiosaathi.reminders.Notifications
import com.physiosaathi.steps.StepSampling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * The Application class is created once, before any screen.
 * It owns the [AppContainer], which builds and holds our repositories
 * (this is "manual dependency injection": no Hilt, just one plain object).
 */
class PhysioApp : Application() {
    lateinit var container: AppContainer
        private set

    /** Background work that lives as long as the app process. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)

        // All-day step counting. Opening the app is itself a reading, which is why someone
        // who checks their total several times a day gets a better one than the half-hourly
        // alarm alone would give.
        StepSampling.schedule(this)
        appScope.launch { container.dailySteps.sample() }

        // The daily automatic backup, if a connection exists. Re-setting it on every
        // start also covers a restore or a manual backup that just connected one.
        appScope.launch {
            com.physiosaathi.sync.AutoBackupScheduler.reschedule(this@PhysioApp, container.settingsRepository)
        }

        // Whenever the plan or the reminder settings change, set the next reminder again.
        appScope.launch {
            combine(
                container.settingsRepository.settings,
                container.database.planDao().observeExercises(),
                container.database.planDao().observeMedicines(),
            ) { _, _, _ -> }
                .debounce(500)   // wait until a burst of changes is finished
                .collect { container.reminderScheduler.reschedule() }
        }
    }
}
