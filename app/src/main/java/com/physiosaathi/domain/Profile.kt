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

/** Weight for height, as the WHO bands. A rough guide only, and wrong for a muscular build. */
enum class BmiBand { UNDERWEIGHT, HEALTHY, OVERWEIGHT, HIGH }

/**
 * What the patient told us about themselves. Everything is optional: the advisor says less
 * when it knows less, rather than guessing.
 *
 * Heights and weights are the ones a patient can actually read off a clinic card:
 * centimetres and kilograms.
 */
data class PatientProfile(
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
            value < 18.5f -> BmiBand.UNDERWEIGHT
            value < 25f -> BmiBand.HEALTHY
            value < 30f -> BmiBand.OVERWEIGHT
            else -> BmiBand.HIGH
        }
    }

    /** True once the patient has told us enough for the advice to mean anything. */
    val isAnswered: Boolean = affectedAreas.isNotEmpty() || bmi != null || ageYears != null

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

        /** Where the balance warnings start. Chosen for caution, not from a study. */
        const val OLDER_ADULT_AGE = 65
    }
}
