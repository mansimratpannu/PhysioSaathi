package com.physiosaathi.ui.navigation

import com.physiosaathi.engine.Side

/** The name ("route") of every screen. Navigation uses these strings. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val PLAN = "plan"
    const val EXERCISE_PICKER = "exercise_picker"
    const val MEDICINES = "medicines"
    const val HISTORY = "history"
    const val REPORT = "report"
    const val SETTINGS = "settings"

    // The session screen receives which exercise to do, on which side, and how many reps.
    const val ARG_EXERCISE = "exerciseId"
    const val ARG_SIDE = "side"
    const val ARG_REPS = "reps"
    const val ARG_PLAN_ITEM = "planItemId"
    const val SESSION = "session/{$ARG_EXERCISE}?$ARG_SIDE={$ARG_SIDE}&$ARG_REPS={$ARG_REPS}&$ARG_PLAN_ITEM={$ARG_PLAN_ITEM}"

    /** Builds the route to start a session, e.g. "session/mini_squat?side=EITHER&reps=10&planItemId=0". */
    fun session(exerciseId: String, side: Side, reps: Int, planItemId: Long = 0L) =
        "session/$exerciseId?$ARG_SIDE=${side.name}&$ARG_REPS=$reps&$ARG_PLAN_ITEM=$planItemId"
}
