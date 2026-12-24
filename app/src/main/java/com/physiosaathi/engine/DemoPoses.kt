package com.physiosaathi.engine

import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How the moving figure on the instructions page stands at each moment, worked out from the
 * exercise's own thresholds rather than posed by hand.
 *
 * WHY: the written steps assume the patient can read them, and the camera hint assumes they
 * can picture "from the side, at hip height". A patient who has only ever been shown the
 * movement by a physiotherapist has nothing to go on. A figure that performs the exercise
 * answers "what am I supposed to do?" before the camera is ever switched on.
 *
 * WHY FROM THE THRESHOLDS: the figure swings between [ExerciseDefinition.demoRestAngle] and
 * [ExerciseDefinition.targetAngle], so what it shows is exactly the movement that counts as a
 * repetition. A test measures the figure with the same [JointMeasure] the engine uses.
 *
 * The pictures of the person are made ahead of time from these poses (tools/demo-figure), and
 * `DemoPicturesTest` fails if a threshold changes and they are not made again.
 *
 * No Android code here, so it is unit-tested like the rest of [com.physiosaathi.engine].
 */

/** Where the figure is held still while the rest of it moves. */
enum class DemoAnchor {
    /** Standing: the lowest point of the feet stays on the floor and the body rises and falls. */
    FEET,

    /** Sitting: the hips stay on the chair and only the limbs move. */
    HIPS,

    /** Lying on the back or the front, side view: the hips stay on the floor and only the limbs move. */
    BACK,

    /**
     * Lying on the side, facing the camera (front view): the whole figure is turned a quarter, so
     * that the limb being exercised is on top and the other side of the body rests on the floor.
     */
    SIDE,
}

/**
 * One frame of the figure. Every angle is in degrees.
 *
 * Limb angles are ABSOLUTE: measured from straight DOWN, growing towards +x (the way the
 * figure faces in a side view, or the patient's left in a front view). Joint angles ([knee],
 * [elbow], [ankleFlex]) are the angle at the joint itself, 180 being straight.
 */
data class DemoPose(
    /** Trunk tilt from upright, positive leaning towards +x. */
    val trunkLean: Float = 0f,
    /** Hip to knee. 0 = straight down, 90 = horizontal. */
    val thigh: Float = 3f,
    /** Knee angle. 180 = straight leg. */
    val knee: Float = 178f,
    /** knee-ankle-toe angle. About 100 = foot flat on the floor. */
    val ankleFlex: Float = 100f,
    /** Shoulder to elbow. 0 = arm hanging down, 90 = horizontal. */
    val arm: Float = 10f,
    /** Elbow angle. 180 = straight arm. */
    val elbow: Float = 175f,
    /** Head tilt away from the line of the trunk, positive towards +x. */
    val neck: Float = 0f,
    val anchor: DemoAnchor = DemoAnchor.FEET,
    /** Front view: both arms do the same, instead of only the patient's left. */
    val bothArms: Boolean = false,
    /** Front view: both legs do the same, mirrored. */
    val bothLegs: Boolean = false,
    /** How far the feet are off the floor, as a fraction of the drawing's height. */
    val jump: Float = 0f,
    /** Front view: the leg that moves is the patient's right, not their left. */
    val rightLeg: Boolean = false,
    /** Side view: only one leg moves, and the other is stood on. */
    val oneLeg: Boolean = false,
    /** Draw a chair under the figure. */
    val chair: Boolean = false,
)

object DemoPoses {

    // Body segment lengths, as fractions of the drawing's height.
    private const val HEAD = 0.13f
    private const val TRUNK = 0.26f
    private const val THIGH_LEN = 0.21f
    private const val SHIN_LEN = 0.21f
    private const val FOOT_LEN = 0.085f
    private const val UPPER_ARM = 0.17f
    private const val FOREARM = 0.15f

    /** Half the width between the two shoulders / the two hips in a FRONT view. */
    private const val SHOULDER_HALF = 0.055f
    private const val HIP_HALF = 0.04f

    /** The side underneath when lying on it: leg straight, arm folded under the head as a pillow. */
    private val UNDERNEATH = DemoPose(thigh = 0f, knee = 180f, ankleFlex = 180f, arm = 175f, elbow = 350f)

