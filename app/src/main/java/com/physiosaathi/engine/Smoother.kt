package com.physiosaathi.engine

/**
 * Moving average over the last [window] values.
 *
 * Pose landmarks "jitter" a little from frame to frame. Averaging the last few
 * angles makes the number steady, at the cost of a tiny delay
 * (5 frames at 15 frames per second is about a third of a second).
 */
class Smoother(private val window: Int = 5) {
    init {
        require(window >= 1) { "window must be at least 1" }
    }

    private val values = ArrayDeque<Float>()

    /** Adds a new value and returns the average of the last [window] values. */
    fun add(value: Float): Float {
        values.addLast(value)
        if (values.size > window) values.removeFirst()
        return values.sum() / values.size
    }

    /** Forget old values (for example after the body was out of view). */
    fun reset() = values.clear()
}
