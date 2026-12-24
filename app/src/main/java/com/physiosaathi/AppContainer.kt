package com.physiosaathi

import android.content.Context
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.GoogleAccounts
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.WeightRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.data.settings.settingsDataStore
import com.physiosaathi.location.RideTracker
import com.physiosaathi.reminders.Notifications
import com.physiosaathi.reminders.ReminderScheduler
import com.physiosaathi.steps.DailyStepRecorder
import com.physiosaathi.steps.StepSensor
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.DoctorPlanSync
import com.physiosaathi.sync.CloudRole
import com.physiosaathi.sync.FirebaseServer
import com.physiosaathi.sync.FileCaregiverCache
import com.physiosaathi.sync.SyncRepository
import java.io.File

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

    /** The phone's pedometer, and the walks worked out from it. */
    val stepSensor: StepSensor by lazy { StepSensor(appContext) }

    val walkRepository: WalkRepository by lazy { WalkRepository(database) }

    /**
     * The distance of whatever is being recorded right now.
     *
     * One for the whole app, because the service does the measuring and a screen does the
     * showing, and they must not each have their own idea of how far somebody has gone.
     */
    val rideTracker: RideTracker by lazy { RideTracker(appContext) }

    val googleAccounts: GoogleAccounts by lazy { GoogleAccounts(appContext) }

    val weightRepository: WeightRepository by lazy {
        WeightRepository(database, settingsRepository)
    }

    val accountRepository: AccountRepository by lazy {
        AccountRepository(
            database.accountDao(),
            settingsRepository,
            cloud = { role -> if (role == AccountRole.PATIENT) patientCloud else caregiverCloud },
        )
    }

    /**
     * Logging in, saved records and sharing run on Firebase (Auth + Firestore). One
     * [FirebaseServer] per role, so a patient's sign-in and a family member's or a
     * doctor's can coexist on this phone without becoming each other.
     */
    private val patientCloud: FirebaseServer by lazy {
        FirebaseServer(appContext, CloudRole.PATIENT)
    }
    private val caregiverCloud: FirebaseServer by lazy {
        FirebaseServer(appContext, CloudRole.CAREGIVER)
    }

    val syncRepository: SyncRepository by lazy {
        SyncRepository(database.backupDao(), settingsRepository, apiFactory = { patientCloud })
    }

    /**
     * Family links. The cache directory is its own, apart from the database: copies of
     * a patient's progress held for a family member must be deletable without ever
     * touching this phone's own records.
     */
    val caregiverRepository: CaregiverRepository by lazy {
        CaregiverRepository(
            settingsRepository,
            FileCaregiverCache(File(appContext.filesDir, "caregiver")),
            apiFactory = { role ->
            when (role) {
                CloudRole.PATIENT -> patientCloud
                CloudRole.CAREGIVER -> caregiverCloud
            }
            },
        )
    }

    /** The plan from the doctor: fetched, put to use here, and the patient told about it. */
    val doctorPlanSync: DoctorPlanSync by lazy {
        DoctorPlanSync(caregiverRepository, planRepository, settingsRepository) { stored ->
            // At once: medicine times may have moved, and this process may be about to end.
            reminderScheduler.reschedule()
            // With the app open, Home says so instead.
            if (!onScreen) Notifications.showPlanUpdated(appContext, stored.doctorName)
        }
    }

    /** Whether any of the app is on the screen now. Kept by [PhysioApp]. */
    @Volatile
    var onScreen: Boolean = false

    val dailySteps: DailyStepRecorder by lazy {
        DailyStepRecorder(stepSensor, database.dayStepsDao(), settingsRepository)
    }
}
