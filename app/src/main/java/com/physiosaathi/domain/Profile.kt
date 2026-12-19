package com.physiosaathi.domain

import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side

/*
 * ┌──────────────────────────────────────────────────────────────────────────────┐
 * │  THE ADVISOR IS A SUGGESTION AID, NOT A PRESCRIPTION.                        │
 * │  Every rule in Recommender.kt was written by students from general           │
 * │  physiotherapy teaching and MUST be reviewed by a physiotherapist before     │
 * │  real use. The plan a doctor writes always wins.                             │
 * └──────────────────────────────────────────────────────────────────────────────┘
 *
 * This file holds only the ANSWERS the patient gives. The rules that read them
 * live in Recommender.kt, so a physiotherapist can be shown one short file.
 */

/**
 * Why this person opened the app at all.
 *
 * The app began as a rehabilitation tool and assumed everyone using it was recovering from
 * something. They are not: somebody may be here to lose weight or simply to stay active, and
 * asking them which knee hurts is both useless and faintly alarming. The goal is the FIRST
 * thing onboarding asks, and it decides three separate things:
 *
 *  - which questions onboarding goes on to ask (see [asksAboutInjury]),
 *  - which permissions are worth asking for up front (see [needsCamera]),
 *  - how the advisor orders the exercises (see Recommender.kt).
 *
 * The safety rules do NOT bend to it. Somebody who says they are here to lose weight is still
 * warned off standing on one leg if they told us they feel unsteady.
 */
enum class Goal {
    /** Recovering from an injury or an operation. The app's original purpose. */
    RECOVER,

    /** Losing weight. Wants movement that burns something, and the walk screen most of all. */
    LOSE_WEIGHT,

    /** Building strength and fitness. Wants the harder exercises, not the gentle ones. */
    GET_STRONGER,

    /** Staying active and healthy, with nothing in particular wrong. */
    STAY_HEALTHY,

    /** Living with a long-term condition: diabetes, blood pressure, arthritis. */
    MANAGE_CONDITION,
    ;

    /**
     * Whether to ask which part of the body is being treated, how much it hurts, and how
     * recent the injury is. Only the first goal has an injury to ask about; for the rest those
     * questions have no answer and asking them wastes the one screen people actually read.
     */
    val asksAboutInjury: Boolean get() = this == RECOVER

    /**
     * Whether to ask how steadily the person can stand. Worth asking of anyone whose balance
     * may be affected; the others are assumed to stand freely until they say otherwise in
     * Settings.
     */
    val asksAboutStanding: Boolean get() = this == RECOVER || this == MANAGE_CONDITION

    /**
     * Whether to show how far the joint moves.
     *
     * The range-of-motion chart is the one that answers "is my knee getting better", and for
     * somebody recovering it is the most important thing in the app. For somebody who came to
     * lose weight or stay active it is noise at best: their knee bends as far as it always
     * did, the line will wander a few degrees with how they happened to stand that day, and
     * being shown a medical-looking chart of it invites a worry there is no reason to have.
     *
     * MANAGE_CONDITION is included because arthritis and similar conditions are exactly about
     * what a joint will still do, which is the same question a recovering patient is asking.
     */
    val showsJointRange: Boolean get() = this == RECOVER || this == MANAGE_CONDITION

    /**
     * Whether the camera permission is worth asking for during onboarding.
     *
     * The camera watches form during a guided exercise. Somebody here to lose weight will
     * mostly use the walk screen, which needs no camera at all, so they are not asked until
     * they first open a session -- a permission prompt for a feature you have not met yet is
     * usually refused, and a refusal is harder to undo than a question deferred.
     */
    val needsCamera: Boolean get() = this == RECOVER || this == GET_STRONGER

    /** Step counting is useful whatever brought someone here. */
    val needsActivity: Boolean get() = true

    /** Everyone can be reminded; the reminder itself is still opt-in. */
    val needsNotifications: Boolean get() = true
}

/** How much it hurts when the patient is just sitting still. Matches SessionEntity.painLevel. */
enum class PainAtRest { NONE, SOME, BAD }

/** How long ago the injury or the operation was. Decides gentle movement versus strengthening. */
enum class RecoveryStage {
    /** Unknown, or a long-standing problem with no recent injury. */
    UNKNOWN,

    /** The first two weeks after an injury or an operation. */
    FRESH,

    /** Two to six weeks. */
    HEALING,

    /** More than six weeks, or an old problem. */
    SETTLED,
}

/** What the patient can do safely today. The single most important gate on standing exercises. */
enum class Mobility {
    /** Cannot stand yet: bed or chair only. */
    SITTING_ONLY,

