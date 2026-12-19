package com.physiosaathi.location

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One reading from the satellites.
 *
 * [accuracyM] is the phone's own estimate of how wrong it might be, in metres, and it matters
 * more than the position: a fix taken between buildings can be out by a hundred metres, and
 * adding that to a total would hand somebody kilometres they never rode.
 */
data class Fix(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
    val atMillis: Long,
)

/**
 * Turning a stream of satellite fixes into a distance.
 *
 * Everything here is plain arithmetic with no Android in it, so the rules below can be tested
 * rather than hoped about. GPS is noisy in a way a step counter is not: a phone lying still on
 * a table will wander tens of metres over a few minutes, and a bad fix can place somebody a
 * street away and back. Left alone, that noise becomes distance, and a patient is told they
 * rode further than they did. These thresholds are what stops it, and they are PLACEHOLDERS
 * like every other threshold in this app until somebody has ridden with it and checked.
 */
object RideDistance {

    /** A fix the phone itself says could be out by more than this is not used at all. */
    const val MAX_ACCURACY_M = 25f

    /** Movement under this is treated as the phone sitting still and wandering. */
    const val MIN_MOVE_M = 6f

    /**
     * A single step longer than this is a bad fix, not a sprint.
     *
     * At the fastest the app records, a second's gap cannot cover this much ground. Rather
     * than add it, the jump is dropped and the next fix starts from where it lands, so one
     * wild reading costs a little real distance instead of inventing a lot of false distance.
     */
    const val MAX_JUMP_M = 250f

    private const val EARTH_RADIUS_M = 6_371_000.0

    /**
     * Great-circle distance between two points, in metres.
     *
     * The haversine formula. Over the distances one ride covers, the error against a proper
     * ellipsoid is far smaller than the GPS noise above, so the simpler formula is honest
     * here and needs no library.
     */
    fun metresBetween(from: Fix, to: Fix): Float {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return (2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(a)))).toFloat()
    }

    /** True when a fix is precise enough to be worth anything. */
    fun isUsable(fix: Fix): Boolean = fix.accuracyM in 0f..MAX_ACCURACY_M
}

/**
 * A running total for one ride.
 *
 * Not thread safe, and not meant to be: one recording feeds it from one place. It is kept
 * separate from the service so the counting can be tested without a phone, a sky, or a
 * satellite.
 */
class RideTally {

    private var last: Fix? = null

    /** Metres accepted so far. */
    var metres: Float = 0f
        private set

    /** How many fixes were thrown away, so the screen can admit when reception was poor. */
    var rejected: Int = 0
        private set

    /** Whether anything at all has been accepted, which is not the same as having distance. */
    val hasFix: Boolean get() = last != null

    /** Feed one reading in. Returns true when it added to the total. */
    fun add(fix: Fix): Boolean {
        if (!RideDistance.isUsable(fix)) {
            rejected++
            return false
        }
        val previous = last
        last = fix
        if (previous == null) return false          // the first fix is a starting point only
        val step = RideDistance.metresBetween(previous, fix)
        return when {
            // Standing at a red light. Dropped, but the position is kept: otherwise the drift
            // would accumulate one sub-threshold wander at a time.
            step < RideDistance.MIN_MOVE_M -> false
            step > RideDistance.MAX_JUMP_M -> { rejected++; false }
            else -> { metres += step; true }
        }
    }

    fun reset() {
        last = null
        metres = 0f
        rejected = 0
    }
}
