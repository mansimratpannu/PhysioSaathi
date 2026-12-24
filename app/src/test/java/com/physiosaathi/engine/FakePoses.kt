package com.physiosaathi.engine

import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds fake (but geometrically correct) pose frames for tests, so we can
 * "record" a squat or an arm raise without a camera.
 *
 * Everything is placed in pixels on a 480 x 640 (portrait) picture and then
 * converted to MediaPipe's 0..1 coordinates. y grows DOWNWARDS, like in images.
 */
object FakePoses {
    const val W = 480
    const val H = 640
    private const val THIGH = 120.0
    private const val SHIN = 120.0
    private const val TRUNK = 160.0
    private const val UPPER_ARM = 100.0
    private const val FOREARM = 90.0
    private const val NECK = 40.0
    private const val FOOT = 60.0

    private fun rad(deg: Double) = Math.toRadians(deg)

    /** A mutable set of 33 points, all invisible until placed. */
    private class Builder(private val defaultVisibility: Float) {
        val points = Array(PoseIndex.COUNT) { doubleArrayOf(0.0, 0.0) }
        val visibility = FloatArray(PoseIndex.COUNT) { 0f }
        fun put(i: Int, x: Double, y: Double) {
            points[i][0] = x; points[i][1] = y; visibility[i] = defaultVisibility
        }
        fun get(i: Int) = points[i]
        fun build(ts: Long) = PoseFrame(
            landmarks = List(PoseIndex.COUNT) { i ->
                Landmark((points[i][0] / W).toFloat(), (points[i][1] / H).toFloat(), visibility[i])
            },
            imageWidth = W, imageHeight = H, timestampMs = ts,
        )
    }

    /**
     * Trunk + shoulders + hips. [trunkLean] tilts the trunk (degrees; positive = towards +x),
     * [neckTilt] tilts the head on top of that, so the nose sits at trunkLean + neckTilt.
     */
    private fun Builder.trunk(trunkLean: Double, hipX: Double = 240.0, hipY: Double = 330.0, neckTilt: Double = 0.0) {
        val sx = hipX + TRUNK * sin(rad(trunkLean))
        val sy = hipY - TRUNK * cos(rad(trunkLean))
        put(PoseIndex.LEFT_HIP, hipX + 25, hipY); put(PoseIndex.RIGHT_HIP, hipX - 25, hipY)
        put(PoseIndex.LEFT_SHOULDER, sx + 35, sy); put(PoseIndex.RIGHT_SHOULDER, sx - 35, sy)
        val head = rad(trunkLean + neckTilt)
        put(PoseIndex.NOSE, sx + NECK * sin(head), sy - NECK * cos(head))
    }

    /** Turns (vx, vy) by [degrees], the way the picture sees it: up turns into +x at 90. */
    private fun rotate(vx: Double, vy: Double, degrees: Double): Pair<Double, Double> {
        val c = cos(rad(degrees))
        val s = sin(rad(degrees))
        return (vx * c - vy * s) to (vx * s + vy * c)
    }

    /**
     * SIDE VIEW, person facing +x (to the right). Both legs drawn the same (they overlap from the side).
     * [kneeAngle] = hip–knee–ankle angle. In a good squat the hips move back, so the thigh tilts more
     * than the shin (60% / 40% of the bend). [kneeForwardShift] moves bend from the thigh to the shin,
     * which pushes the knee further in front of the toes (bad form).
     */
    fun sideViewLegs(
        kneeAngle: Double,
        trunkLean: Double = 0.0,
        kneeForwardShift: Double = 0.0,
        visibility: Float = 0.95f,
        ts: Long = 0,
    ): PoseFrame = Builder(visibility).apply {
        trunk(trunkLean)
        val bend = 180.0 - kneeAngle               // total bend, split between thigh and shin
        val thighTilt = bend * 0.6 - kneeForwardShift // thigh leans forward from vertical (knee goes forward)
        val shinTilt = bend * 0.4 + kneeForwardShift  // shin leans forward from vertical, going down from the knee backwards
        for (left in listOf(true, false)) {
            val hip = get(if (left) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP)
            val kx = hip[0] + THIGH * sin(rad(thighTilt))
            val ky = hip[1] + THIGH * cos(rad(thighTilt))
            val ax = kx - SHIN * sin(rad(shinTilt))
            val ay = ky + SHIN * cos(rad(shinTilt))
            put(if (left) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE, kx, ky)
            put(if (left) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE, ax, ay)
            put(if (left) PoseIndex.LEFT_HEEL else PoseIndex.RIGHT_HEEL, ax - 10, ay + 5)
            put(if (left) PoseIndex.LEFT_FOOT_INDEX else PoseIndex.RIGHT_FOOT_INDEX, ax + 30, ay + 5)
        }
    }.build(ts)

