package com.physiosaathi

import android.app.Application
import com.physiosaathi.reminders.Notifications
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
