package com.physiosaathi.pose

import com.physiosaathi.engine.Landmark
import com.physiosaathi.engine.PoseFrame

/*
 * The decisions in the live camera pipeline that do not need a camera: which frames
 * reach the model, which camera to open, and how a model result becomes a PoseFrame.
 * Kept apart from CameraX/MediaPipe so they can be unit-tested on a PC; the hardware
 * classes (PoseAnalyzer, PoseDetector, PoseCamera) only carry these decisions out.
 */

/**
 * Sends at most [maxFps] frames a second to the model, however fast the camera offers
 * them. The first frame always goes: a patient who has just opened the screen should
 * not wait for a throttle window that started before they arrived.
 */
class FrameThrottle(maxFps: Int = 15) {
    private val minIntervalMs = 1000L / maxFps
    private var lastSentMs: Long? = null

    /** True (and remembers [nowMs]) when a frame at [nowMs] may go to the model. */
    fun shouldSend(nowMs: Long): Boolean {
        val last = lastSentMs
        if (last != null && nowMs - last < minIntervalMs) return false
        lastSentMs = nowMs
        return true
    }
}

/**
 * Which camera to open: the preferred one when the phone has it, the other when it
 * does not, and null when the phone has neither. True means the front camera.
 */
fun chooseCamera(preferFront: Boolean, hasFront: Boolean, hasBack: Boolean): Boolean? = when {
    preferFront && hasFront -> true
    !preferFront && hasBack -> false
    hasFront -> true
    hasBack -> false
    else -> null
}

/** One body point as the model reports it, before it becomes a [Landmark]. */
data class RawLandmark(val x: Float, val y: Float, val visibility: Float?)

/**
 * A model result as a [PoseFrame], or null when no person was found. A point the model
 * gives no visibility for counts as not visible at all: guessing it can be trusted is
 * how a rep gets counted from a limb that was never seen.
 */
fun poseFrameFrom(
    people: List<List<RawLandmark>>,
    imageWidth: Int,
    imageHeight: Int,
    timestampMs: Long,
): PoseFrame? {
    val person = people.firstOrNull() ?: return null
    val landmarks = person.map { Landmark(it.x, it.y, it.visibility ?: 0f) }
    return PoseFrame(landmarks, imageWidth, imageHeight, timestampMs)
}