    /** The leg that carries the body while the other knee is lifted. */
    private val STOOD_ON = DemoPose(thigh = 0f, knee = 180f)

    /** Bridge: from the shoulders to the feet, along the floor. */
    private const val BRIDGE_FOOT = 0.53f

    /** Where the floor is, and where a seated figure's hips sit. */
    private const val FLOOR_Y = 0.93f
    private const val SEAT_Y = 0.55f

    /** One full there-and-back repetition of the demo, in milliseconds. */
    const val CYCLE_MS = 3_400L

    /** After this the figure starts again: one repetition with each leg. */
    const val LOOP_MS = 2 * CYCLE_MS

    /** How far past each threshold the figure moves, as a fraction of the whole movement. */
    private const val MARGIN = 0.12f

    /**
     * How far through the movement the figure is at [elapsedMs]: 0 at the resting angle,
     * 1 at the target.
     *
     * It eases in and out and pauses at both ends, the way a patient actually moves. A
     * constant-speed loop reads as a machine and tells the patient nothing about the pace the
     * exercise should be done at - and "slowly" is in the steps of almost every exercise.
     */
    fun progressAt(elapsedMs: Long): Float {
        val t = ((elapsedMs % CYCLE_MS).toFloat() / CYCLE_MS).coerceIn(0f, 1f)
        val raw = when {
            t < 0.35f -> t / 0.35f                       // moving to the target
            t < 0.5f -> 1f                               // holding at the target
            t < 0.85f -> 1f - (t - 0.5f) / 0.35f         // moving back
            else -> 0f                                   // resting
        }
        return ease(raw)
    }

    /** Exercises done with one leg and then the other, where the figure has to show both. */
    private val ALTERNATING = setOf("step_jack")

    /** Whether it is the right leg's turn at [elapsedMs]: every second repetition. */
    fun rightLegAt(exercise: ExerciseDefinition, elapsedMs: Long): Boolean =
        exercise.id in ALTERNATING && (elapsedMs / CYCLE_MS) % 2 == 1L

    /** How many pictures each exercise has, evenly spaced from resting to the target. */
    const val PICTURES = 25

    /** Which of the [PICTURES] shows [exercise] at [elapsedMs] into its loop. */
    fun pictureAt(exercise: ExerciseDefinition, elapsedMs: Long): Int =
        (progressAt(exercise, elapsedMs) * (PICTURES - 1)).roundToInt()

    /** The figure for [exercise] at [elapsedMs] into its loop, which is [LOOP_MS] long. */
    fun poseAtTime(exercise: ExerciseDefinition, elapsedMs: Long): DemoPose =
        poseAt(exercise, progressAt(exercise, elapsedMs)).copy(rightLeg = rightLegAt(exercise, elapsedMs))

    private fun progressAt(exercise: ExerciseDefinition, elapsedMs: Long): Float =
        progressAt(if (exercise.quick) elapsedMs * 2 else elapsedMs)

    /** Smooth start and stop (a cosine ease), so the figure does not jerk at the ends. */
    private fun ease(t: Float): Float = (0.5f - 0.5f * cos(Math.PI * t).toFloat()).coerceIn(0f, 1f)

