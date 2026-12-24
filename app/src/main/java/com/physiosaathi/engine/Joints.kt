package com.physiosaathi.engine

import kotlin.math.abs
import kotlin.math.acos

/** The patient's body side. */
enum class BodySide { LEFT, RIGHT }

/** Which side an exercise is done on. EITHER = the engine picks the side the camera sees best. */
enum class Side { LEFT, RIGHT, EITHER }

/**
 * Things the engine can measure on the body. Most are angles in degrees;
 * [KNEE_PAST_TOES], [FOOT_LIFT] and [FEET_APART] are percentages (see below).
 */
enum class Joint {
    /** hip–knee–ankle angle. 180 = straight leg. */
    KNEE,

    /** shoulder–elbow–wrist angle. 180 = straight arm. */
    ELBOW,

    /** hip–shoulder–elbow angle: how far the arm is raised away from the body. 0 = arm by the side, 90 = sideways at shoulder height. */
    SHOULDER_ABDUCTION,

    /** Angle between the leg (hip→ankle) and the trunk direction: how far the leg is lifted sideways. 0 = leg straight below the body. */
    HIP_ABDUCTION,

    /** How far the trunk (mid-hips → mid-shoulders) tilts away from upright, in any direction. 0 = upright. */
    TRUNK_LEAN,

    /**
     * How far the knee is in front of the toes, as a percentage of the shin length
     * (side view). 0 or less = knee behind the toes. 20 = knee is 20% of a shin length past the toes.
     */
    KNEE_PAST_TOES,

    /**
     * knee-ankle-toe angle, seen from the side: how the foot is held.
     * About 100 = foot flat on the floor, SMALLER = toes pulled up towards the shin
     * (dorsiflexion), LARGER = toes pointed away / heel lifted (plantarflexion).
     */
    ANKLE_FLEX,

    /**
     * How far the head leans away from the line of the trunk, in any direction.
     * 0 = head straight above the shoulders. Measured against the trunk and not against the
     * picture, so a tilted phone or a patient leaning in their chair does not change it.
     */
    NECK_TILT,

    /**
     * shoulder-hip-knee angle, seen from the side: how far the hip is bent. 180 = the thigh in
     * line with the trunk. Unlike [HIP_ABDUCTION] it does not look at the ankle, so it still
     * says how high the hips are when the knees are bent.
     */
    HIP_BEND,

    /**
     * [TRUNK_LEAN] taken from one side of the body only. 0 = upright, 90 = level. For somebody
     * near the floor and side-on, whose far shoulder and hip the camera cannot see.
     */
    SIDE_LEAN,

    /**
     * How much higher one foot is than the other, as a percentage of the shin length (front
     * view). 0 = both on the floor. It does not say which foot.
     */
    FOOT_LIFT,

    /**
     * How far apart the ankles are from side to side, as a percentage of the shoulder width
     * (front view). About 60 to 100 = standing normally, near 0 = one foot in front of the other.
     */
    FEET_APART,

    /**
     * How far one thigh is lifted forwards, worked out from how much higher that knee is than the
     * other. 0 = both feet down, 90 = the thigh level. It does not say which knee.
     *
     * From the front a lifted knee comes towards the camera, so no angle in the picture opens.
     * [HIP_ABDUCTION] only sees a leg that swings out to the side.
     */
    KNEE_LIFT,
}

/** Measures [Joint]s on a [PoseFrame]. */
object JointMeasure {

    /** The landmarks needed to measure [joint] on [side]. */
    fun landmarksFor(joint: Joint, side: BodySide): List<Int> {
        val l = side == BodySide.LEFT
        val shoulder = if (l) PoseIndex.LEFT_SHOULDER else PoseIndex.RIGHT_SHOULDER
        val elbow = if (l) PoseIndex.LEFT_ELBOW else PoseIndex.RIGHT_ELBOW
        val wrist = if (l) PoseIndex.LEFT_WRIST else PoseIndex.RIGHT_WRIST
        val hip = if (l) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP
        val knee = if (l) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE
        val ankle = if (l) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE
        val heel = if (l) PoseIndex.LEFT_HEEL else PoseIndex.RIGHT_HEEL
        val toe = if (l) PoseIndex.LEFT_FOOT_INDEX else PoseIndex.RIGHT_FOOT_INDEX
        val bothShouldersAndHips = listOf(PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP)
        return when (joint) {
            Joint.KNEE -> listOf(hip, knee, ankle)
            Joint.ELBOW -> listOf(shoulder, elbow, wrist)
            Joint.SHOULDER_ABDUCTION -> listOf(hip, shoulder, elbow)
            Joint.HIP_ABDUCTION -> bothShouldersAndHips + listOf(ankle)
            Joint.TRUNK_LEAN -> bothShouldersAndHips
            Joint.KNEE_PAST_TOES -> listOf(knee, ankle, heel, toe)
            Joint.ANKLE_FLEX -> listOf(knee, ankle, toe)
            Joint.NECK_TILT -> bothShouldersAndHips + listOf(PoseIndex.NOSE)
            Joint.HIP_BEND -> listOf(shoulder, hip, knee)
            Joint.SIDE_LEAN -> listOf(shoulder, hip)
            Joint.FOOT_LIFT ->
                listOf(PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE)
            Joint.FEET_APART ->
                listOf(PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE)
            Joint.KNEE_LIFT ->
                listOf(PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE)
        }
    }

