package com.physiosaathi.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Angle maths in 2D image coordinates (pixels; x to the right, y DOWN).
 * All results are in degrees.
 */
object AngleMath {

    /**
     * The angle at point [b] formed by the lines b→a and b→c, from 0 to 180 degrees.
     * Example: hip–knee–ankle gives the knee angle: 180 = straight leg, 90 = bent at a right angle.
     */
    fun angleAt(a: Point, b: Point, c: Point): Float =
        angleBetween(a.x - b.x, a.y - b.y, c.x - b.x, c.y - b.y)

    /**
     * How far the line from [from] to [to] tilts away from straight DOWN (0 to 180 degrees).
     * 0 = pointing straight down, 90 = horizontal, 180 = straight up.
     */
    fun angleFromDown(from: Point, to: Point): Float =
        angleBetween(to.x - from.x, to.y - from.y, 0f, 1f)

    /**
     * How far the line from [from] to [to] tilts away from straight UP (0 to 180 degrees).
     * Used for the trunk: hips → shoulders. 0 = perfectly upright.
     */
    fun angleFromUp(from: Point, to: Point): Float =
        angleBetween(to.x - from.x, to.y - from.y, 0f, -1f)

    /** Angle between two direction vectors (x1,y1) and (x2,y2), in degrees. */
    fun angleBetween(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val len1 = sqrt(x1 * x1 + y1 * y1)
        val len2 = sqrt(x2 * x2 + y2 * y2)
        if (len1 < EPSILON || len2 < EPSILON) return 0f        // points on top of each other: no angle
        val cos = ((x1 * x2 + y1 * y2) / (len1 * len2)).coerceIn(-1f, 1f) // guard against rounding errors
        return Math.toDegrees(acos(cos).toDouble()).toFloat()
    }

    fun midpoint(a: Point, b: Point) = Point((a.x + b.x) / 2f, (a.y + b.y) / 2f)

    fun distance(a: Point, b: Point): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    fun nearlyEqual(a: Float, b: Float, tolerance: Float = 0.01f) = abs(a - b) <= tolerance

    private const val EPSILON = 1e-6f
}
