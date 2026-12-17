package com.physiosaathi.domain

/**
 * A daily step count to aim at, worked out from what the patient told us about themselves.
 *
 * Why a recommendation at all: the step counter was running all day anyway, and a number with no
 * target beside it is a number nobody acts on. "4,000" means something; "you walked 3,812" does
 * not.
 *
 * Why these numbers are cautious. The 10,000-step figure everybody quotes came out of a 1960s
 * Japanese pedometer advertisement, not a study, and the research that does exist finds most of
 * the benefit arrives well before it -- and arrives at lower counts still for older people. For
 * somebody recovering from a knee injury, a goal they miss every single day is worse than no goal
 * at all, because missing it daily is its own discouragement. So these start low and the patient
 * can raise them; the app would rather be beaten than resented.
 *
 * This is general information, not a prescription, and the screen says so. A physiotherapist
 * should review these figures along with the joint-angle thresholds.
 */
object StepGoalAdvice {

    /** Multiples of 500 read as goals; 3,847 reads as a measurement. */
    private const val ROUNDING = 500

    const val LOWEST = 1_000
    const val HIGHEST = 8_000

    /**
     * The recommended daily step goal.
     *
     * Starts from what the goal implies, then takes away for anything that makes walking harder.
     * Deliberately subtractive: every reason to lower it is a fact the patient gave us, whereas
     * raising a goal on a hunch is how a target becomes a reproach.
     */
    fun recommend(profile: PatientProfile): Int {
        // Somebody who cannot stand unaided is not walking to a step goal, and showing them one
        // is the app failing to listen to an answer it asked for.
        if (profile.mobility == Mobility.SITTING_ONLY) return 0

        var steps = when (profile.goal) {
            Goal.LOSE_WEIGHT -> 6_000
            Goal.STAY_HEALTHY -> 5_000
            Goal.GET_STRONGER -> 4_500
            Goal.MANAGE_CONDITION -> 3_500
            Goal.RECOVER -> 2_500
            null -> 3_000
        }

        if (profile.mobility == Mobility.STANDS_WITH_SUPPORT) steps = (steps * 0.6).toInt()
        if (profile.unsteady) steps = (steps * 0.8).toInt()

        when (profile.painAtRest) {
            PainAtRest.BAD -> steps = (steps * 0.5).toInt()
            PainAtRest.SOME -> steps = (steps * 0.75).toInt()
            PainAtRest.NONE -> Unit
        }

        // A fresh injury is the wrong week to add a walking target to.
        if (profile.stage == RecoveryStage.FRESH) steps = (steps * 0.6).toInt()

        profile.ageYears?.let { age ->
            if (age >= 75) steps = (steps * 0.6).toInt()
            else if (age >= 65) steps = (steps * 0.75).toInt()
            else if (age >= 55) steps = (steps * 0.9).toInt()
        }

        val rounded = (steps / ROUNDING) * ROUNDING
        return rounded.coerceIn(LOWEST, HIGHEST)
    }

    /** Why the number came out as it did, so the patient can disagree with the reasoning. */
    fun reasons(profile: PatientProfile): List<StepGoalReason> = buildList {
        if (profile.mobility == Mobility.SITTING_ONLY) {
            add(StepGoalReason.SITTING_ONLY)
            return@buildList
        }
        if (profile.mobility == Mobility.STANDS_WITH_SUPPORT) add(StepGoalReason.NEEDS_SUPPORT)
        if (profile.unsteady) add(StepGoalReason.UNSTEADY)
        if (profile.painAtRest != PainAtRest.NONE) add(StepGoalReason.PAIN)
        if (profile.stage == RecoveryStage.FRESH) add(StepGoalReason.FRESH_INJURY)
        profile.ageYears?.let { if (it >= 55) add(StepGoalReason.AGE) }
        if (isEmpty()) add(StepGoalReason.NOTHING_IN_THE_WAY)
    }
}

enum class StepGoalReason { SITTING_ONLY, NEEDS_SUPPORT, UNSTEADY, PAIN, FRESH_INJURY, AGE, NOTHING_IN_THE_WAY }