    /**
     * The figure for [exercise] at [progress] (0 = resting, 1 = at the target angle).
     *
     * The measured joint is set to the angle the engine would be reading at that point, and
     * the rest of the body is posed around it so the movement looks like the real exercise.
     */
    fun poseAt(exercise: ExerciseDefinition, progress: Float): DemoPose {
        val p = progress.coerceIn(0f, 1f)
        // A little further than the thresholds at both ends. A figure that stopped exactly on
        // the target would be teaching the patient to move just barely too little: the engine
        // needs the angle to pass the threshold and hold, and the smoothing lags behind the
        // body. A patient who copies this figure gets the repetition counted.
        val span = exercise.targetAngle - exercise.demoRestAngle
        val margin = span * MARGIN
        val angle = (exercise.demoRestAngle - margin) + (span + 2f * margin) * p
        return when (exercise.id) {
            "mini_squat" -> {
                val bend = 180f - angle
                // The thigh tilts forward by the whole bend, which leaves the shin upright and
                // the knee directly over the ankle: the form the exercise is asking for.
                DemoPose(trunkLean = bend * 0.8f, thigh = bend, knee = angle, arm = 20f + bend * 0.6f)
            }
            "seated_knee_extension" ->
                DemoPose(thigh = 90f, knee = angle, arm = 15f, anchor = DemoAnchor.HIPS, chair = true)
            "heel_slide" ->
                DemoPose(thigh = 80f, knee = angle, arm = 15f, anchor = DemoAnchor.HIPS, chair = true)
            "sit_to_stand" -> {
                val bend = 180f - angle
                DemoPose(trunkLean = bend * 0.5f, thigh = bend, knee = angle, arm = bend * 0.5f, chair = true)
            }
            "ankle_pump" ->
                DemoPose(thigh = 85f, knee = 162f, ankleFlex = angle, anchor = DemoAnchor.HIPS, chair = true)
            "calf_raise" ->
                DemoPose(thigh = 0f, knee = 176f, ankleFlex = angle, arm = 25f)
            // The arm angle is measured against the trunk, so the trunk stays upright here and
            // the absolute arm angle is the measured one.
            "shoulder_abduction", "shoulder_flexion" ->
                DemoPose(arm = angle, elbow = 176f)
            "hip_abduction" ->
                DemoPose(thigh = angle, knee = 178f, arm = 12f)
            "neck_side_bend" ->
                DemoPose(neck = angle, arm = 10f)
            // Lying on the back: the trunk is horizontal, head towards +x, and the leg
            // starts flat along the floor (-x) and lifts away from it. The measured hip
            // angle is leg-against-trunk, so the thigh sits at -90 MINUS that angle: plus would
            // measure the same and send the leg down through the floor. The ankle is over 180
            // because the toes point up, the other way from a standing figure's.
            "straight_leg_raise" ->
                DemoPose(
                    trunkLean = 90f, thigh = -90f - angle, knee = 180f, ankleFlex = 260f,
                    arm = -90f, elbow = 180f, anchor = DemoAnchor.BACK,
                )
            // Lying face down: same horizontal trunk, thigh flat, knee bending, toes pointed.
            "prone_knee_bend" ->
                DemoPose(
                    trunkLean = 90f, thigh = -90f, knee = angle, ankleFlex = 180f,
                    arm = -90f, elbow = 180f, anchor = DemoAnchor.BACK,
                )
            // The shin hangs straight down from the lifted knee.
            "standing_knee_lifts", "marching_high_knees" ->
                DemoPose(thigh = angle, knee = 180f - angle, oneLeg = true)
            // Both arms up while one foot steps out. It starts from the stance the other leg
            // stands in, so that nothing jumps when the legs change over.
            "step_jack" ->
                DemoPose(arm = angle, elbow = 176f, bothArms = true, thigh = legForFeetApart(100f + 50f * p), knee = 180f)
            // The feet leave the floor on the way out and again on the way in, and land at each end.
            "jumping_jack" ->
                DemoPose(
                    arm = 15f + 115f * p, elbow = 176f, bothArms = true,
                    thigh = legsForFeetApart(100f + 65f * p), knee = 180f, bothLegs = true,
                    jump = 0.03f * sin(Math.PI * p).toFloat(),
                )
            "side_lying_leg_raise" ->
                DemoPose(thigh = angle, knee = 180f, ankleFlex = 180f, arm = 5f, anchor = DemoAnchor.SIDE)
            "glute_bridge" -> bridge(angle)
            // The elbow is drawn back beside the body while the forearm stays level, along the band.
            "resistance_band_row" ->
                DemoPose(arm = angle - 90f, elbow = 360f - angle)
            "plank_hold" -> plank(p)
            // Newer exercises pose by their measured joint, so the figure still
            // performs exactly the movement the thresholds describe.
            else -> when (exercise.primaryAngle) {
                Joint.KNEE -> {
                    val bend = 180f - angle
                    DemoPose(trunkLean = bend * 0.4f, thigh = bend * 0.8f, knee = angle, arm = 25f)
                }
                Joint.ELBOW -> DemoPose(trunkLean = 18f, arm = 82f, elbow = angle)
                Joint.SHOULDER_ABDUCTION -> DemoPose(arm = angle, elbow = 176f)
                // Straight up from the floor, with the shin hanging down.
                Joint.FOOT_LIFT -> {
                    val out = Math.toDegrees(acos((1f - angle / 100f).coerceIn(-1f, 1f)).toDouble()).toFloat()
                    DemoPose(thigh = out, knee = 180f - out, arm = 45f)
                }
                Joint.FEET_APART -> DemoPose(thigh = legForFeetApart(angle), knee = 180f, arm = 45f)
                Joint.HIP_ABDUCTION ->
                    if (exercise.posture == Posture.LYING_OR_SEATED) {
                        DemoPose(trunkLean = 90f, thigh = -90f + angle, knee = 150f, arm = -80f, anchor = DemoAnchor.HIPS)
                    } else {
                        DemoPose(thigh = angle, knee = 165f, arm = 20f)
                    }
                Joint.TRUNK_LEAN -> DemoPose(trunkLean = angle, arm = 30f)
                Joint.ANKLE_FLEX -> DemoPose(ankleFlex = angle, arm = 20f)
                Joint.NECK_TILT -> DemoPose(neck = angle, arm = 10f)
                // Only ever measured by a form check, or posed by id above.
                Joint.KNEE_PAST_TOES, Joint.HIP_BEND, Joint.SIDE_LEAN, Joint.KNEE_LIFT -> DemoPose()
            }
        }
    }