    /**
     * SIDE VIEW, body in one straight line leaning [trunkLean] (0 = standing, 90 = lying), with
     * the arm [armFromTrunk] away from it: 0 = along the body, 180 = straight on past the head.
     */
    fun sideViewLegsWithArm(trunkLean: Double = 0.0, armFromTrunk: Double): PoseFrame = Builder(0.95f).apply {
        trunk(trunkLean)
        for (left in listOf(true, false)) {
            val hip = get(if (left) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP)
            // Shoulders straight over the hips along the body, so that the line is truly straight.
            val sx = hip[0] + TRUNK * sin(rad(trunkLean))
            val sy = hip[1] - TRUNK * cos(rad(trunkLean))
            put(if (left) PoseIndex.LEFT_SHOULDER else PoseIndex.RIGHT_SHOULDER, sx, sy)
            val kx = hip[0] - THIGH * sin(rad(trunkLean))
            val ky = hip[1] + THIGH * cos(rad(trunkLean))
            put(if (left) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE, kx, ky)
            put(if (left) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE, kx - SHIN * sin(rad(trunkLean)), ky + SHIN * cos(rad(trunkLean)))
            val (ax, ay) = rotate(hip[0] - sx, hip[1] - sy, -armFromTrunk)
            put(if (left) PoseIndex.LEFT_ELBOW else PoseIndex.RIGHT_ELBOW, sx + ax / TRUNK * UPPER_ARM, sy + ay / TRUNK * UPPER_ARM)
        }
    }.build(0)

    /**
     * SIDE VIEW of a person SITTING, facing +x: thigh horizontal, shin rotated to give [kneeAngle].
     * 90 = foot on the floor below the knee, 180 = leg straight out in front.
     */
    fun seated(kneeAngle: Double, trunkLean: Double = 0.0, visibility: Float = 0.95f, ts: Long = 0): PoseFrame =
        Builder(visibility).apply {
            trunk(trunkLean)
            for (left in listOf(true, false)) {
                val hip = get(if (left) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP)
                val kx = hip[0] + THIGH
                val ky = hip[1]
                // Angle between knee→hip (pointing backwards, -x) and knee→ankle must be kneeAngle.
                val ax = kx - SHIN * cos(rad(kneeAngle))
                val ay = ky + SHIN * sin(rad(kneeAngle))
                put(if (left) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE, kx, ky)
                put(if (left) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE, ax, ay)
            }
        }.build(ts)

