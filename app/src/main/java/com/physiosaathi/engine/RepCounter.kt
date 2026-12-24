package com.physiosaathi.engine

/** Which way the angle moves during the effort part of a rep. */
enum class RepDirection {
    /** Bending: the angle gets SMALLER (e.g. the knee angle in a squat goes from 170 to 130). */
    DECREASE,

    /** Raising: the angle gets BIGGER (e.g. the arm angle goes from 15 to 90). */
    INCREASE,
}

/**
 * Counts reps with a small state machine:
 *
 *        angle passes targetAngle            angle passes restAngle again
 *   REST ─────────────────────────▶ TARGET ─────────────────────────────▶ REST  (+1 rep)
 *
 * HYSTERESIS: restAngle and targetAngle are two different thresholds. The gap between them
 * is a "dead band": while the angle wobbles inside the gap nothing changes, so jitter around
 * one threshold can never add an extra rep. On top of that, a crossing only counts when it
 * holds for [confirmFrames] frames in a row, which filters single-frame spikes.
 */
class RepCounter(
    private val direction: RepDirection,
    private val restAngle: Float,
    private val targetAngle: Float,
    private val confirmFrames: Int = 2,
) {
    init {
        when (direction) {
            RepDirection.DECREASE -> require(targetAngle < restAngle) { "For DECREASE, targetAngle must be below restAngle" }
            RepDirection.INCREASE -> require(targetAngle > restAngle) { "For INCREASE, targetAngle must be above restAngle" }
        }
    }

    enum class State { REST, TARGET }

    var state = State.REST
        private set
    var reps = 0
        private set

    private var framesPastThreshold = 0

    /** True if [angle] has reached the target position. */
    fun isAtTarget(angle: Float) = if (direction == RepDirection.DECREASE) angle <= targetAngle else angle >= targetAngle

    /** True if [angle] is back in the starting position. */
    fun isAtRest(angle: Float) = if (direction == RepDirection.DECREASE) angle >= restAngle else angle <= restAngle

    /**
     * Feed one (smoothed) angle. Returns true exactly when a rep has just been completed.
     */
    fun update(angle: Float): Boolean = update(isAtTarget(angle), isAtRest(angle))

    /** The same, for a movement whose position is not decided by one fixed pair of angles. */
    fun update(atTarget: Boolean, atRest: Boolean): Boolean {
        val crossing = when (state) {
            State.REST -> atTarget
            State.TARGET -> atRest
        }
        framesPastThreshold = if (crossing) framesPastThreshold + 1 else 0
        if (framesPastThreshold < confirmFrames) return false

        framesPastThreshold = 0
        return when (state) {
            State.REST -> {
                state = State.TARGET
                false
            }
            State.TARGET -> {
                state = State.REST
                reps++
                true
            }
        }
    }

    /** Back to waiting for a repetition to begin, without counting the one under way. */
    fun startOver() {
        state = State.REST
        framesPastThreshold = 0
    }
}
