package com.physiosaathi.engine

/**
 * Body-tracking data in plain Kotlin (no Android or MediaPipe types),
 * so the exercise engine can be unit-tested on a normal computer.
 */

/**
 * One body point from the pose model.
 * [x] and [y] are "normalised": 0.0 = left/top edge of the image, 1.0 = right/bottom edge.
 * [visibility] is how sure the model is that this point is visible (0.0 to 1.0).
 */
data class Landmark(val x: Float, val y: Float, val visibility: Float)

/** A point in pixels. Angles must be measured in pixels, otherwise a non-square image would bend them. */
data class Point(val x: Float, val y: Float)

/**
 * All 33 landmarks found in one camera frame, plus the size of that frame
 * (after rotating it upright).
 */
class PoseFrame(
    val landmarks: List<Landmark>,
    val imageWidth: Int,
    val imageHeight: Int,
    val timestampMs: Long,
) {
    /** Landmark [index] converted to pixel coordinates. */
    fun point(index: Int): Point =
        landmarks[index].let { Point(it.x * imageWidth, it.y * imageHeight) }

    /** True if every landmark in [indexes] is visible enough to trust. */
    fun allVisible(indexes: Collection<Int>, minVisibility: Float = MIN_VISIBILITY): Boolean =
        indexes.all { i -> i < landmarks.size && landmarks[i].visibility >= minVisibility }

    companion object {
        /** Below this visibility we ignore a landmark. */
        const val MIN_VISIBILITY = 0.5f
    }
}

/**
 * Landmark numbers used by MediaPipe Pose (33 points in total).
 * "LEFT" means the patient's own left side.
 */
object PoseIndex {
    const val NOSE = 0
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26
    const val LEFT_ANKLE = 27
    const val RIGHT_ANKLE = 28
    const val LEFT_HEEL = 29
    const val RIGHT_HEEL = 30
    const val LEFT_FOOT_INDEX = 31
    const val RIGHT_FOOT_INDEX = 32
    const val COUNT = 33

    /** The main body points we expect to see when the whole body is in view. */
    val FULL_BODY = listOf(LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_HIP, RIGHT_HIP, LEFT_KNEE, RIGHT_KNEE, LEFT_ANKLE, RIGHT_ANKLE)

    /** Pairs of points joined by a line in the skeleton drawing (face points are skipped). */
    val SKELETON = listOf(
        LEFT_SHOULDER to RIGHT_SHOULDER,
        LEFT_SHOULDER to LEFT_ELBOW, LEFT_ELBOW to LEFT_WRIST,
        RIGHT_SHOULDER to RIGHT_ELBOW, RIGHT_ELBOW to RIGHT_WRIST,
        LEFT_SHOULDER to LEFT_HIP, RIGHT_SHOULDER to RIGHT_HIP, LEFT_HIP to RIGHT_HIP,
        LEFT_HIP to LEFT_KNEE, LEFT_KNEE to LEFT_ANKLE,
        RIGHT_HIP to RIGHT_KNEE, RIGHT_KNEE to RIGHT_ANKLE,
        LEFT_ANKLE to LEFT_HEEL, LEFT_HEEL to LEFT_FOOT_INDEX, LEFT_ANKLE to LEFT_FOOT_INDEX,
        RIGHT_ANKLE to RIGHT_HEEL, RIGHT_HEEL to RIGHT_FOOT_INDEX, RIGHT_ANKLE to RIGHT_FOOT_INDEX,
    )
}
