package com.physiosaathi.engine

import androidx.annotation.StringRes
import com.physiosaathi.R

// ┌──────────────────────────────────────────────────────────────────────────────┐
// │  THRESHOLDS MUST BE REVIEWED BY A PHYSIOTHERAPIST BEFORE REAL USE.            │
// │  Every angle below is a PLACEHOLDER chosen by students for testing only.     │
// └──────────────────────────────────────────────────────────────────────────────┘

/** Where the phone should be placed for an exercise. */
enum class CameraView { SIDE, FRONT }

/**
 * A form rule checked during each rep. It "fails" when the measured value is
 * below [min] or above [max]. If the needed landmarks are not visible the rule is skipped.
 *
 * @param id stable name saved in the database (never change it; resource ids change between builds).
 */
data class FormCheck(
    val id: String,
    val joint: Joint,
    val min: Float? = null,
    val max: Float? = null,
    @StringRes val messageRes: Int,
) {
    fun fails(value: Float): Boolean = (min != null && value < min) || (max != null && value > max)
}

/**
 * One exercise, described as DATA. The engine needs no special code per exercise:
 * to add a new exercise, add a new entry to [Exercises.ALL] (and its strings).
 *
 * A rep = the [primaryAngle] moves from [restAngle] to [targetAngle] and back to [restAngle].
 *
 * @param side EITHER = any side / both legs; the engine uses the side the camera sees best.
 * @param oneSided true if the doctor prescribes it for one side, so the plan asks "left or right?".
 */
data class ExerciseDefinition(
    val id: String,
    @StringRes val nameRes: Int,
    @StringRes val instructionRes: Int,
    val side: Side,
    val oneSided: Boolean,
    val cameraView: CameraView,
    val primaryAngle: Joint,
    val direction: RepDirection,
    val restAngle: Float,
    val targetAngle: Float,
    val formChecks: List<FormCheck>,
)

object Exercises {

    /** 1. Mini squat (knee). Phone at the side. Rep: knee bends below 140°, then straightens above 160°. */
    val MINI_SQUAT = ExerciseDefinition(
        id = "mini_squat",
        nameRes = R.string.ex_mini_squat,
        instructionRes = R.string.ex_mini_squat_steps,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.DECREASE,
        restAngle = 160f,     // standing (placeholder)
        targetAngle = 140f,   // small bend counts as a rep (placeholder)
        formChecks = listOf(
            FormCheck("lean_forward", Joint.TRUNK_LEAN, max = 45f, messageRes = R.string.warn_lean_forward),
            FormCheck("knee_forward", Joint.KNEE_PAST_TOES, max = 15f, messageRes = R.string.warn_knee_forward),
        ),
    )

    /** 2. Seated knee extension (knee). Phone at the side. Rep: knee straightens above 155°, then bends back below 100°. */
    val SEATED_KNEE_EXTENSION = ExerciseDefinition(
        id = "seated_knee_extension",
        nameRes = R.string.ex_seated_knee_extension,
        instructionRes = R.string.ex_seated_knee_extension_steps,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.INCREASE,
        restAngle = 100f,     // sitting, foot down (placeholder)
        targetAngle = 155f,   // leg nearly straight (placeholder)
        formChecks = listOf(
            FormCheck("lean_back", Joint.TRUNK_LEAN, max = 30f, messageRes = R.string.warn_lean_back),
        ),
    )

    /** 3. Standing shoulder abduction (arm raised sideways). Phone in front. Rep: arm rises above 80°, then lowers below 30°. */
    val SHOULDER_ABDUCTION = ExerciseDefinition(
        id = "shoulder_abduction",
        nameRes = R.string.ex_shoulder_abduction,
        instructionRes = R.string.ex_shoulder_abduction_steps,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.SHOULDER_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 30f,      // arm by the side (placeholder)
        targetAngle = 80f,    // about shoulder height (placeholder)
        formChecks = listOf(
            FormCheck("bend_elbow", Joint.ELBOW, min = 150f, messageRes = R.string.warn_bend_elbow),
            FormCheck("lean_sideways", Joint.TRUNK_LEAN, max = 15f, messageRes = R.string.warn_lean_sideways),
        ),
    )

    /** 4. Standing hip abduction (leg raised sideways). Phone in front. Rep: leg rises above 25°, then lowers below 10°. */
    val HIP_ABDUCTION = ExerciseDefinition(
        id = "hip_abduction",
        nameRes = R.string.ex_hip_abduction,
        instructionRes = R.string.ex_hip_abduction_steps,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.HIP_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 10f,      // leg under the body (placeholder)
        targetAngle = 25f,    // leg lifted sideways (placeholder)
        formChecks = listOf(
            FormCheck("lean_sideways", Joint.TRUNK_LEAN, max = 15f, messageRes = R.string.warn_lean_sideways),
        ),
    )

    /** The built-in list shown in plan setup. */
    val ALL = listOf(MINI_SQUAT, SEATED_KNEE_EXTENSION, SHOULDER_ABDUCTION, HIP_ABDUCTION)

    fun byId(id: String): ExerciseDefinition? = ALL.firstOrNull { it.id == id }

    /** Finds the message for a saved warning id (used by history and the report). */
    fun warningMessageRes(warningId: String): Int? =
        ALL.flatMap { it.formChecks }.firstOrNull { it.id == warningId }?.messageRes
}