    /**
     * Whether the figure is drawn from the front. Nearly always from where the phone stands. A
     * lifted knee is the exception: from the front it only makes the leg look short, so it is
     * drawn from the side, facing the phone.
     */
    fun drawnFromFront(exercise: ExerciseDefinition): Boolean =
        exercise.cameraView == CameraView.FRONT && exercise.primaryAngle != Joint.KNEE_LIFT

    /**
     * Lying on the back, head towards +x, with the shoulders and feet staying on the floor
     * while the hips rise to [hipAngle].
     *
     * Raising the hips tips the trunk, and the thigh follows from where the foot is. So the
     * tilt that gives the wanted hip angle is looked for, by halving the range it can be in.
     */
    private fun bridge(hipAngle: Float): DemoPose {
        // How far the thigh and shin rise and fall between a hip [tilt] degrees up and the foot.
        fun thighRise(tilt: Double): Double {
            val hipHeight = TRUNK * sin(Math.toRadians(tilt))
            val toFoot = BRIDGE_FOOT - TRUNK * cos(Math.toRadians(tilt))
            val straight = hypot(toFoot, hipHeight)
            return Math.toDegrees(acos((straight / 2 / THIGH_LEN).coerceIn(-1.0, 1.0)) - atan2(hipHeight, toFoot))
        }
        var low = -10.0
        var high = 25.0
        repeat(30) {
            val middle = (low + high) / 2
            if (180 - thighRise(middle) + middle < hipAngle) low = middle else high = middle
        }
        val tilt = low
        val rise = thighRise(tilt)
        // The shin comes down to the floor from the knee, which is as high as the hip and thigh make it.
        val kneeHeight = TRUNK * sin(Math.toRadians(tilt)) + THIGH_LEN * sin(Math.toRadians(rise))
        val shin = -Math.toDegrees(acos((kneeHeight / SHIN_LEN).coerceIn(-1.0, 1.0)))
        val thigh = -90 - rise
        return DemoPose(
            trunkLean = (90 + tilt).toFloat(),
            thigh = thigh.toFloat(),
            // Over 180, because the knee and foot fold the other way round when the head is at +x.
            knee = (shin - thigh + 180).toFloat(),
            ankleFlex = (shin + 270).toFloat(),
            arm = -90f,
            neck = (-tilt).toFloat(),
        )
    }

    /**
     * On the forearms and toes. It starts with the hips too high and lowers them into one
     * straight line at [progress] 1, past the limit on purpose: the figure has to show a
     * straight body, not the most bent one that still passes.
     */
    private fun plank(progress: Float): DemoPose {
        val bend = 40f * (1f - progress)
        val slope = 83f   // the straight line from the toes up to shoulders one upper arm off the floor
        val trunk = slope + 0.62f * bend
        val thigh = -slope + 0.38f * bend
        return DemoPose(trunkLean = trunk, thigh = thigh, knee = 180f, ankleFlex = 180f + thigh, arm = 0f, elbow = 270f, neck = slope - trunk)
    }

