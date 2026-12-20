package com.physiosaathi.engine

import androidx.annotation.StringRes
import com.physiosaathi.R

// ┌──────────────────────────────────────────────────────────────────────────────┐
// │  THRESHOLDS MUST BE REVIEWED BY A PHYSIOTHERAPIST BEFORE REAL USE.            │
// │  Every angle below is a PLACEHOLDER chosen by students for testing only.     │
// └──────────────────────────────────────────────────────────────────────────────┘

/** Where the phone should be placed for an exercise. */
enum class CameraView { SIDE, FRONT }

/** The part of the body an exercise is for. Used to match it to what the doctor is treating. */
enum class BodyPart { KNEE, ANKLE, HIP, SHOULDER, NECK }

/**
 * The position the written steps ask for. Taken from the step text itself, not invented:
 * if the steps say "stand", the exercise is STANDING here, even where a physiotherapist
 * might also teach a seated version.
 */
enum class Posture {
    /** Can be done in bed. */
    LYING_OR_SEATED,

    /** Needs a chair, but no standing. */
    SEATED,

    /** The steps offer both. */
    SEATED_OR_STANDING,

    /** Must be upright on the feet. */
    STANDING,

    /** Starts seated and rises: needs a chair AND the ability to stand. */
    SEATED_TO_STANDING,
    ;

    /** True when the patient has to get onto their feet at some point. */
    val needsStanding: Boolean get() = this == STANDING || this == SEATED_TO_STANDING
}

/** How hard an exercise asks the healing tissue to work. */
enum class Effort {
    /** Moving the joint through its range, with no load worth speaking of. */
    GENTLE_RANGE,

    /** Working a muscle against gravity or body weight. */
    STRENGTHENING,
}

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
 * @param whyRes one or two plain sentences on what this exercise helps with. General
 *   information, never a claim about any one person: the app does not prescribe, and the
 *   text is written to survive a physiotherapist reading it over a patient's shoulder.
 * @param oneSided true if the doctor prescribes it for one side, so the plan asks "left or right?".
 * @param bodyPart what the exercise is for. Read by the advisor (see domain/Recommender.kt).
 * @param posture the position the written steps ask for.
 * @param carriesBodyWeight true when the patient's own weight goes through the healing joint.
 * @param needsSteadyFooting true when the body is balanced on one leg or up on the toes.
 * @param effort gentle movement, or working a muscle.
 * @param everydayMovement true when the exercise IS a daily task (standing up from a chair),
 *   which makes it worth more to an older patient than any amount of isolated strengthening.
 */
data class ExerciseDefinition(
    val id: String,
    @StringRes val nameRes: Int,
    @StringRes val instructionRes: Int,
    @StringRes val whyRes: Int,
    val side: Side,
    val oneSided: Boolean,
    val cameraView: CameraView,
    val primaryAngle: Joint,
    val direction: RepDirection,
    val restAngle: Float,
    val targetAngle: Float,
    val formChecks: List<FormCheck>,
    val bodyPart: BodyPart,
    val posture: Posture,
    val carriesBodyWeight: Boolean,
    val needsSteadyFooting: Boolean,
    val effort: Effort,
    val everydayMovement: Boolean = false,
)

object Exercises {

    /** 1. Mini squat (knee). Phone at the side. Rep: knee bends below 140°, then straightens above 160°. */
    val MINI_SQUAT = ExerciseDefinition(
        id = "mini_squat",
        nameRes = R.string.ex_mini_squat,
        instructionRes = R.string.ex_mini_squat_steps,
        whyRes = R.string.ex_mini_squat_why,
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
        // "Stand with your feet hip-width apart. Hold a chair or wall if you need to."
        bodyPart = BodyPart.KNEE,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = false,   // the steps allow holding a chair or the wall
        effort = Effort.STRENGTHENING,
    )

    /** 2. Seated knee extension (knee). Phone at the side. Rep: knee straightens above 155°, then bends back below 100°. */
    val SEATED_KNEE_EXTENSION = ExerciseDefinition(
        id = "seated_knee_extension",
        nameRes = R.string.ex_seated_knee_extension,
        instructionRes = R.string.ex_seated_knee_extension_steps,
        whyRes = R.string.ex_seated_knee_extension_why,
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
        // "Sit on a firm chair with your back straight."
        bodyPart = BodyPart.KNEE,
        posture = Posture.SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
    )

    /** 3. Standing shoulder abduction (arm raised sideways). Phone in front. Rep: arm rises above 80°, then lowers below 30°. */
    val SHOULDER_ABDUCTION = ExerciseDefinition(
        id = "shoulder_abduction",
        nameRes = R.string.ex_shoulder_abduction,
        instructionRes = R.string.ex_shoulder_abduction_steps,
        whyRes = R.string.ex_shoulder_abduction_why,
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
        // "Stand straight with your arms by your sides."
        bodyPart = BodyPart.SHOULDER,
        posture = Posture.STANDING,
        carriesBodyWeight = false,    // the legs carry the weight; the shoulder carries an arm
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
    )

