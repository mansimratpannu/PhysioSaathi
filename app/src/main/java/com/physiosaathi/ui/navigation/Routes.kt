package com.physiosaathi.ui.navigation

import com.physiosaathi.engine.Side

/** The name ("route") of every screen. Navigation uses these strings. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val LOGIN = "login"
    const val HOME = "home"
    const val PLAN = "plan"

    /** The plan with the add-a-medicine editor already open, for the plus button. */
    const val PLAN_ADD_MEDICINE = "plan/add_medicine"
    const val EXERCISE_PICKER = "exercise_picker"
    const val ADVISOR = "advisor"

    /** The plan for today, opened from the Exercises card on the Workout tab. */
    const val EXERCISE_LIST = "exercise_list"

    /** Everything earned so far, opened from the profile. */
    const val AWARDS = "awards"

    /** One day's full details, opened from Progress. Argument is the epoch day. */
    const val DAY_DETAIL = "day/{day}"
    const val ARG_DAY = "day"
    fun dayDetail(day: Long) = "day/$day"
    const val NOTIFICATIONS = "notifications"

    /** The recorder with one activity already chosen, e.g. walk/CYCLE. */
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

    // The session screen receives which exercise to do, on which side, and how many reps.
    const val ARG_EXERCISE = "exerciseId"
    const val ARG_SIDE = "side"
    const val ARG_REPS = "reps"
    const val ARG_SETS = "sets"
    const val ARG_PLAN_ITEM = "planItemId"
    const val ARG_MODE = "mode"
    const val SESSION =
        "session/{$ARG_EXERCISE}?$ARG_SIDE={$ARG_SIDE}&$ARG_REPS={$ARG_REPS}&$ARG_SETS={$ARG_SETS}&$ARG_PLAN_ITEM={$ARG_PLAN_ITEM}&$ARG_MODE={$ARG_MODE}"

    /**
     * Builds the route to start a session, e.g. "session/mini_squat?side=EITHER&reps=10&sets=2&planItemId=3".
     * [planItemId] 0 = practice session (not part of the plan).
     */
    fun session(
        exerciseId: String, side: Side, repsPerSet: Int, sets: Int,
        planItemId: Long = 0L, mode: String = "CAMERA",
    ) = "session/${android.net.Uri.encode(exerciseId)}?$ARG_SIDE=${side.name}&$ARG_REPS=$repsPerSet&$ARG_SETS=$sets&$ARG_PLAN_ITEM=$planItemId&$ARG_MODE=$mode"

    /**
     * The page one exercise opens on: what it is, why, how long, and a Start button.
     *
     * Carries exactly the arguments [session] does, so starting from here is a handover
     * rather than a second lookup, and backing out of the camera lands here rather than all
     * the way out to the list.
     */
    const val EXERCISE_DETAIL =
        "exercise/{$ARG_EXERCISE}?$ARG_SIDE={$ARG_SIDE}&$ARG_REPS={$ARG_REPS}&$ARG_SETS={$ARG_SETS}&$ARG_PLAN_ITEM={$ARG_PLAN_ITEM}"

    fun exerciseDetail(exerciseId: String, side: Side, repsPerSet: Int, sets: Int, planItemId: Long = 0L) =
        "exercise/${android.net.Uri.encode(exerciseId)}?$ARG_SIDE=${side.name}&$ARG_REPS=$repsPerSet&$ARG_SETS=$sets&$ARG_PLAN_ITEM=$planItemId"
}