    /**
     * The body point the live gauge is drawn around: the joint the angle is measured AT.
     *
     * One landmark for the joints that have a vertex (the knee, the elbow, the shoulder).
     * [Joint.TRUNK_LEAN] is measured between two lines rather than at a point, so it returns
     * both hips and the screen uses their midpoint.
     */
    fun gaugeAnchor(joint: Joint, side: BodySide): List<Int> {
        val l = side == BodySide.LEFT
        return when (joint) {
            Joint.KNEE, Joint.KNEE_PAST_TOES -> listOf(if (l) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE)
            Joint.ELBOW -> listOf(if (l) PoseIndex.LEFT_ELBOW else PoseIndex.RIGHT_ELBOW)
            Joint.SHOULDER_ABDUCTION -> listOf(if (l) PoseIndex.LEFT_SHOULDER else PoseIndex.RIGHT_SHOULDER)
            Joint.HIP_ABDUCTION, Joint.HIP_BEND, Joint.SIDE_LEAN ->
                listOf(if (l) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP)
            Joint.ANKLE_FLEX -> listOf(if (l) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE)
            Joint.TRUNK_LEAN -> listOf(PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP)
            // Measured between two lines rather than at a point: the screen uses the midpoint.
            Joint.NECK_TILT -> listOf(PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER)
            Joint.FOOT_LIFT, Joint.FEET_APART -> listOf(PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE)
            Joint.KNEE_LIFT -> listOf(PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE)
        }
    }

    /** True if all landmarks for [joint] on [side] are visible enough. */
    fun canMeasure(frame: PoseFrame, joint: Joint, side: BodySide) = frame.allVisible(landmarksFor(joint, side))

    /** Measures [joint] on [side]. Call [canMeasure] first. */
    fun measure(frame: PoseFrame, joint: Joint, side: BodySide): Float {
        val p = landmarksFor(joint, side).map(frame::point)
        return when (joint) {
            Joint.KNEE, Joint.ELBOW, Joint.ANKLE_FLEX, Joint.HIP_BEND -> AngleMath.angleAt(p[0], p[1], p[2])
            Joint.SHOULDER_ABDUCTION -> AngleMath.angleAt(p[0], p[1], p[2])
            Joint.TRUNK_LEAN -> {
                val shoulders = AngleMath.midpoint(p[0], p[1])
                val hips = AngleMath.midpoint(p[2], p[3])
                AngleMath.angleFromUp(hips, shoulders)
            }
            Joint.HIP_ABDUCTION -> {
                val shoulders = AngleMath.midpoint(p[0], p[1])
                val hips = AngleMath.midpoint(p[2], p[3])
                val hip = if (side == BodySide.LEFT) p[2] else p[3]
                val ankle = p[4]
                // Compare the leg direction with the trunk's "downward" direction (shoulders → hips).
                // Using the trunk instead of the image's vertical means a tilted phone does not matter.
                AngleMath.angleBetween(ankle.x - hip.x, ankle.y - hip.y, hips.x - shoulders.x, hips.y - shoulders.y)
            }
            Joint.NECK_TILT -> {
                val shoulders = AngleMath.midpoint(p[0], p[1])
                val hips = AngleMath.midpoint(p[2], p[3])
                val nose = p[4]
                // Head direction (shoulders -> nose) against the trunk direction (hips -> shoulders).
                AngleMath.angleBetween(
                    nose.x - shoulders.x, nose.y - shoulders.y,
                    shoulders.x - hips.x, shoulders.y - hips.y,
                )
            }
            Joint.KNEE_PAST_TOES -> {
                val (knee, ankle, heel, toe) = p
                val facing = if (toe.x >= heel.x) 1f else -1f      // which way the toes point in the picture
                val shin = AngleMath.distance(knee, ankle).coerceAtLeast(1f)
                (knee.x - toe.x) * facing / shin * 100f
            }
            Joint.SIDE_LEAN -> {
                val (shoulder, hip) = p
                AngleMath.angleFromUp(hip, shoulder)
            }
            Joint.FOOT_LIFT -> {
                val (leftKnee, rightKnee, leftAnkle, rightAnkle) = p
                // The longer one: a shin folded back towards the wall behind looks short from the front.
                val shin = maxOf(AngleMath.distance(leftKnee, leftAnkle), AngleMath.distance(rightKnee, rightAnkle))
                abs(leftAnkle.y - rightAnkle.y) / shin.coerceAtLeast(1f) * 100f
            }
            Joint.FEET_APART -> {
                val (leftShoulder, rightShoulder, leftAnkle, rightAnkle) = p
                val shoulders = AngleMath.distance(leftShoulder, rightShoulder).coerceAtLeast(1f)
                abs(leftAnkle.x - rightAnkle.x) / shoulders * 100f
            }
            Joint.KNEE_LIFT -> {
                val (leftHip, rightHip, leftKnee, rightKnee) = p
                // The longer one is the leg stood on: a thigh that comes forwards looks short.
                val thigh = maxOf(AngleMath.distance(leftHip, leftKnee), AngleMath.distance(rightHip, rightKnee))
                val raised = abs(leftKnee.y - rightKnee.y) / thigh.coerceAtLeast(1f)
                Math.toDegrees(acos((1f - raised).coerceIn(-1f, 1f)).toDouble()).toFloat()
            }
        }
    }
}