    /** How far the left leg swings, front view, to put the ankles [percent] of the shoulders apart. */
    private fun legForFeetApart(percent: Float): Float {
        val still = DemoPose()
        val otherFoot = -(HIP_HALF + THIGH_LEN * down(still.thigh).first + SHIN_LEN * down(still.thigh + still.knee - 180f).first)
        val foot = otherFoot + percent / 100f * 2 * SHOULDER_HALF
        return Math.toDegrees(asin((foot - HIP_HALF) / (THIGH_LEN + SHIN_LEN)).toDouble()).toFloat()
    }

    /** How far each leg swings, front view, to put the ankles [percent] of the shoulders apart. */
    private fun legsForFeetApart(percent: Float): Float =
        Math.toDegrees(asin((percent / 100f * SHOULDER_HALF - HIP_HALF) / (THIGH_LEN + SHIN_LEN)).toDouble()).toFloat()

    /**
     * Turns a [DemoPose] into the same 33 landmarks the camera produces, in a 0..1 box, so the
     * drawing can reuse [PoseIndex.SKELETON] and the measuring can reuse [JointMeasure].
     *
     * Points the figure does not have (eyes, ears, hands) are returned invisible, exactly as
     * the pose model does when it cannot see them, so nothing draws them.
     *
     * @param front true for the front-view exercises: the two sides are drawn apart and only
     *   the patient's left limb (+x) performs the movement, unless the pose says otherwise. In a side view the two sides sit on
     *   top of each other, as they do in the camera.
     */
    fun landmarks(pose: DemoPose, front: Boolean): List<Landmark> {
        val x = FloatArray(PoseIndex.COUNT)
        val y = FloatArray(PoseIndex.COUNT)
        val seen = BooleanArray(PoseIndex.COUNT)

        fun put(i: Int, px: Float, py: Float) {
            x[i] = px; y[i] = py; seen[i] = true
        }

        val hipHalf = if (front) HIP_HALF else 0f
        val shoulderHalf = if (front) SHOULDER_HALF else 0f
        val hipY = 0.5f
        val hipX = 0.5f

        // Trunk and head.
        val (ux, uy) = up(pose.trunkLean)
        val shoulderX = hipX + TRUNK * ux
        val shoulderY = hipY + TRUNK * uy
        put(PoseIndex.LEFT_HIP, hipX + hipHalf, hipY)
        put(PoseIndex.RIGHT_HIP, hipX - hipHalf, hipY)
        put(PoseIndex.LEFT_SHOULDER, shoulderX + shoulderHalf, shoulderY)
        put(PoseIndex.RIGHT_SHOULDER, shoulderX - shoulderHalf, shoulderY)
        val (hx, hy) = up(pose.trunkLean + pose.neck)
        put(PoseIndex.NOSE, shoulderX + HEAD * hx, shoulderY + HEAD * hy)

        // Limbs. In a front view only one side performs the movement, nearly always the left (+x).
        val resting = when {
            pose.anchor == DemoAnchor.SIDE -> UNDERNEATH
            pose.oneLeg -> STOOD_ON
            else -> DemoPose()
        }
        // Lying on the side the feet point at the camera, so little of their length shows.
        val footLength = if (pose.anchor == DemoAnchor.SIDE) FOOT_LEN * 0.5f else FOOT_LEN
        for (left in listOf(true, false)) {
            val armMoves = !front || left || pose.bothArms
            val legMoves = if (front) pose.bothLegs || left != pose.rightLeg else left || !pose.oneLeg
            val out = if (left) 1f else -1f
            // In a front view the patient's two sides mirror each other; in a side view both
            // sides are the same limb seen once, so nothing is mirrored.
            val mirror = if (front) out else 1f
            val armAngle = (if (armMoves) pose.arm else resting.arm) * mirror
            val elbowAngle = if (armMoves) pose.elbow else resting.elbow
            val thighAngle = (if (legMoves) pose.thigh else resting.thigh) * mirror
            val kneeAngle = if (legMoves) pose.knee else resting.knee
            val ankleAngle = if (legMoves) pose.ankleFlex else resting.ankleFlex

            // Arm: shoulder -> elbow -> wrist.
            val sx = shoulderX + shoulderHalf * out
            val sy = shoulderY
            val (ax, ay) = down(armAngle)
            val ex = sx + UPPER_ARM * ax
            val ey = sy + UPPER_ARM * ay
            // A bent elbow folds the forearm towards the front of the body.
            val (fx, fy) = down(armAngle - (180f - elbowAngle) * mirror)
            put(if (left) PoseIndex.LEFT_ELBOW else PoseIndex.RIGHT_ELBOW, ex, ey)
            put(if (left) PoseIndex.LEFT_WRIST else PoseIndex.RIGHT_WRIST, ex + FOREARM * fx, ey + FOREARM * fy)

            // Leg: hip -> knee -> ankle -> foot.
            val px = hipX + hipHalf * out
            val py = hipY
            val (tx, ty) = down(thighAngle)
            val kx = px + THIGH_LEN * tx
            val ky = py + THIGH_LEN * ty
            // The shin leaves the knee at exactly kneeAngle from the thigh it came down.
            val shinAngle = thighAngle + 180f + kneeAngle * mirror
            val (shx, shy) = down(shinAngle)
            val anx = kx + SHIN_LEN * shx
            val any = ky + SHIN_LEN * shy
            // The foot leaves the ankle at exactly ankleAngle from the shin, towards the toes.
            val toeAngle = shinAngle + 180f - ankleAngle * mirror
            val (tox, toy) = down(toeAngle)
            val (hex, hey) = down(toeAngle + 180f)
            put(if (left) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE, kx, ky)
            put(if (left) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE, anx, any)
            put(if (left) PoseIndex.LEFT_FOOT_INDEX else PoseIndex.RIGHT_FOOT_INDEX, anx + footLength * tox, any + footLength * toy)
            put(if (left) PoseIndex.LEFT_HEEL else PoseIndex.RIGHT_HEEL, anx + footLength * 0.4f * hex, any + footLength * 0.4f * hey)
        }

        if (pose.anchor == DemoAnchor.SIDE) {
            // A quarter turn about the hips: the patient's left goes up, the head to -x.
            for (i in x.indices) {
                val across = x[i] - hipX
                x[i] = hipX + (y[i] - hipY)
                y[i] = hipY - across
            }
        }

        // Hold the figure still where it touches the world, so a squat sinks instead of
        // floating and a heel raise lifts the body instead of pushing the foot into the floor.
        val shift = when (pose.anchor) {
            DemoAnchor.FEET -> FLOOR_Y - footFloor(y, seen) - pose.jump
            DemoAnchor.HIPS -> SEAT_Y - hipY
            DemoAnchor.BACK -> FLOOR_Y - hipY
            DemoAnchor.SIDE -> FLOOR_Y - y[PoseIndex.RIGHT_SHOULDER]
        }
        return List(PoseIndex.COUNT) { i ->
            if (seen[i]) Landmark(x[i], y[i] + shift, 1f) else Landmark(0f, 0f, 0f)
        }
    }

