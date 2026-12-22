package com.physiosaathi.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.Mobility
import com.physiosaathi.domain.PainAtRest
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.ui.theme.TextSize
import com.physiosaathi.ui.theme.ThemeChoice
import com.physiosaathi.domain.RecoveryStage
import com.physiosaathi.domain.Walking
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
    /**
     * Say the count and the corrections out loud during a session.
     *
     * On by default. For a knee exercise the patient stands SIDEWAYS to the phone and cannot
     * read the screen at all, and many of our patients read little in any language, so the
     * voice is the only way a correction actually reaches them.
     */
    val voiceOn: Boolean = true,
    /** Reminders during an exercise not to hold the breath. */
    val breathingCues: Boolean = true,
    /**
     * Whether the stick-figure demos move. On by default: the movement is the instruction.
     * Off shows a still frame instead -- for patients who find a screen of moving figures
     * distracting, and it saves battery on cheap phones. The phone's own animations-off
     * setting is honoured either way.
     */
    val animationsOn: Boolean = true,
    /** How large the words are, on top of the phone's own font size. */
    val textSize: TextSize = TextSize.NORMAL,
    /**
     * Which colours to show. Dark by default: it is the scheme the app was drawn for and the
     * one the icon comes from. A patient can choose otherwise -- a bright ward or sunlight
     * outdoors beats any palette chosen for them.
     */
    val theme: ThemeChoice = ThemeChoice.DARK,
    /** Whether a copy of these records may leave the phone. Defaults to allowed, which is
     *  what it was before the switch existed -- nothing starts backing itself up because of
     *  this default, since a backup still only happens when somebody asks for one. */
    val backupAllowed: Boolean = true,
    /**
     * Back up automatically about once a day. On by default, but it can only run once a
     * backup connection exists (a cloud sign-in the patient did), so a
     * fresh install sends nothing. Turning it off forgets the stored server token.
     */
    val autoBackupOn: Boolean = true,
    /** When automatic backup last tried, and whether it worked. Shown in Settings. */
    val lastAutoBackupAt: Long? = null,
    val lastAutoBackupSucceeded: Boolean? = null,
    val reportInEnglish: Boolean = true,  // the PDF report is in English unless the user changes it
    val exerciseRemindersOn: Boolean = true,
    val medicineRemindersOn: Boolean = true,
    /** Exercise reminder times, minutes after midnight. Default 9:00 and 18:00. */
    val exerciseReminderTimes: List<Int> = DEFAULT_EXERCISE_TIMES,
    /**
     * Height, weight and the rest of what the exercise advisor reads. Stays on the phone
     * like everything else; it is never put in the shared report.
     */
    val profile: PatientProfile = PatientProfile(),
    /** Steps a day to aim for. A physiotherapist should set this; the default is deliberately low. */
    val stepGoal: Int = Walking.DEFAULT_STEP_GOAL,
    /**
     * The patient's own measured step length in centimetres, if they paced one out. Null means
     * "work it out from my height", which is what nearly everyone will do.
     */
    val strideCm: Float? = null,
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
        val VOICE_ON = booleanPreferencesKey("voice_on")
        val BREATHING_CUES = booleanPreferencesKey("breathing_cues")
        val ANIMATIONS_ON = booleanPreferencesKey("animations_on")
        val TEXT_SIZE = stringPreferencesKey("text_size")
        val THEME = stringPreferencesKey("theme_choice")
        val BACKUP_ALLOWED = booleanPreferencesKey("backup_allowed")

        /**
         * Awards already won, by name.
         *
         * Kept rather than worked out afresh every time so that an award cannot be taken
         * back. The figures behind them are recomputed from a few years of history, and a
         * patient who keeps using this app for longer than that should not watch their first
         * month quietly disappear.
         */
        val EARNED_AWARDS = stringSetPreferencesKey("earned_awards")

        /** Whether somebody is signed in. Here, not in memory, so it survives a restart. */
        val SIGNED_IN = booleanPreferencesKey("signed_in")
        val FAILED_SIGN_INS = intPreferencesKey("failed_sign_ins")
        val LAST_FAILED_SIGN_IN = longPreferencesKey("last_failed_sign_in")

        /**
         * Whether this phone has connected cloud backup (Firebase) at least once.
         * There is no server address to type any more; this flag is what separates
         * "never connected, send nothing" from "connected, automatic backup may run".
         * The old server_address key is simply no longer read.
         */
        val CLOUD_CONNECTED = booleanPreferencesKey("cloud_connected")
        val LAST_SYNCED_AT = longPreferencesKey("last_synced_at")
        val AUTO_BACKUP_ON = booleanPreferencesKey("auto_backup_on")
        val LAST_AUTO_BACKUP_AT = longPreferencesKey("last_auto_backup_at")
        val LAST_AUTO_BACKUP_OK = booleanPreferencesKey("last_auto_backup_ok")
        /** The server token for automatic backup, Keystore-encrypted. See sync/TokenCipher. */
        val BACKUP_TOKEN = stringPreferencesKey("backup_token_encrypted")

        /**
         * The family-member (caregiver) sign-in on this phone: as whom, and the
         * session marker for it, Keystore-encrypted like the backup one.
         *
         * Kept in keys of their own, never the backup ones. The family member is a
         * different person with a different account; sharing the backup session
         * would let a caregiver sign-in quietly become the account this phone backs
         * up to. See sync/CaregiverRepository.
         */
        val CAREGIVER_EMAIL = stringPreferencesKey("caregiver_email")
        val CAREGIVER_TOKEN = stringPreferencesKey("caregiver_token_encrypted")
        val REPORT_IN_ENGLISH = booleanPreferencesKey("report_in_english")
        val EXERCISE_REMINDERS_ON = booleanPreferencesKey("exercise_reminders_on")
        val MEDICINE_REMINDERS_ON = booleanPreferencesKey("medicine_reminders_on")
        val EXERCISE_REMINDER_TIMES = stringPreferencesKey("exercise_reminder_times")  // e.g. "540,1080"
        val PROFILE_GOAL = stringPreferencesKey("profile_goal")
        val PROFILE_AGE = intPreferencesKey("profile_age_years")
        val PROFILE_HEIGHT = intPreferencesKey("profile_height_cm")
        val PROFILE_WEIGHT = floatPreferencesKey("profile_weight_kg")
        val PROFILE_AREAS = stringPreferencesKey("profile_areas")        // e.g. "KNEE,ANKLE"
        val PROFILE_SIDE = stringPreferencesKey("profile_side")
        val PROFILE_PAIN = stringPreferencesKey("profile_pain_at_rest")
        val PROFILE_STAGE = stringPreferencesKey("profile_stage")
        val PROFILE_MOBILITY = stringPreferencesKey("profile_mobility")
        val PROFILE_UNSTEADY = booleanPreferencesKey("profile_unsteady")
        val STEP_GOAL = intPreferencesKey("step_goal")
        val STRIDE_CM = floatPreferencesKey("stride_cm")

        /**
         * The phone's own running step total as of the last sample. Not a setting the person
         * ever sees -- it lives here because it must outlive the app being closed, which is
         * the whole point of counting this way.
         */
        val LAST_STEP_RAW = longPreferencesKey("last_step_raw")

    }

    val settings: Flow<UserSettings> = dataStore.data.map { p ->
        UserSettings(
            onboardingDone = p[Keys.ONBOARDING_DONE] ?: false,
            patientName = p[Keys.PATIENT_NAME] ?: "",
            doctorName = p[Keys.DOCTOR_NAME] ?: "",
            nextVisit = p[Keys.NEXT_VISIT_EPOCH_DAY]?.let(LocalDate::ofEpochDay),
            lastVisit = p[Keys.LAST_VISIT_EPOCH_DAY]?.let(LocalDate::ofEpochDay),
            useFrontCamera = p[Keys.USE_FRONT_CAMERA] ?: true,
            // Unknown or missing falls back to dark rather than throwing: a preferences file
            // written by a newer build, or hand-edited, must not stop the app from opening.
            theme = p[Keys.THEME]?.let { name -> ThemeChoice.entries.firstOrNull { it.name == name } }
                ?: ThemeChoice.DARK,
            backupAllowed = p[Keys.BACKUP_ALLOWED] ?: true,
            autoBackupOn = p[Keys.AUTO_BACKUP_ON] ?: true,
            lastAutoBackupAt = p[Keys.LAST_AUTO_BACKUP_AT],
            lastAutoBackupSucceeded = p[Keys.LAST_AUTO_BACKUP_OK],
            soundOn = p[Keys.SOUND_ON] ?: true,
            voiceOn = p[Keys.VOICE_ON] ?: true,
            breathingCues = p[Keys.BREATHING_CUES] ?: true,
            animationsOn = p[Keys.ANIMATIONS_ON] ?: true,
            textSize = p[Keys.TEXT_SIZE]?.let { name -> TextSize.entries.firstOrNull { it.name == name } }
                ?: TextSize.NORMAL,
            reportInEnglish = p[Keys.REPORT_IN_ENGLISH] ?: true,
            exerciseRemindersOn = p[Keys.EXERCISE_REMINDERS_ON] ?: true,
            medicineRemindersOn = p[Keys.MEDICINE_REMINDERS_ON] ?: true,
            exerciseReminderTimes = p[Keys.EXERCISE_REMINDER_TIMES]
                ?.split(",")?.mapNotNull { it.toIntOrNull() }
                ?: UserSettings.DEFAULT_EXERCISE_TIMES,
            profile = PatientProfile(
                goal = p[Keys.PROFILE_GOAL]?.let { name -> Goal.entries.firstOrNull { it.name == name } },
                ageYears = p[Keys.PROFILE_AGE],
                heightCm = p[Keys.PROFILE_HEIGHT],
                weightKg = p[Keys.PROFILE_WEIGHT],
                affectedAreas = p[Keys.PROFILE_AREAS]
                    ?.split(",")
                    ?.mapNotNull { name -> BodyPart.entries.firstOrNull { it.name == name } }
                    ?.toSet()
                    ?: emptySet(),
                affectedSide = p[Keys.PROFILE_SIDE].toEnum(Side.EITHER) { Side.entries },
                painAtRest = p[Keys.PROFILE_PAIN].toEnum(PainAtRest.NONE) { PainAtRest.entries },
                stage = p[Keys.PROFILE_STAGE].toEnum(RecoveryStage.UNKNOWN) { RecoveryStage.entries },
                mobility = p[Keys.PROFILE_MOBILITY].toEnum(Mobility.STANDS_FREELY) { Mobility.entries },
                unsteady = p[Keys.PROFILE_UNSTEADY] ?: false,
            ),
            stepGoal = p[Keys.STEP_GOAL] ?: Walking.DEFAULT_STEP_GOAL,
            strideCm = p[Keys.STRIDE_CM],
        )
    }

    /** The last raw reading, or null if the app has never taken one. */
    suspend fun lastStepRaw(): Long? = dataStore.data.first()[Keys.LAST_STEP_RAW]

    suspend fun setLastStepRaw(value: Long) {
        dataStore.edit { it[Keys.LAST_STEP_RAW] = value }
    }

    /** The profile as it stands, for code that needs it once rather than watching it. */
    suspend fun currentProfile(): PatientProfile = settings.first().profile

    /** The step goal as it stands. */
    suspend fun currentStepGoal(): Int = settings.first().stepGoal

    suspend fun setStepGoal(steps: Int) {
        dataStore.edit { it[Keys.STEP_GOAL] = steps.coerceIn(Walking.MIN_STEP_GOAL, Walking.MAX_STEP_GOAL) }
    }

    /** Null clears the measured stride, so distances go back to being worked out from height. */
    suspend fun setStrideCm(stride: Float?) {
        dataStore.edit { p -> p.put(Keys.STRIDE_CM, stride?.coerceIn(Walking.MIN_STRIDE_CM, Walking.MAX_STRIDE_CM)) }
    }

    /**
     * Saves the advisor answers. A blank age, height or weight is REMOVED rather than stored
     * as zero: the advisor is built to say less when it knows less, and a stored 0 would
     * make it think it knows.
     */
    suspend fun setProfile(profile: PatientProfile) {
        dataStore.edit { p -> writeProfile(p, profile) }
    }

    /** One writer, so onboarding and Settings can never save a profile differently. */
    private fun writeProfile(p: MutablePreferences, profile: PatientProfile) {
        run {
            p.put(Keys.PROFILE_GOAL, profile.goal?.name)
            p.put(Keys.PROFILE_AGE, profile.ageYears)
            p.put(Keys.PROFILE_HEIGHT, profile.heightCm)
            p.put(Keys.PROFILE_WEIGHT, profile.weightKg)
            p[Keys.PROFILE_AREAS] = profile.affectedAreas.joinToString(",") { it.name }
            p[Keys.PROFILE_SIDE] = profile.affectedSide.name
            p[Keys.PROFILE_PAIN] = profile.painAtRest.name
            p[Keys.PROFILE_STAGE] = profile.stage.name
            p[Keys.PROFILE_MOBILITY] = profile.mobility.name
            p[Keys.PROFILE_UNSTEADY] = profile.unsteady
        }
    }

    /** Saves the details and marks onboarding as finished. */
    suspend fun completeOnboarding(
        patientName: String,
        doctorName: String,
        nextVisit: LocalDate?,
        profile: PatientProfile = PatientProfile(),
    ) {
        dataStore.edit { p ->
            p[Keys.PATIENT_NAME] = patientName.trim()
            p[Keys.DOCTOR_NAME] = doctorName.trim()
            setVisit(p, nextVisit)
            writeProfile(p, profile)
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

    suspend fun setTheme(choice: ThemeChoice) {
        dataStore.edit { it[Keys.THEME] = choice.name }
    }

    /** Every award won so far, by name. Unknown names are ignored by the caller. */
    val earnedAwards: Flow<Set<String>> = dataStore.data.map { it[Keys.EARNED_AWARDS] ?: emptySet() }

    /** Adds to the awards already won. Never removes: that is the whole point of storing them. */
    suspend fun recordAwards(names: Set<String>) {
        if (names.isEmpty()) return
        dataStore.edit { it[Keys.EARNED_AWARDS] = (it[Keys.EARNED_AWARDS] ?: emptySet()) + names }
    }

    suspend fun setBackupAllowed(allowed: Boolean) {
        dataStore.edit { it[Keys.BACKUP_ALLOWED] = allowed }
    }

    /** Read once, for the sync code, which is not composing anything. */
    suspend fun backupAllowed(): Boolean = dataStore.data.first()[Keys.BACKUP_ALLOWED] ?: true

    suspend fun setUseFrontCamera(front: Boolean) {
        dataStore.edit { it[Keys.USE_FRONT_CAMERA] = front }
    }

    suspend fun setSoundOn(on: Boolean) {
        dataStore.edit { it[Keys.SOUND_ON] = on }
    }

    suspend fun setVoiceOn(on: Boolean) {
        dataStore.edit { it[Keys.VOICE_ON] = on }
    }

    /** Whether cloud backup has been connected on this phone at least once. */
    suspend fun cloudConnected(): Boolean = dataStore.data.first()[Keys.CLOUD_CONNECTED] ?: false

    /**
     * Connected means the flag OR a live session / stored token. Heals the
     * flag when the session proves it wrong, so a restore that replaced
     * settings can never strand Family & doctor behind "connect backup
     * first" while backup is in fact on.
     */
    suspend fun cloudConnectedEffective(hasLiveSession: Boolean): Boolean {
        if (cloudConnected()) return true
        val connected = hasLiveSession || storedBackupToken() != null
        if (connected) setCloudConnected(true)
        return connected
    }

    suspend fun setCloudConnected(connected: Boolean) {
        dataStore.edit { it[Keys.CLOUD_CONNECTED] = connected }
    }

    /** When the phone and the server last agreed, or null if they never have. */
    suspend fun lastSyncedAt(): Long? = dataStore.data.first()[Keys.LAST_SYNCED_AT]

    suspend fun setLastSyncedAt(millis: Long) {
        dataStore.edit { it[Keys.LAST_SYNCED_AT] = millis }
    }

    /**
     * Forgets when the last backup happened, because there is no longer one to have happened.
     *
     * Removes the key rather than writing 0: `lastSyncedAt()` returns whatever is stored, and a
     * stored 0 is a real time, so the screen would read "Last backed up: 1 January 1970".
     */
    suspend fun clearLastSyncedAt() {
        dataStore.edit { it.remove(Keys.LAST_SYNCED_AT) }
    }

    suspend fun autoBackupOn(): Boolean = dataStore.data.first()[Keys.AUTO_BACKUP_ON] ?: true

    suspend fun setAutoBackupOn(on: Boolean) {
        dataStore.edit { it[Keys.AUTO_BACKUP_ON] = on }
    }

    suspend fun lastAutoBackupAt(): Long? = dataStore.data.first()[Keys.LAST_AUTO_BACKUP_AT]

    /** Records an automatic attempt so Settings can say when it last ran and how it went. */
    suspend fun recordAutoBackup(atMillis: Long, succeeded: Boolean) {
        dataStore.edit {
            it[Keys.LAST_AUTO_BACKUP_AT] = atMillis
            it[Keys.LAST_AUTO_BACKUP_OK] = succeeded
        }
    }

    /** The encrypted cloud session marker kept for automatic backup, or null if none. */
    suspend fun storedBackupToken(): String? = dataStore.data.first()[Keys.BACKUP_TOKEN]

    suspend fun setStoredBackupToken(encrypted: String?) {
        dataStore.edit { p ->
            if (encrypted == null) p.remove(Keys.BACKUP_TOKEN) else p[Keys.BACKUP_TOKEN] = encrypted
        }
    }

    /** The family member's own email, or null if nobody is signed in as one on this phone. */
    suspend fun caregiverEmail(): String? = dataStore.data.first()[Keys.CAREGIVER_EMAIL]

    /** Their session marker, Keystore-encrypted, or null. See [Keys.CAREGIVER_TOKEN]. */
    suspend fun caregiverToken(): String? = dataStore.data.first()[Keys.CAREGIVER_TOKEN]

    suspend fun setCaregiverSession(email: String, encryptedToken: String?) {
        dataStore.edit { p ->
            p[Keys.CAREGIVER_EMAIL] = email
            if (encryptedToken == null) p.remove(Keys.CAREGIVER_TOKEN)
            else p[Keys.CAREGIVER_TOKEN] = encryptedToken
        }
    }

    suspend fun setCaregiverToken(encryptedToken: String?) {
        dataStore.edit { p ->
            if (encryptedToken == null) p.remove(Keys.CAREGIVER_TOKEN)
            else p[Keys.CAREGIVER_TOKEN] = encryptedToken
        }
    }

    /** Forgets the family-member sign-in entirely: email and session marker. */
    suspend fun clearCaregiverSession() {
        dataStore.edit { p ->
            p.remove(Keys.CAREGIVER_EMAIL)
            p.remove(Keys.CAREGIVER_TOKEN)
        }
    }

    val lastSyncedAtFlow: Flow<Long?> = dataStore.data.map { it[Keys.LAST_SYNCED_AT] }

    val signedIn: Flow<Boolean> = dataStore.data.map { it[Keys.SIGNED_IN] == true }

    suspend fun isSignedIn(): Boolean = dataStore.data.first()[Keys.SIGNED_IN] == true

    suspend fun setSignedIn(value: Boolean) {
        dataStore.edit { it[Keys.SIGNED_IN] = value }
    }

    suspend fun failedSignIns(): Int = dataStore.data.first()[Keys.FAILED_SIGN_INS] ?: 0

    suspend fun lastFailedSignInAt(): Long = dataStore.data.first()[Keys.LAST_FAILED_SIGN_IN] ?: 0L

    suspend fun setFailedSignIns(count: Int, atMillis: Long) {
        dataStore.edit {
            it[Keys.FAILED_SIGN_INS] = count
            it[Keys.LAST_FAILED_SIGN_IN] = atMillis
        }
    }

    /**
     * Writes back the patient's own details from a backup, exactly as they were stored.
     *
     * Deliberately not [updatePatientDetails], which moves an appointment that has passed into
     * "last visit" against today's date. That is right when somebody edits their details and
     * wrong when restoring: a backup should come back as it was written, not be reinterpreted
     * by the calendar of whatever day it happens to be restored on.
     *
     * Touches nothing about this phone -- not the language, the sounds, the camera or the
     * reminders. Those belong to the handset, not to the person.
     */
    /**
     * Marks onboarding finished and changes nothing else.
     *
     * For the patient who recovered a backup instead of answering the questions.
     * [completeOnboarding] would write the profile collected by the pages, which in that case is
     * empty, straight over the one the restore just brought back.
     */
    suspend fun markOnboardingDone() {
        dataStore.edit { it[Keys.ONBOARDING_DONE] = true }
    }

    suspend fun restorePatientDetails(
        patientName: String,
        doctorName: String,
        nextVisitEpochDay: Long?,
        lastVisitEpochDay: Long?,
        profile: PatientProfile,
        stepGoal: Int,
        strideCm: Float?,
    ) {
        dataStore.edit { p ->
            p[Keys.PATIENT_NAME] = patientName
            p[Keys.DOCTOR_NAME] = doctorName
            if (nextVisitEpochDay == null) p.remove(Keys.NEXT_VISIT_EPOCH_DAY)
            else p[Keys.NEXT_VISIT_EPOCH_DAY] = nextVisitEpochDay
            if (lastVisitEpochDay == null) p.remove(Keys.LAST_VISIT_EPOCH_DAY)
            else p[Keys.LAST_VISIT_EPOCH_DAY] = lastVisitEpochDay
            p[Keys.STEP_GOAL] = stepGoal
            if (strideCm == null) p.remove(Keys.STRIDE_CM) else p[Keys.STRIDE_CM] = strideCm
            writeProfile(p, profile)
        }
    }

    suspend fun setBreathingCues(on: Boolean) {
        dataStore.edit { it[Keys.BREATHING_CUES] = on }
    }

    suspend fun setAnimationsOn(on: Boolean) {
        dataStore.edit { it[Keys.ANIMATIONS_ON] = on }
    }

    suspend fun setTextSize(size: TextSize) {
        dataStore.edit { it[Keys.TEXT_SIZE] = size.name }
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

    /** Stores a value, or removes the key when the value is null. */
    private fun <T : Any> androidx.datastore.preferences.core.MutablePreferences.put(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else set(key, value)
    }

    private fun setVisit(p: androidx.datastore.preferences.core.MutablePreferences, date: LocalDate?) {
        if (date == null) p.remove(Keys.NEXT_VISIT_EPOCH_DAY) else p[Keys.NEXT_VISIT_EPOCH_DAY] = date.toEpochDay()
    }
}

/**
 * Reads a stored enum name back, falling back to [fallback] if the name is missing or is one
 * we no longer have. Without this, renaming an enum entry would crash the app on start-up.
 */
private fun <T : Enum<T>> String?.toEnum(fallback: T, entries: () -> List<T>): T =
    entries().firstOrNull { it.name == this } ?: fallback