    /** 4. Standing hip abduction (leg raised sideways). Phone in front. Rep: leg rises above 25°, then lowers below 10°. */
    val HIP_ABDUCTION = ExerciseDefinition(
        id = "hip_abduction",
        nameRes = R.string.ex_hip_abduction,
        instructionRes = R.string.ex_hip_abduction_steps,
        whyRes = R.string.ex_hip_abduction_why,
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
        // "Stand straight and hold a chair for balance." One leg leaves the floor.
        bodyPart = BodyPart.HIP,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.STRENGTHENING,
    )

    /** 5. Heel slide (knee bend while sitting or lying). Phone at the side. Rep: knee bends below 115°, then straightens above 165°. */
    val HEEL_SLIDE = ExerciseDefinition(
        id = "heel_slide",
        nameRes = R.string.ex_heel_slide,
        instructionRes = R.string.ex_heel_slide_steps,
        whyRes = R.string.ex_heel_slide_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.DECREASE,
        restAngle = 165f,     // leg straight out (placeholder)
        targetAngle = 115f,   // heel slid back towards the body (placeholder)
        formChecks = listOf(
            FormCheck("lean_back", Joint.TRUNK_LEAN, max = 30f, messageRes = R.string.warn_lean_back),
        ),
        // "Sit or lie down with the leg straight out in front of you."
        bodyPart = BodyPart.KNEE,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.GENTLE_RANGE,
    )

    /**
     * 6. Sit to stand (chair rise). Phone at the side. Rep: knee straightens above 160°, then bends below 110°.
     *
     * This is the movement patients actually lose after a hip or knee injury, and the one a
     * physiotherapist times to see whether someone can live on their own again.
     */
    val SIT_TO_STAND = ExerciseDefinition(
        id = "sit_to_stand",
        nameRes = R.string.ex_sit_to_stand,
        instructionRes = R.string.ex_sit_to_stand_steps,
        whyRes = R.string.ex_sit_to_stand_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.INCREASE,
        restAngle = 110f,     // sitting on the chair (placeholder)
        targetAngle = 160f,   // standing up straight (placeholder)
        formChecks = listOf(
            // Leaning forward to rise is normal; folding right over is not.
            FormCheck("lean_forward", Joint.TRUNK_LEAN, max = 50f, messageRes = R.string.warn_lean_forward),
        ),
        // "Sit on a firm chair... stand up slowly. Use the chair arms if you need to."
        bodyPart = BodyPart.KNEE,
        posture = Posture.SEATED_TO_STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        everydayMovement = true,
    )

    /** 7. Ankle pumps (toes pulled up). Phone at the side. Rep: ankle angle falls below 85°, then back above 100°. */
    val ANKLE_PUMP = ExerciseDefinition(
        id = "ankle_pump",
        nameRes = R.string.ex_ankle_pump,
        instructionRes = R.string.ex_ankle_pump_steps,
        whyRes = R.string.ex_ankle_pump_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.ANKLE_FLEX,
        direction = RepDirection.DECREASE,
        restAngle = 100f,     // foot relaxed (placeholder)
        targetAngle = 85f,    // toes pulled up towards the shin (placeholder)
        formChecks = listOf(
            FormCheck("sit_straight", Joint.TRUNK_LEAN, max = 40f, messageRes = R.string.warn_sit_straight),
        ),
        // "Sit or lie down with the leg supported and the foot free."
        bodyPart = BodyPart.ANKLE,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.GENTLE_RANGE,
    )

    /** 8. Heel raise / calf raise. Phone at the side. Rep: ankle angle rises above 130°, then back below 105°. */
    val CALF_RAISE = ExerciseDefinition(
        id = "calf_raise",
        nameRes = R.string.ex_calf_raise,
        instructionRes = R.string.ex_calf_raise_steps,
        whyRes = R.string.ex_calf_raise_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.ANKLE_FLEX,
        direction = RepDirection.INCREASE,
        restAngle = 105f,     // standing flat (placeholder)
        targetAngle = 130f,   // up on the toes (placeholder)
        formChecks = listOf(
            // Bending the knees lifts the heels without using the calf at all.
            FormCheck("straight_knee", Joint.KNEE, min = 150f, messageRes = R.string.warn_straight_knee),
            FormCheck("lean_forward", Joint.TRUNK_LEAN, max = 20f, messageRes = R.string.warn_lean_forward),
        ),
        // "Stand straight and hold a chair or the wall for balance." Then up on the toes.
        bodyPart = BodyPart.ANKLE,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.STRENGTHENING,
    )