    /** Where a seated figure's hips are drawn, so the chair can be drawn under them. */
    const val SEAT_HEIGHT = SEAT_Y

    /** The floor line, in the same 0..1 box as the landmarks. */
    const val FLOOR = FLOOR_Y

    /** The lowest point of either foot: whichever of heel and toe is nearer the floor. */
    private fun footFloor(y: FloatArray, seen: BooleanArray): Float {
        val feet = listOf(
            PoseIndex.LEFT_HEEL, PoseIndex.RIGHT_HEEL,
            PoseIndex.LEFT_FOOT_INDEX, PoseIndex.RIGHT_FOOT_INDEX,
            PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE,
        )
        return feet.filter { seen[it] }.maxOfOrNull { y[it] } ?: 0f
    }

    /** A unit vector [degrees] away from straight DOWN, turning towards +x. */
    private fun down(degrees: Float): Pair<Float, Float> {
        val r = Math.toRadians(degrees.toDouble())
        return sin(r).toFloat() to cos(r).toFloat()
    }

    /** A unit vector [degrees] away from straight UP, turning towards +x. */
    private fun up(degrees: Float): Pair<Float, Float> {
        val r = Math.toRadians(degrees.toDouble())
        return sin(r).toFloat() to -cos(r).toFloat()
    }
}
