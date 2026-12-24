package com.physiosaathi.engine

import androidx.annotation.StringRes
import com.physiosaathi.R

// ┌──────────────────────────────────────────────────────────────────────────────┐
// │  THRESHOLDS MUST BE REVIEWED BY A PHYSIOTHERAPIST BEFORE REAL USE.            │
// │  Every angle below is a PLACEHOLDER chosen by students for testing only,     │
// │  except four rest angles marked "measured": those fit what the camera reads. │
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

    /** Working a muscle against gravity or body weight. Moderate activity. */
    STRENGTHENING,

    /**
     * High activity / advanced, for a patient whose doctor judges them ready for it.
     */
    HIGH_ACTIVITY,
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
 * Another part of the body that has to move along with the main one, for an exercise that is
 * several movements at once. A repetition then needs all of them at the target together, and
 * all of them back at rest.
 *
 * @param otherSide measure it on the opposite side of the body from the main angle.
 * @param messageRes what to do, shown while the other parts are there and this one is not.
 */
data class AlsoMoves(
    val joint: Joint,
    val restAngle: Float,
    val targetAngle: Float,
    @StringRes val messageRes: Int,
    val otherSide: Boolean = false,
) {
    fun progress(value: Float): Float = (value - restAngle) / (targetAngle - restAngle)

    fun sideFor(main: BodySide): BodySide = when {
        !otherSide -> main
        main == BodySide.LEFT -> BodySide.RIGHT
        else -> BodySide.LEFT
    }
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
 * @param bodyPart what the exercise is for.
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
    /**
     * False when the camera cannot honestly count this movement. The session is then
     * tap-counted and says so, and the thresholds only drive the demo figure. True of nothing
     * the doctor can still choose, only of [Exercises.RETIRED].
     */
    val cameraCounted: Boolean = true,
    /**
     * Set when the exercise is a position to keep, not a movement to repeat. One hold is then
     * one repetition, and [HoldEngine] watches it instead of [ExerciseEngine].
     */
    val hold: HoldPose? = null,
    /** Verified YouTube demonstration video id (see README table). Empty = none. */
    val youtubeId: String = "",
    /**
     * Where the demo figure rests. Differs from [restAngle] where a rep is counted before the
     * body is fully back: the figure must still show the patient the whole movement.
     */
    val demoRestAngle: Float = restAngle,
    /**
     * Set when a repetition is measured from the patient's own resting angle. [restAngle] and
     * [targetAngle] then only pose the demo figure and mark the target on the progress chart.
     */
    val ownRest: OwnRest? = null,
    /** The other parts that have to move for a repetition to count. Usually none. */
    val together: List<AlsoMoves> = emptyList(),
) {
    val youtubeUrl: String? get() = youtubeId.takeIf { it.isNotBlank() }
        ?.let { "https://www.youtube.com/watch?v=$it" }
}

/** The same exercise with the hold time a doctor chose. Unchanged when it is not a hold, or none was. */
fun ExerciseDefinition.heldFor(seconds: Int?): ExerciseDefinition =
    if (hold == null || seconds == null) this else copy(hold = hold.copy(seconds = seconds))

object Exercises {

    /** How long a hold lasts unless the doctor says otherwise: about a slow count of ten. */
    private const val HOLD_SECONDS = 10

