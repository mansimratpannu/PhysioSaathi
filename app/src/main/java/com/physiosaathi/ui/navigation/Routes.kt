package com.physiosaathi.ui.navigation

import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side

/** The name ("route") of every screen. Navigation uses these strings. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val LOGIN = "login"
    const val HOME = "home"

    /** The plan from the doctor, to read. */
    const val PLAN = "plan"
    const val EXERCISE_PICKER = "exercise_picker"

    /** Only the exercises from the plan, opened from Workout. */
    const val MY_EXERCISES = "my_exercises"

    /** Everything earned so far, opened from the profile. */
    const val AWARDS = "awards"

    /** The page of one activity, e.g. walk/CYCLE. */
    const val WALK_ACTIVITY = "walk/{activity}"
    const val ARG_ACTIVITY = "activity"

    fun walkWith(activity: String) = "walk/$activity"
    const val MEDICINES = "medicines"
    const val HISTORY = "history"
    const val REPORT = "report"
    const val SETTINGS = "settings"

    /** One settings section. The argument is a [com.physiosaathi.ui.settings.SettingsSection] name. */
    const val SETTINGS_SECTION = "settings/{section}"
    const val ARG_SECTION = "section"

    fun settingsSection(section: String) = "settings/$section"
    const val PROFILE = "profile"

    /** "I'm a family member": sign in as a caregiver and follow a patient's progress. */
    const val CAREGIVER = "caregiver"

    /** "I'm a doctor": the same screen, framed for a doctor; role comes from the invite. */
    const val DOCTOR = "doctor"

    /** The report about one of the doctor's patients, made on the doctor's own phone. */
    const val PATIENT_REPORT = "doctor/report/{email}"
    const val ARG_EMAIL = "email"

    fun patientReport(email: String) = "doctor/report/${android.net.Uri.encode(email)}"

    // The session screen receives which exercise to do, on which side, and how many reps.
    const val ARG_EXERCISE = "exerciseId"
    const val ARG_SIDE = "side"
    const val ARG_REPS = "reps"
    const val ARG_SETS = "sets"
    const val ARG_PLAN_ITEM = "planItemId"

    /** Seconds each hold lasts, 0 = the app's own time. Only means something for a timed exercise. */
    const val ARG_HOLD = "hold"
    const val SESSION =
        "session/{$ARG_EXERCISE}?$ARG_SIDE={$ARG_SIDE}&$ARG_REPS={$ARG_REPS}&$ARG_SETS={$ARG_SETS}&$ARG_PLAN_ITEM={$ARG_PLAN_ITEM}&$ARG_HOLD={$ARG_HOLD}"

    /**
     * Builds the route to start a session, e.g. "session/mini_squat?side=EITHER&reps=10&sets=2&planItemId=3".
     * [planItemId] 0 = practice session (not part of the plan).
     */
    fun session(
        exerciseId: String, side: Side, repsPerSet: Int, sets: Int,
        planItemId: Long = 0L, holdSeconds: Int? = null,
    ) = "session/${android.net.Uri.encode(exerciseId)}?$ARG_SIDE=${side.name}&$ARG_REPS=$repsPerSet&$ARG_SETS=$sets&$ARG_PLAN_ITEM=$planItemId&$ARG_HOLD=${holdSeconds ?: 0}"

    /**
     * The page one exercise opens on: what it is, how long, and a Start button.
     *
     * Carries exactly the arguments [session] does, so starting from here is a handover
     * rather than a second lookup, and backing out of the camera lands here rather than all
     * the way out to the list.
     */
    const val EXERCISE_DETAIL =
        "exercise/{$ARG_EXERCISE}?$ARG_SIDE={$ARG_SIDE}&$ARG_REPS={$ARG_REPS}&$ARG_SETS={$ARG_SETS}&$ARG_PLAN_ITEM={$ARG_PLAN_ITEM}&$ARG_HOLD={$ARG_HOLD}"

    fun exerciseDetail(
        exerciseId: String, side: Side, repsPerSet: Int, sets: Int,
        planItemId: Long = 0L, holdSeconds: Int? = null,
    ) =
        "exercise/${android.net.Uri.encode(exerciseId)}?$ARG_SIDE=${side.name}&$ARG_REPS=$repsPerSet&$ARG_SETS=$sets&$ARG_PLAN_ITEM=$planItemId&$ARG_HOLD=${holdSeconds ?: 0}"

    fun exerciseDetail(item: PlanExerciseEntity) =
        exerciseDetail(item.exerciseId, item.side, item.repsPerSet, item.sets, item.id, item.holdSeconds)
}