    /** 9. Arm raise to the front (shoulder flexion). Phone at the side. Rep: arm rises above 80°, then lowers below 30°. */
    val SHOULDER_FLEXION = ExerciseDefinition(
        id = "shoulder_flexion",
        nameRes = R.string.ex_shoulder_flexion,
        instructionRes = R.string.ex_shoulder_flexion_steps,
        whyRes = R.string.ex_shoulder_flexion_why,
        side = Side.EITHER,
        oneSided = true,
        // Raising the arm FORWARDS is only visible from the side; from the front the arm would
        // come towards the camera and barely seem to move at all.
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.SHOULDER_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 30f,      // arm by the side (placeholder)
        targetAngle = 80f,    // about shoulder height (placeholder)
        formChecks = listOf(
            FormCheck("bend_elbow", Joint.ELBOW, min = 150f, messageRes = R.string.warn_bend_elbow),
            FormCheck("lean_back", Joint.TRUNK_LEAN, max = 15f, messageRes = R.string.warn_lean_back),
        ),
        // "Stand or sit straight with the arm by your side."
        bodyPart = BodyPart.SHOULDER,
        posture = Posture.SEATED_OR_STANDING,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
    )

    /** 10. Neck side bend (ear towards the shoulder). Phone in front. Rep: head tilts past 25°, then back below 8°. */
    val NECK_SIDE_BEND = ExerciseDefinition(
        id = "neck_side_bend",
        nameRes = R.string.ex_neck_side_bend,
        instructionRes = R.string.ex_neck_side_bend_steps,
        whyRes = R.string.ex_neck_side_bend_why,
        side = Side.EITHER,
        // The tilt is measured whichever way the head goes, so one rep can be either side.
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.NECK_TILT,
        direction = RepDirection.INCREASE,
        restAngle = 8f,       // head straight above the shoulders (placeholder)
        targetAngle = 25f,    // ear leaning towards the shoulder (placeholder)
        formChecks = listOf(
            FormCheck("body_still", Joint.TRUNK_LEAN, max = 15f, messageRes = R.string.warn_body_still),
        ),
        // "Sit or stand straight with your shoulders relaxed."
        bodyPart = BodyPart.NECK,
        posture = Posture.SEATED_OR_STANDING,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.GENTLE_RANGE,
    )

    /**
     * 11. Straight leg raise, lying on the back. Phone at the side. Rep: the straight
     * leg lifts away from the bed past 30 degrees from the trunk, then lowers below 12.
     * The hip angle is the same measurement as hip abduction -- leg against trunk --
     * which lying down reads as lifting forwards instead of sideways.
     */
    val STRAIGHT_LEG_RAISE = ExerciseDefinition(
        id = "straight_leg_raise",
        nameRes = R.string.ex_straight_leg_raise,
        instructionRes = R.string.ex_straight_leg_raise_steps,
        whyRes = R.string.ex_straight_leg_raise_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.HIP_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 12f,      // leg flat on the bed (placeholder)
        targetAngle = 30f,    // leg lifted, knee straight (placeholder)
        formChecks = listOf(
            // A bent knee turns this into a different, easier exercise.
            FormCheck("straight_knee", Joint.KNEE, min = 150f, messageRes = R.string.warn_straight_knee),
        ),
        // "Lie on your back with one knee bent and that foot flat."
        bodyPart = BodyPart.HIP,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
    )

    /**
     * 12. Knee bend lying face down. Phone at the side. Rep: the knee bends below
     * 105 degrees, then straightens above 160.
     */
    val PRONE_KNEE_BEND = ExerciseDefinition(
        id = "prone_knee_bend",
        nameRes = R.string.ex_prone_knee_bend,
        instructionRes = R.string.ex_prone_knee_bend_steps,
        whyRes = R.string.ex_prone_knee_bend_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.DECREASE,
        restAngle = 160f,     // leg straight on the bed (placeholder)
        targetAngle = 105f,   // heel lifted towards the body (placeholder)
        formChecks = emptyList(),
        // "Lie face down with a small pillow under your hips if that is comfortable."
        bodyPart = BodyPart.KNEE,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.GENTLE_RANGE,
    )

    /**
     * The built-in list shown in plan setup, grouped by body part so the patient can find
     * the exercise the doctor wrote down: knee, ankle, shoulder, hip, neck.
     */
    val ALL = listOf(
        MINI_SQUAT, SEATED_KNEE_EXTENSION, HEEL_SLIDE, SIT_TO_STAND, PRONE_KNEE_BEND,
        ANKLE_PUMP, CALF_RAISE,
        SHOULDER_ABDUCTION, SHOULDER_FLEXION,
        HIP_ABDUCTION, STRAIGHT_LEG_RAISE,
        NECK_SIDE_BEND,
    )

    fun byId(id: String): ExerciseDefinition? = ALL.firstOrNull { it.id == id }

    /** Finds the message for a saved warning id (used by history and the report). */
    fun warningMessageRes(warningId: String): Int? =
        ALL.flatMap { it.formChecks }.firstOrNull { it.id == warningId }?.messageRes
}