    /** 1. Mini squat (knee). Phone at the side. Rep: knee bends below 140°, then straightens above 155°. */
    val MINI_SQUAT = ExerciseDefinition(
        id = "mini_squat",
        youtubeId = "T7IvhaF7PY0",
        nameRes = R.string.ex_mini_squat,
        instructionRes = R.string.ex_mini_squat_steps,
        whyRes = R.string.ex_mini_squat_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.DECREASE,
        restAngle = 155f,     // measured on REHAB24-6 (README, section 5)
        demoRestAngle = 160f,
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
        youtubeId = "sqX_lHP7LPY",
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
        youtubeId = "lMZ_vBphuQY",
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
        youtubeId = "WL1ACydgTAI",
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
        youtubeId = "A7fcobCVppc",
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
        youtubeId = "2rVOvOU_vmE",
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
        youtubeId = "KxfFzSOAT7g",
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

    /** 8. Heel raise / calf raise. Phone at the side. Rep: ankle opens 15° past the patient's own flat foot, then back to within 7° of it. */
    val CALF_RAISE = ExerciseDefinition(
        id = "calf_raise",
        youtubeId = "lEjF5bFo4bs",
        nameRes = R.string.ex_calf_raise,
        instructionRes = R.string.ex_calf_raise_steps,
        whyRes = R.string.ex_calf_raise_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.ANKLE_FLEX,
        direction = RepDirection.INCREASE,
        restAngle = 105f,     // for the demo figure and the chart only, see ownRest
        targetAngle = 130f,
        ownRest = OwnRest(reach = 15f, back = 7f),   // placeholder, physio validation needed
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
        youtubeId = "G8QEyFs2iwU",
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
        youtubeId = "l2h5exI133Y",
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
        youtubeId = "385OLFbpe6I",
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
        youtubeId = "vNKOHnIGM_g",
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

    /** Step-ups. Camera-counted; thresholds are PLACEHOLDERS. */
    val STEP_UP = ExerciseDefinition(
        id = "step_up",
        youtubeId = "wfhXnLILqdk",
        nameRes = R.string.ex_step_up,
        instructionRes = R.string.ex_step_up_steps,
        whyRes = R.string.ex_step_up_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.INCREASE,
        restAngle = 115f,      // placeholder, physio validation needed
        targetAngle = 160f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.KNEE,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = true,
    )

    /** Wall push-ups. Camera-counted; thresholds are PLACEHOLDERS. */
    val WALL_PUSH_UP = ExerciseDefinition(
        id = "wall_push_up",
        youtubeId = "G_c3QztMZNQ",
        nameRes = R.string.ex_wall_push_up,
        instructionRes = R.string.ex_wall_push_up_steps,
        whyRes = R.string.ex_wall_push_up_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.ELBOW,
        direction = RepDirection.DECREASE,
        restAngle = 150f,      // measured on REHAB24-6 (README, section 5)
        demoRestAngle = 165f,
        targetAngle = 100f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.SHOULDER,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Marching (high knees). Camera-counted; thresholds are PLACEHOLDERS. */
    val MARCHING_HIGH_KNEES = ExerciseDefinition(
        id = "marching_high_knees",
        youtubeId = "mPHA3jR7d7g",
        nameRes = R.string.ex_marching_high_knees,
        instructionRes = R.string.ex_marching_high_knees_steps,
        whyRes = R.string.ex_marching_high_knees_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.KNEE_LIFT,
        direction = RepDirection.INCREASE,
        restAngle = 25f,      // one knee 1 cm higher already reads as about 13 (placeholder)
        demoRestAngle = 5f,   // the figure puts its foot right down
        targetAngle = 50f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = true,
    )

    /**
     * Glute bridge. Phone at the side. Rep: the hips rise until the thigh is nearly in line with
     * the trunk, then go back down. PLACEHOLDERS: with the feet flat and the knees at about 90
     * degrees, the hip rests near 135.
     */
    val GLUTE_BRIDGE = ExerciseDefinition(
        id = "glute_bridge",
        youtubeId = "tqp5XQPpTxY",
        nameRes = R.string.ex_glute_bridge,
        instructionRes = R.string.ex_glute_bridge_steps,
        whyRes = R.string.ex_glute_bridge_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.HIP_BEND,
        direction = RepDirection.INCREASE,
        restAngle = 145f,    // placeholder, physio validation needed
        demoRestAngle = 130f,
        targetAngle = 162f,  // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Tandem balance (heel to toe). A timed hold. Phone in front. */
    val TANDEM_BALANCE = ExerciseDefinition(
        id = "tandem_balance",
        youtubeId = "ra7tzlPxnsQ",
        nameRes = R.string.ex_tandem_balance,
        instructionRes = R.string.ex_tandem_balance_steps,
        whyRes = R.string.ex_tandem_balance_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.FEET_APART,
        direction = RepDirection.DECREASE,
        restAngle = 60f,      // only for the demo figure
        targetAngle = 25f,    // only for the demo figure
        formChecks = emptyList(),
        bodyPart = BodyPart.ANKLE,
        posture = Posture.STANDING,
        carriesBodyWeight = false,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        hold = HoldPose(
            seconds = HOLD_SECONDS,
            position = listOf(   // placeholders, physio validation needed
                FormCheck("feet_in_line", Joint.FEET_APART, max = 25f, messageRes = R.string.hold_feet_in_line),
                FormCheck("lean_sideways", Joint.TRUNK_LEAN, max = 20f, messageRes = R.string.warn_lean_sideways),
            ),
        ),
    )

    /** Heel-to-toe walk. Not offered any more, see [RETIRED]. Tap-counted. */
    val HEEL_TO_TOE_WALK = ExerciseDefinition(
        id = "heel_to_toe_walk",
        youtubeId = "rkf48wvb1_I",
        nameRes = R.string.ex_heel_to_toe_walk,
        instructionRes = R.string.ex_heel_to_toe_walk_steps,
        whyRes = R.string.ex_heel_to_toe_walk_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.TRUNK_LEAN,
        direction = RepDirection.INCREASE,
        restAngle = 2f,      // placeholder, physio validation needed
        targetAngle = 8f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.ANKLE,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = false,
    )

    /**
     * Resistance band row. Phone at the side. Rep: the elbows bend as they are pulled back, then
     * straighten. PLACEHOLDERS: the resting limit is the one measured for wall push-ups, where
     * the pose model read straight arms as slightly bent.
     */
    val RESISTANCE_BAND_ROW = ExerciseDefinition(
        id = "resistance_band_row",
        youtubeId = "3DzjYvsAU8Y",
        nameRes = R.string.ex_resistance_band_row,
        instructionRes = R.string.ex_resistance_band_row_steps,
        whyRes = R.string.ex_resistance_band_row_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.ELBOW,
        direction = RepDirection.DECREASE,
        restAngle = 150f,    // placeholder, physio validation needed
        demoRestAngle = 165f,
        targetAngle = 100f,  // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.SHOULDER,
        posture = Posture.SEATED_OR_STANDING,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Side-lying leg raise. Camera-counted; thresholds are PLACEHOLDERS. */
    val SIDE_LYING_LEG_RAISE = ExerciseDefinition(
        id = "side_lying_leg_raise",
        youtubeId = "pNismoYr1Fg",
        nameRes = R.string.ex_side_lying_leg_raise,
        instructionRes = R.string.ex_side_lying_leg_raise_steps,
        whyRes = R.string.ex_side_lying_leg_raise_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.HIP_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 8f,      // placeholder, physio validation needed
        targetAngle = 35f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Wall arm slides. Camera-counted; thresholds are PLACEHOLDERS. */
    val WALL_ARM_SLIDES = ExerciseDefinition(
        id = "wall_arm_slides",
        youtubeId = "Eaj_NG5_hIo",
        nameRes = R.string.ex_wall_arm_slides,
        instructionRes = R.string.ex_wall_arm_slides_steps,
        whyRes = R.string.ex_wall_arm_slides_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.SHOULDER_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 85f,      // measured on REHAB24-6 (README, section 5)
        demoRestAngle = 60f,
        targetAngle = 125f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.SHOULDER,
        posture = Posture.STANDING,
        carriesBodyWeight = false,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Standing knee lifts. Camera-counted; thresholds are PLACEHOLDERS. */
    val STANDING_KNEE_LIFTS = ExerciseDefinition(
        id = "standing_knee_lifts",
        youtubeId = "G_W-7ncqXMc",
        nameRes = R.string.ex_standing_knee_lifts,
        instructionRes = R.string.ex_standing_knee_lifts_steps,
        whyRes = R.string.ex_standing_knee_lifts_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.KNEE_LIFT,
        direction = RepDirection.INCREASE,
        restAngle = 25f,      // one knee 1 cm higher already reads as about 13 (placeholder)
        demoRestAngle = 5f,   // the figure puts its foot right down
        targetAngle = 40f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Single-leg balance. A timed hold. Phone in front. Either foot may be the one in the air. */
    val SINGLE_LEG_BALANCE = ExerciseDefinition(
        id = "single_leg_balance",
        youtubeId = "QVnqt2QqStE",
        nameRes = R.string.ex_single_leg_balance,
        instructionRes = R.string.ex_single_leg_balance_steps,
        whyRes = R.string.ex_single_leg_balance_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.FOOT_LIFT,
        direction = RepDirection.INCREASE,
        restAngle = 5f,      // only for the demo figure
        targetAngle = 15f,    // only for the demo figure
        formChecks = emptyList(),
        bodyPart = BodyPart.ANKLE,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        hold = HoldPose(
            seconds = HOLD_SECONDS,
            position = listOf(   // placeholders, physio validation needed
                FormCheck("foot_up", Joint.FOOT_LIFT, min = 15f, messageRes = R.string.hold_foot_up),
                FormCheck("lean_sideways", Joint.TRUNK_LEAN, max = 20f, messageRes = R.string.warn_lean_sideways),
            ),
        ),
    )

    /** Side stepping. Not offered any more, see [RETIRED]. Tap-counted. */
    val SIDE_STEPPING = ExerciseDefinition(
        id = "side_stepping",
        youtubeId = "LF7kgCsneYk",
        nameRes = R.string.ex_side_stepping,
        instructionRes = R.string.ex_side_stepping_steps,
        whyRes = R.string.ex_side_stepping_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.HIP_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 8f,      // placeholder, physio validation needed
        targetAngle = 30f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = false,
    )

    /** Mini lunge. Camera-counted; thresholds are PLACEHOLDERS. */
    val MINI_LUNGE = ExerciseDefinition(
        id = "mini_lunge",
        youtubeId = "JayYcUCH6gw",
        nameRes = R.string.ex_mini_lunge,
        instructionRes = R.string.ex_mini_lunge_steps,
        whyRes = R.string.ex_mini_lunge_why,
        side = Side.EITHER,
        oneSided = true,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.KNEE,
        direction = RepDirection.DECREASE,
        restAngle = 140f,      // measured on REHAB24-6 (README, section 5)
        demoRestAngle = 160f,
        targetAngle = 125f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.KNEE,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = true,
    )

    /** Chair dips (triceps). Camera-counted; thresholds are PLACEHOLDERS. */
    val CHAIR_DIPS = ExerciseDefinition(
        id = "chair_dips",
        youtubeId = "0326dy_-CzM",
        nameRes = R.string.ex_chair_dips,
        instructionRes = R.string.ex_chair_dips_steps,
        whyRes = R.string.ex_chair_dips_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.ELBOW,
        direction = RepDirection.DECREASE,
        restAngle = 165f,      // placeholder, physio validation needed
        targetAngle = 105f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.SHOULDER,
        posture = Posture.SEATED_TO_STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = false,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = true,
    )

    /** Standing hip hinge. Camera-counted; thresholds are PLACEHOLDERS. */
    val HIP_HINGE = ExerciseDefinition(
        id = "hip_hinge",
        youtubeId = "-zcBVX0kzSM",
        nameRes = R.string.ex_hip_hinge,
        instructionRes = R.string.ex_hip_hinge_steps,
        whyRes = R.string.ex_hip_hinge_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.TRUNK_LEAN,
        direction = RepDirection.INCREASE,
        restAngle = 8f,      // placeholder, physio validation needed
        targetAngle = 40f,    // placeholder, physio validation needed
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = false,
        effort = Effort.STRENGTHENING,
        cameraCounted = true,
    )

    /** Plank, on the toes or on the knees. A timed hold. Phone at the side. */
    val PLANK_HOLD = ExerciseDefinition(
        id = "plank_hold",
        youtubeId = "mwlp75MS6Rg",
        nameRes = R.string.ex_plank_hold,
        instructionRes = R.string.ex_plank_hold_steps,
        whyRes = R.string.ex_plank_hold_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.SIDE,
        primaryAngle = Joint.HIP_BEND,
        direction = RepDirection.INCREASE,
        restAngle = 140f,      // only for the demo figure
        targetAngle = 160f,    // only for the demo figure
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.LYING_OR_SEATED,
        carriesBodyWeight = true,
        needsSteadyFooting = false,
        effort = Effort.HIGH_ACTIVITY,
        hold = HoldPose(
            seconds = HOLD_SECONDS,
            position = listOf(   // placeholders, physio validation needed
                FormCheck("plank_level", Joint.SIDE_LEAN, min = 55f, messageRes = R.string.hold_plank_level),
                // Lying flat is level and straight too: only the elbows under the shoulders tell them apart.
                FormCheck("plank_arms", Joint.SHOULDER_ABDUCTION, min = 50f, max = 130f, messageRes = R.string.hold_plank_arms),
                FormCheck("plank_straight", Joint.HIP_BEND, min = 160f, messageRes = R.string.hold_plank_straight),
            ),
        ),
    )

    /**
     * Step jack (modified jumping jack). Phone in front. Rep: BOTH arms up and the feet stepped
     * apart at the same time, then all of it back. Camera-counted; thresholds are PLACEHOLDERS.
     */
    val STEP_JACK = ExerciseDefinition(
        id = "step_jack",
        youtubeId = "JHdVMkRBuRA",
        nameRes = R.string.ex_step_jack,
        instructionRes = R.string.ex_step_jack_steps,
        whyRes = R.string.ex_step_jack_why,
        side = Side.EITHER,
        oneSided = false,
        cameraView = CameraView.FRONT,
        primaryAngle = Joint.SHOULDER_ABDUCTION,
        direction = RepDirection.INCREASE,
        restAngle = 30f,      // arms by the sides, as in the arm raise
        targetAngle = 110f,    // placeholder, physio validation needed
        together = listOf(
            AlsoMoves(Joint.SHOULDER_ABDUCTION, 30f, 110f, R.string.move_both_arms, otherSide = true),
            // Percent of the shoulder width. Standing normally is about 60 to 100.
            AlsoMoves(Joint.FEET_APART, 110f, 140f, R.string.move_foot_out),
        ),
        formChecks = emptyList(),
        bodyPart = BodyPart.HIP,
        posture = Posture.STANDING,
        carriesBodyWeight = true,
        needsSteadyFooting = true,
        effort = Effort.HIGH_ACTIVITY,
        cameraCounted = true,
    )

    /**
     * The built-in list shown in plan setup, grouped by body part so the patient can find
     * the exercise the doctor wrote down: knee, ankle, shoulder, hip, neck.
     */
    val ALL = listOf(
        MINI_SQUAT, SEATED_KNEE_EXTENSION, HEEL_SLIDE, SIT_TO_STAND, PRONE_KNEE_BEND,
        STEP_UP, MINI_LUNGE,
        ANKLE_PUMP, CALF_RAISE, TANDEM_BALANCE, SINGLE_LEG_BALANCE,
        SHOULDER_ABDUCTION, SHOULDER_FLEXION, WALL_PUSH_UP, WALL_ARM_SLIDES,
        RESISTANCE_BAND_ROW, CHAIR_DIPS,
        HIP_ABDUCTION, STRAIGHT_LEG_RAISE, GLUTE_BRIDGE,
        SIDE_LYING_LEG_RAISE, STANDING_KNEE_LIFTS, MARCHING_HIGH_KNEES,
        HIP_HINGE, PLANK_HOLD, STEP_JACK,
        NECK_SIDE_BEND,
    )

    /**
     * Taken off the list in December 2026, because the camera cannot count them: walking and side
     * steps leave the picture.
     *
     * A doctor cannot choose them any more. They are kept here, and not deleted, because they are
     * in plans already sent and in saved sessions. A plan that has one goes on, counted by
     * tapping, until the doctor changes it: an update must not stop what a doctor prescribed.
     */
    val RETIRED = listOf(HEEL_TO_TOE_WALK, SIDE_STEPPING)

    /** Everything this build can show and record: what is offered, and what used to be. */
    val KNOWN = ALL + RETIRED

    /**
     * Gone from the app altogether, and taken out of any plan that still has one (see
     * PlanRepository.endDeleted and PlanJson). Only the names are left, for sessions already
     * saved. The clamshell went because one leg hides the other from the camera.
     */
    val DELETED: Map<String, Int> = mapOf("clamshell_band" to R.string.ex_clamshell_band)

    fun byId(id: String): ExerciseDefinition? = KNOWN.firstOrNull { it.id == id }

    /** The name of a built-in exercise, deleted ones included. Null for a doctor's own. */
    @StringRes
    fun nameRes(id: String): Int? = byId(id)?.nameRes ?: DELETED[id]

    /** How long each hold of this exercise lasts, or null when it is not a timed one. */
    fun holdSeconds(id: String, chosen: Int?): Int? = byId(id)?.heldFor(chosen)?.hold?.seconds

    /** Finds the message for a saved warning id (used by history and the report). */
    fun warningMessageRes(warningId: String): Int? =
        ALL.flatMap { it.formChecks }.firstOrNull { it.id == warningId }?.messageRes
}
