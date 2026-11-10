package com.physiosaathi.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** One DataStore file ("settings") for the whole app. */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Everything we keep in settings, as one simple data class. */
data class UserSettings(
    val onboardingDone: Boolean = false,
    val patientName: String = "",
    val doctorName: String = "",
    val nextVisit: LocalDate? = null,
    /** The previous doctor visit (remembered when the next-visit date is moved on). Used as the report start. */
    val lastVisit: LocalDate? = null,
    val useFrontCamera: Boolean = true,   // front camera by default (works with the emulator's Webcam0)
    /** Beep on each counted repetition. On by default: the phone is too far away to feel it buzz. */
    val soundOn: Boolean = true,
    val reportInEnglish: Boolean = true,  // the PDF report is in English unless the user changes it
    val exerciseRemindersOn: Boolean = true,
    val medicineRemindersOn: Boolean = true,
    /** Exercise reminder times, minutes after midnight. Default 9:00 and 18:00. */
    val exerciseReminderTimes: List<Int> = DEFAULT_EXERCISE_TIMES,
) {
    companion object {
        val DEFAULT_EXERCISE_TIMES = listOf(9 * 60, 18 * 60)
    }
}

/**
 * Reads and writes [UserSettings] using Jetpack DataStore.
 * ViewModels observe [settings] as a Flow, so the UI updates automatically.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val PATIENT_NAME = stringPreferencesKey("patient_name")
        val DOCTOR_NAME = stringPreferencesKey("doctor_name")
        val NEXT_VISIT_EPOCH_DAY = longPreferencesKey("next_visit_epoch_day")
        val LAST_VISIT_EPOCH_DAY = longPreferencesKey("last_visit_epoch_day")
        val USE_FRONT_CAMERA = booleanPreferencesKey("use_front_camera")
        val SOUND_ON = booleanPreferencesKey("sound_on")
        val REPORT_IN_ENGLISH = booleanPreferencesKey("report_in_english")
        val EXERCISE_REMINDERS_ON = booleanPreferencesKey("exercise_reminders_on")
        val MEDICINE_REMINDERS_ON = booleanPreferencesKey("medicine_reminders_on")
        val EXERCISE_REMINDER_TIMES = stringPreferencesKey("exercise_reminder_times")  // e.g. "540,1080"
    }

    val settings: Flow<UserSettings> = dataStore.data.map { p ->
        UserSettings(
            onboardingDone = p[Keys.ONBOARDING_DONE] ?: false,
            patientName = p[Keys.PATIENT_NAME] ?: "",
            doctorName = p[Keys.DOCTOR_NAME] ?: "",
            nextVisit = p[Keys.NEXT_VISIT_EPOCH_DAY]?.let(LocalDate::ofEpochDay),
            lastVisit = p[Keys.LAST_VISIT_EPOCH_DAY]?.let(LocalDate::ofEpochDay),
            useFrontCamera = p[Keys.USE_FRONT_CAMERA] ?: true,
            soundOn = p[Keys.SOUND_ON] ?: true,
            reportInEnglish = p[Keys.REPORT_IN_ENGLISH] ?: true,
            exerciseRemindersOn = p[Keys.EXERCISE_REMINDERS_ON] ?: true,
            medicineRemindersOn = p[Keys.MEDICINE_REMINDERS_ON] ?: true,
            exerciseReminderTimes = p[Keys.EXERCISE_REMINDER_TIMES]
                ?.split(",")?.mapNotNull { it.toIntOrNull() }
                ?: UserSettings.DEFAULT_EXERCISE_TIMES,
        )
    }

    /** Saves the patient details and marks onboarding as finished. */
    suspend fun completeOnboarding(patientName: String, doctorName: String, nextVisit: LocalDate?) {
        dataStore.edit { p ->
            p[Keys.PATIENT_NAME] = patientName.trim()
            p[Keys.DOCTOR_NAME] = doctorName.trim()
            setVisit(p, nextVisit)
            p[Keys.ONBOARDING_DONE] = true
        }
    }

    /**
     * Saves new patient details. If the old "next visit" has already happened and the date is
     * now changed, the old date is remembered as the LAST visit (the report starts from there).
     */
    suspend fun updatePatientDetails(patientName: String, doctorName: String, nextVisit: LocalDate?, today: LocalDate = LocalDate.now()) {
        dataStore.edit { p ->
            val oldVisit = p[Keys.NEXT_VISIT_EPOCH_DAY]?.let(LocalDate::ofEpochDay)
            if (oldVisit != null && !oldVisit.isAfter(today) && oldVisit != nextVisit) {
                p[Keys.LAST_VISIT_EPOCH_DAY] = oldVisit.toEpochDay()
            }
            p[Keys.PATIENT_NAME] = patientName.trim()
            p[Keys.DOCTOR_NAME] = doctorName.trim()
            setVisit(p, nextVisit)
        }
    }

    suspend fun setUseFrontCamera(front: Boolean) {
        dataStore.edit { it[Keys.USE_FRONT_CAMERA] = front }
    }

    suspend fun setSoundOn(on: Boolean) {
        dataStore.edit { it[Keys.SOUND_ON] = on }
    }

    suspend fun setReportInEnglish(english: Boolean) {
        dataStore.edit { it[Keys.REPORT_IN_ENGLISH] = english }
    }

    suspend fun setExerciseRemindersOn(on: Boolean) {
        dataStore.edit { it[Keys.EXERCISE_REMINDERS_ON] = on }
    }

    suspend fun setMedicineRemindersOn(on: Boolean) {
        dataStore.edit { it[Keys.MEDICINE_REMINDERS_ON] = on }
    }

    /** Saves exercise reminder times (sorted, no duplicates). */
    suspend fun setExerciseReminderTimes(times: List<Int>) {
        dataStore.edit { it[Keys.EXERCISE_REMINDER_TIMES] = times.distinct().sorted().joinToString(",") }
    }

    /** Removes every setting. The app goes back to onboarding. */
    suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private fun setVisit(p: androidx.datastore.preferences.core.MutablePreferences, date: LocalDate?) {
        if (date == null) p.remove(Keys.NEXT_VISIT_EPOCH_DAY) else p[Keys.NEXT_VISIT_EPOCH_DAY] = date.toEpochDay()
    }
}