    /**
     * FRONT VIEW, standing. The LEFT arm is raised sideways by [leftArmAngle] (0 = by the side),
     * with the elbow bent by [elbowBend] (0 = straight). The LEFT leg is lifted sideways by [leftLegAngle].
     * [leftKneeLift] lifts the LEFT knee forwards, towards the camera, with the shin hanging down.
     * The patient's left appears on the +x side of the picture here (any consistent choice works).
     */
    fun frontView(
        leftArmAngle: Double = 10.0,
        elbowBend: Double = 0.0,
        leftLegAngle: Double = 2.0,
        rightArmAngle: Double = 10.0,
        leftKneeLift: Double = 0.0,
        trunkLean: Double = 0.0,
        neckTilt: Double = 0.0,
        visibility: Float = 0.95f,
        ts: Long = 0,
    ): PoseFrame = Builder(visibility).apply {
        trunk(trunkLean, neckTilt = neckTilt)
        for (left in listOf(true, false)) {
            val out = if (left) 1.0 else -1.0
            val arm = if (left) leftArmAngle else rightArmAngle
            val leg = if (left) leftLegAngle else 2.0
            val bend = if (left) elbowBend else 0.0
            val shoulder = get(if (left) PoseIndex.LEFT_SHOULDER else PoseIndex.RIGHT_SHOULDER)
            // Arm direction: down (0°) rotated outwards by "arm" degrees; trunk tilt added.
            val armDir = rad(arm) * out + rad(trunkLean)
            val ex = shoulder[0] + UPPER_ARM * sin(armDir)
            val ey = shoulder[1] + UPPER_ARM * cos(armDir)
            val foreDir = armDir + rad(bend) * out
            put(if (left) PoseIndex.LEFT_ELBOW else PoseIndex.RIGHT_ELBOW, ex, ey)
            put(if (left) PoseIndex.LEFT_WRIST else PoseIndex.RIGHT_WRIST, ex + FOREARM * sin(foreDir), ey + FOREARM * cos(foreDir))

            val hip = get(if (left) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP)
            val legDir = rad(leg) * out
            // Seen from the front, a thigh coming towards the camera only gets shorter.
            val thigh = if (left) THIGH * cos(rad(leftKneeLift)) else THIGH
            val kx = hip[0] + thigh * sin(legDir)
            val ky = hip[1] + thigh * cos(legDir)
            put(if (left) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE, kx, ky)
            put(if (left) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE, kx + SHIN * sin(legDir), ky + SHIN * cos(legDir))
        }
    }.build(ts)

    /**
     * SIDE VIEW, person facing +x, with a controllable FOOT position.
     *
     * [ankleAngle] is the knee-ankle-toe angle: about 100 is a flat foot, smaller pulls the
     * toes up towards the shin (an ankle pump), larger lifts the heel (a calf raise).
     * [kneeAngle] bends the leg the same way [sideViewLegs] does, so a form check on the knee
     * can be tested too.
     */
    fun sideViewAnkle(
        ankleAngle: Double,
        kneeAngle: Double = 175.0,
        trunkLean: Double = 0.0,
        visibility: Float = 0.95f,
        ts: Long = 0,
    ): PoseFrame = Builder(visibility).apply {
        trunk(trunkLean)
        val bend = 180.0 - kneeAngle
        val thighTilt = bend * 0.6
        val shinTilt = bend * 0.4
        for (left in listOf(true, false)) {
            val hip = get(if (left) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP)
            val kx = hip[0] + THIGH * sin(rad(thighTilt))
            val ky = hip[1] + THIGH * cos(rad(thighTilt))
            val ax = kx - SHIN * sin(rad(shinTilt))
            val ay = ky + SHIN * cos(rad(shinTilt))
            // Turn the foot away from the shin by exactly ankleAngle, towards the toes (+x).
            val (tx, ty) = rotate(kx - ax, ky - ay, ankleAngle)
            val len = kotlin.math.sqrt(tx * tx + ty * ty)
            put(if (left) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE, kx, ky)
            put(if (left) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE, ax, ay)
            put(if (left) PoseIndex.LEFT_FOOT_INDEX else PoseIndex.RIGHT_FOOT_INDEX, ax + FOOT * tx / len, ay + FOOT * ty / len)
            put(if (left) PoseIndex.LEFT_HEEL else PoseIndex.RIGHT_HEEL, ax - 15, ay + 5)
        }
    }.build(ts)

    /** A smooth "recording": goes from [from] to [to] in [steps] frames (both ends included). */
    fun ramp(from: Double, to: Double, steps: Int): List<Double> =
        List(steps) { i -> from + (to - from) * i / (steps - 1) }

    /**
     * Angles for [reps] full reps: rest → target → rest, each half taking [stepsPerHalf] frames.
     * Like a real patient, each rep pauses for [holdFrames] frames at the bottom and at the top
     * (at 15 frames per second, 4 frames is about a quarter of a second).
     */
    fun repAngles(rest: Double, target: Double, reps: Int, stepsPerHalf: Int = 10, holdFrames: Int = 4): List<Double> =
        (1..reps).flatMap {
            ramp(rest, target, stepsPerHalf) + List(holdFrames) { target } +
                ramp(target, rest, stepsPerHalf) + List(holdFrames) { rest }
        }
}
