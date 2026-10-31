package com.physiosaathi.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class AngleMathTest {
    private val tol = 0.01f

    @Test fun `right angle is 90 degrees`() =
        assertEquals(90f, AngleMath.angleAt(Point(0f, 0f), Point(0f, 10f), Point(10f, 10f)), tol)

    @Test fun `straight line is 180 degrees`() =
        assertEquals(180f, AngleMath.angleAt(Point(0f, 0f), Point(0f, 10f), Point(0f, 20f)), tol)

    @Test fun `folded back is 0 degrees`() =
        assertEquals(0f, AngleMath.angleAt(Point(0f, 0f), Point(0f, 10f), Point(0f, 5f)), tol)

    @Test fun `45 degree angle`() =
        assertEquals(45f, AngleMath.angleAt(Point(10f, 0f), Point(0f, 0f), Point(10f, 10f)), tol)

    @Test fun `angle does not depend on order of the outer points`() {
        val a = Point(3f, 7f); val b = Point(1f, 1f); val c = Point(9f, 2f)
        assertEquals(AngleMath.angleAt(a, b, c), AngleMath.angleAt(c, b, a), tol)
    }

    @Test fun `points on top of each other give 0 instead of crashing`() =
        assertEquals(0f, AngleMath.angleAt(Point(1f, 1f), Point(1f, 1f), Point(2f, 2f)), tol)

    @Test fun `angle from down and up`() {
        val hip = Point(100f, 100f)
        assertEquals(0f, AngleMath.angleFromDown(hip, Point(100f, 200f)), tol)   // straight down
        assertEquals(90f, AngleMath.angleFromDown(hip, Point(200f, 100f)), tol)  // horizontal
        assertEquals(0f, AngleMath.angleFromUp(hip, Point(100f, 0f)), tol)       // straight up
        assertEquals(45f, AngleMath.angleFromUp(hip, Point(200f, 0f)), tol)
    }

    @Test fun `angles use pixels, not normalised coordinates`() {
        // On a 480x640 picture, normalised points that LOOK like 45° are not 45° in pixels.
        val frame = PoseFrame(
            landmarks = List(PoseIndex.COUNT) { Landmark(0f, 0f, 1f) }.toMutableList().also {
                it[0] = Landmark(0.5f, 0.0f, 1f)
                it[1] = Landmark(0.5f, 0.5f, 1f)
                it[2] = Landmark(1.0f, 1.0f, 1f)
            },
            imageWidth = 480, imageHeight = 640, timestampMs = 0,
        )
        // Pixels: a=(240,0) b=(240,320) c=(480,640). Expected angle = 180 - atan(240/320) = 143.13°
        val angle = AngleMath.angleAt(frame.point(0), frame.point(1), frame.point(2))
        assertEquals(143.13f, angle, 0.05f)
    }
}
