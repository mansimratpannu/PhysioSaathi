package com.physiosaathi.engine

/**
 * Limits counted from where this patient's own joint rests, not from a fixed angle.
 *
 * WHY: a flat foot does not read the same on everybody. The ankle bone sits above the toes, so
 * the angle depends on the foot, the shoe and how high the phone stands. With one fixed "foot
 * flat" limit, a patient whose foot rests above it goes up on their toes, comes down again,
 * and is never seen to have come down.
 *
 * @param reach how many degrees past the resting angle counts as the target position.
 * @param back how close to the resting angle counts as being back.
 */
data class OwnRest(val reach: Float, val back: Float) {
    init {
        require(back in 0f..reach && reach > back) { "back must be nearer to rest than reach" }
    }
}

/**
 * Learns the angle a joint rests at: first from a moment of standing still, then from the
 * resting end of what it has seen lately, so it follows a phone that is moved.
 *
 * Only give it angles from between repetitions. The top of the movement is not rest.
 */
internal class RestFinder(private val direction: RepDirection) {
    private val recent = ArrayDeque<Float>()

    /** The resting angle, or null until the patient has been still for a moment. */
    var level: Float? = null
        private set

    fun add(angle: Float) {
        recent.addLast(angle)
        if (recent.size > WINDOW) recent.removeFirst()
        if (level == null) {
            val last = recent.takeLast(STILL_FRAMES)
            if (last.size < STILL_FRAMES || last.max() - last.min() > STILL_WITHIN) return
            // Whatever came before was the patient getting into place.
            recent.clear()
            recent.addAll(last)
        }
        // A quarter of the way in from the resting end: neither one bad frame nor the start of
        // the next repetition moves it.
        val sorted = recent.sorted()
        val quarter = sorted.size / 4
        level = if (direction == RepDirection.INCREASE) sorted[quarter] else sorted[sorted.lastIndex - quarter]
    }

    fun forget() {
        recent.clear()
        level = null
    }

    private companion object {
        /** About 4 seconds at 15 frames per second. */
        const val WINDOW = 60

        /** Two thirds of a second within a few degrees is standing still. */
        const val STILL_FRAMES = 10
        const val STILL_WITHIN = 8f
    }
}
