package com.physiosaathi

import android.app.Activity
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.util.Log
import com.physiosaathi.reminders.Notifications
import com.physiosaathi.steps.StepSampling
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

        // The daily safety net for anything saveChanges() below could not send.
        appScope.launch {
            com.physiosaathi.sync.AutoBackupScheduler.reschedule(this@PhysioApp)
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

        appScope.launch { saveChanges() }

        registerActivityLifecycleCallbacks(OnScreen { container.onScreen = it })
        // The doctor's plan: when the app starts, somebody logs in, or the connection comes back.
        appScope.launch {
            combine(container.settingsRepository.signedIn.distinctUntilChanged(), connected()) { _, _ -> }
                .debounce(500)
                .collect {
                    try {
                        container.doctorPlanSync.check()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("DoctorPlan", "Could not look for a plan", e)
                    }
                }
        }
    }

    /** Counts the screens that are showing. There is one, but rotating it overlaps two. */
    private class OnScreen(private val changed: (Boolean) -> Unit) : ActivityLifecycleCallbacks {
        private var showing = 0

        override fun onActivityStarted(activity: Activity) = changed(++showing > 0)
        override fun onActivityStopped(activity: Activity) = changed(--showing > 0)
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /**
     * Saves the patient's records to Firestore a few seconds after they change.
     *
     * Also runs when somebody logs in and when the connection comes back, so exercises done
     * with no signal are sent as soon as there is one. Whether anything may be sent at all is
     * decided inside [com.physiosaathi.sync.SyncRepository.autoBackup].
     */
    @OptIn(FlowPreview::class)
    private suspend fun saveChanges() {
        val settings = container.settingsRepository
        // Only what is actually sent. Watching every setting would include the time of the
        // last automatic save, and each save would then set off the next one.
        val patient = settings.settings.map {
            listOf(it.patientName, it.doctorName, it.nextVisit, it.lastVisit, it.profile)
        }.distinctUntilChanged()
        val records = container.database.invalidationTracker.createFlow(
            "plan_exercises", "medicines", "sessions", "dose_logs", "walks", "day_steps", "weights",
        )
        combine(
            records.map { },
            patient,
            settings.earnedAwards.distinctUntilChanged(),
            settings.signedIn.distinctUntilChanged(),
            connected(),
        ) { _, _, _, _, _ -> }
            .debounce(SAVE_AFTER_MILLIS)
            .conflate()
            .collect {
                try {
                    container.syncRepository.autoBackup()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The next change, or the daily alarm, tries again.
                    Log.w("AutoBackup", "Could not save", e)
                }
                delay(SAVE_AT_MOST_EVERY_MILLIS)
            }
    }

    /** Emits once at the start, and again each time the phone gets a connection. */
    private fun connected(): Flow<Unit> = callbackFlow {
        trySend(Unit)
        val manager = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(Unit)
            }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }

    private companion object {
        /** Long enough for a burst of edits to finish, short enough to beat closing the app. */
        const val SAVE_AFTER_MILLIS = 5_000L

        /** The step count moves all day; there is no need to send every change of it. */
        const val SAVE_AT_MOST_EVERY_MILLIS = 60_000L
    }
}