    /** Can stand while holding a chair, a wall or a frame. */
    STANDS_WITH_SUPPORT,

    /** Can stand and walk without holding anything. */
    STANDS_FREELY,
}

/**
 * Weight for height, in bands. A rough guide only, and wrong for a muscular build.
 *
 * These use the WHO's Asian cut-offs (23 and 27.5), not the familiar 25 and 30. The usual
 * figures come from studies of mostly European populations, and South Asians carry more
 * body fat and more risk of diabetes and heart disease at the same height and weight. This
 * app is built for Punjab; using the European numbers here would tell a large share of its
 * patients they were in the clear when the guidance written for them says otherwise.
 *
 * The band is shown with the number that produced it and the standard it came from, because
 * a verdict a patient cannot check is one they can only accept or resent.
 */
enum class BmiBand { UNDERWEIGHT, HEALTHY, OVERWEIGHT, HIGH }

/**
 * What the patient told us about themselves. Everything is optional: the advisor says less
 * when it knows less, rather than guessing.
 *
 * Heights and weights are the ones a patient can actually read off a clinic card:
 * centimetres and kilograms.
 */
data class PatientProfile(
    /** Why they are here. Null only for someone who onboarded before this question existed. */
    val goal: Goal? = null,
    val ageYears: Int? = null,
    val heightCm: Int? = null,
    val weightKg: Float? = null,
    val affectedAreas: Set<BodyPart> = emptySet(),
    /** Which side the doctor is treating. EITHER = both, or it does not matter. */
    val affectedSide: Side = Side.EITHER,
    val painAtRest: PainAtRest = PainAtRest.NONE,
    val stage: RecoveryStage = RecoveryStage.UNKNOWN,
    val mobility: Mobility = Mobility.STANDS_FREELY,
    /** Feels dizzy or unsteady on the feet. Rules out standing on one leg. */
    val unsteady: Boolean = false,
) {
    /** Body mass index, or null if either number is missing or outside what a person can be. */
    val bmi: Float? = run {
        val h = heightCm
        val w = weightKg
        if (h == null || w == null || h !in MIN_HEIGHT_CM..MAX_HEIGHT_CM || w < MIN_WEIGHT_KG || w > MAX_WEIGHT_KG) {
            null
        } else {
            val metres = h / 100f
            w / (metres * metres)
        }
    }

    val bmiBand: BmiBand? = bmi?.let { value ->
        when {
            value < UNDERWEIGHT_BELOW -> BmiBand.UNDERWEIGHT
            value < OVERWEIGHT_FROM -> BmiBand.HEALTHY
            value < HIGH_FROM -> BmiBand.OVERWEIGHT
            else -> BmiBand.HIGH
        }
    }

    /**
     * True once we know enough for the advice to mean anything.
     *
     * The goal alone counts. Before it existed this needed an affected body part, an age or
     * both height and weight, so somebody who answered nothing was shown an empty advisor
     * screen with no explanation -- which is exactly what happened to the first person who
     * tried it.
     */
    val isAnswered: Boolean = goal != null || affectedAreas.isNotEmpty() || bmi != null || ageYears != null

    /** Extra weight presses hardest on the joints that carry it. */
    val carriesExtraWeight: Boolean = bmiBand == BmiBand.OVERWEIGHT || bmiBand == BmiBand.HIGH

    /** Older patients fall more easily, so anything done on one leg needs a warning. */
    val olderAdult: Boolean = (ageYears ?: 0) >= OLDER_ADULT_AGE

    fun affects(part: BodyPart): Boolean = part in affectedAreas

    companion object {
        /** Ranges a human body can be in. Outside them the figure is a typing slip, not a patient. */
        const val MIN_HEIGHT_CM = 60
        const val MAX_HEIGHT_CM = 250
        const val MIN_WEIGHT_KG = 15f
        const val MAX_WEIGHT_KG = 300f
        const val MIN_AGE = 1
        const val MAX_AGE = 120

        /**
         * The WHO's Asian BMI cut-offs. See [BmiBand] for why these and not 25 and 30.
         *
         * A physiotherapist should confirm these alongside the joint-angle thresholds; the
         * app shows which standard it used so a clinician can disagree with it in the open.
         */
        const val UNDERWEIGHT_BELOW = 18.5f
        const val OVERWEIGHT_FROM = 23f
        const val HIGH_FROM = 27.5f

        /** Where the balance warnings start. Chosen for caution, not from a study. */
        const val OLDER_ADULT_AGE = 65
    }
}
