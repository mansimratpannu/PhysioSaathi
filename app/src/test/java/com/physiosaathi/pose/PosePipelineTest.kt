package com.physiosaathi.pose

import com.physiosaathi.engine.BodySide
import com.physiosaathi.engine.ExerciseEngine
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.FakePoses
import com.physiosaathi.engine.Landmark
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.PoseIndex
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.session.OverlayMapping
import com.physiosaathi.ui.session.PoseGauge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live camera pipeline without a camera: frame throttling, camera choice,
 * landmark conversion, visibility gating, side switching, smoothing after the
 * body is lost, and where the skeleton/gauge are drawn.
 */
class PosePipelineTest {

    // ----- frame throttling -----------------------------------------------------------------

    @Test
    fun `at most fifteen frames a second reach the model`() {
        val throttle = FrameThrottle(maxFps = 15) // one frame every 66ms
        assertTrue(throttle.shouldSend(1_000))
        assertFalse("33ms later is too soon", throttle.shouldSend(1_033))
        assertFalse(throttle.shouldSend(1_065))
        assertTrue("66ms later may go", throttle.shouldSend(1_066))
        assertFalse(throttle.shouldSend(1_100))
        assertTrue(throttle.shouldSend(1_132))
    }

    @Test
    fun `the first frame always goes, however early the clock is`() {
        assertTrue(FrameThrottle().shouldSend(0))
        assertTrue(FrameThrottle(maxFps = 1).shouldSend(5))
    }

    @Test
    fun `a slower cap spaces frames further apart`() {
        val throttle = FrameThrottle(maxFps = 5) // every 200ms
        assertTrue(throttle.shouldSend(0))
        assertFalse(throttle.shouldSend(199))
        assertTrue(throttle.shouldSend(200))
    }

    // ----- camera choice ----------------------------------------------------------------------

    @Test
    fun `the preferred camera is used when the phone has it`() {
        assertEquals(true, chooseCamera(preferFront = true, hasFront = true, hasBack = true))
        assertEquals(false, chooseCamera(preferFront = false, hasFront = true, hasBack = true))
    }

    @Test
    fun `the other camera is the fallback, and neither is no camera`() {
        assertEquals(false, chooseCamera(preferFront = true, hasFront = false, hasBack = true))
        assertEquals(true, chooseCamera(preferFront = false, hasFront = true, hasBack = false))
        assertNull(chooseCamera(preferFront = true, hasFront = false, hasBack = false))
        assertNull(chooseCamera(preferFront = false, hasFront = false, hasBack = false))
    }

    // ----- landmark conversion ------------------------------------------------------------------

    @Test
    fun `no person in the result is a null frame, not an empty skeleton`() {
        assertNull(poseFrameFrom(emptyList(), 480, 640, timestampMs = 7))
    }

    @Test
    fun `only the first person is tracked and missing visibility counts as unseen`() {
        val person = List(PoseIndex.COUNT) { RawLandmark(0.5f, 0.25f, if (it == 0) null else 0.9f) }
        val other = List(PoseIndex.COUNT) { RawLandmark(0.1f, 0.1f, 0.9f) }
        val frame = poseFrameFrom(listOf(person, other), 480, 640, timestampMs = 42)!!

        assertEquals(480, frame.imageWidth)
        assertEquals(640, frame.imageHeight)
        assertEquals(42L, frame.timestampMs)
        assertEquals(0f, frame.landmarks[PoseIndex.NOSE].visibility, 0f)
        assertEquals(0.9f, frame.landmarks[PoseIndex.LEFT_KNEE].visibility, 0f)
        // Normalised points become pixels in the frame's own size.
        val knee = frame.point(PoseIndex.LEFT_KNEE)
        assertEquals(240f, knee.x, 0.001f)
        assertEquals(160f, knee.y, 0.001f)
    }

    // ----- visibility gating ----------------------------------------------------------------------

    private fun frameWith(visibility: Map<Int, Float>): PoseFrame = PoseFrame(
        landmarks = List(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, visibility[it] ?: 0.95f) },
        imageWidth = 480, imageHeight = 640, timestampMs = 0,
    )

    @Test
    fun `visibility at the threshold counts, below it does not, missing points do not`() {
        val frame = frameWith(mapOf(PoseIndex.LEFT_KNEE to PoseFrame.MIN_VISIBILITY, PoseIndex.LEFT_ANKLE to 0.49f))
        assertTrue(frame.allVisible(listOf(PoseIndex.LEFT_KNEE)))
        assertFalse(frame.allVisible(listOf(PoseIndex.LEFT_KNEE, PoseIndex.LEFT_ANKLE)))
        assertFalse("an index past the end is not visible", frame.allVisible(listOf(PoseIndex.COUNT)))
        assertTrue("nothing required is trivially visible", frame.allVisible(emptyList()))
    }

    @Test
    fun `a stricter visibility bar can be asked for`() {
        val frame = frameWith(mapOf(PoseIndex.LEFT_KNEE to 0.7f))
        assertTrue(frame.allVisible(listOf(PoseIndex.LEFT_KNEE)))
        assertFalse(frame.allVisible(listOf(PoseIndex.LEFT_KNEE), minVisibility = 0.8f))
    }

    // ----- engine state machine over a frame stream ------------------------------------------------

    @Test
    fun `either side sticks to the side first seen, then switches only after a long absence`() {
        // Front view: both arms measurable; the left is raised. EITHER picks a side
        // and must not flap between them frame to frame.
        val engine = ExerciseEngine(Exercises.SHOULDER_ABDUCTION, Side.EITHER, smoothingWindow = 1)
        val both = FakePoses.frontView(leftArmAngle = 80.0)
        val first = engine.process(both)
        assertTrue(first.bodyVisible)
        val chosen = first.measuredSide!!

        // Hide the chosen side's arm: brief absence shows "step back", no switch yet.
        val hidden = hideArm(both, chosen)
        repeat(10) {
            val update = engine.process(hidden)
            assertFalse("briefly losing the chosen side does not switch", update.bodyVisible)
            assertNull(update.measuredSide)
        }
        // After about two seconds (30 frames) the other side takes over.
        var update = engine.process(hidden)
        repeat(25) { update = engine.process(hidden) }
        assertTrue(update.bodyVisible)
        assertEquals(if (chosen == BodySide.LEFT) BodySide.RIGHT else BodySide.LEFT, update.measuredSide)
    }

    @Test
    fun `losing the body resets smoothing, so the angle after return is not dragged by before`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT, Side.EITHER, smoothingWindow = 5)
        repeat(5) { engine.process(FakePoses.sideViewLegs(kneeAngle = 175.0)) }
        val lost = engine.process(null)
        assertFalse(lost.bodyVisible)
        assertNull(lost.primaryAngle)

        // One deep frame after returning: with the old standing angles forgotten the
        // smoothed angle is the deep one, not an average with standing.
        val back = engine.process(FakePoses.sideViewLegs(kneeAngle = 100.0))
        assertTrue(back.bodyVisible)
        assertEquals(100f, back.primaryAngle!!, 2f)
    }

    @Test
    fun `a form warning needs three bad frames in a row, jitter does not warn`() {
        // Mini squat leaning far forward while moving: the trunk-lean rule fails.
        val engine = ExerciseEngine(Exercises.MINI_SQUAT, Side.EITHER, smoothingWindow = 1)
        val leaning = { knee: Double -> FakePoses.sideViewLegs(kneeAngle = knee, trunkLean = 60.0) }
        // Move away from rest so form rules apply, one bad frame at a time with a
        // good frame between: the streak never reaches three.
        val upright = { knee: Double -> FakePoses.sideViewLegs(kneeAngle = knee, trunkLean = 0.0) }
        var warned = false
        repeat(4) {
            warned = warned || engine.process(leaning(130.0)).activeWarning != null
            warned = warned || engine.process(upright(130.0)).activeWarning != null
        }
        assertFalse("alternating bad frames never confirm a warning", warned)

        var update = engine.process(leaning(130.0))
        assertNull(update.activeWarning)
        update = engine.process(leaning(130.0))
        assertNull(update.activeWarning)
        update = engine.process(leaning(130.0))
        assertTrue("three in a row warns", update.activeWarning != null)
    }

    @Test
    fun `reps counted before the body is lost are kept, and counting resumes`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT, Side.EITHER, smoothingWindow = 1)
        fun squat() {
            FakePoses.repAngles(rest = 175.0, target = 100.0, reps = 1).forEach {
                engine.process(FakePoses.sideViewLegs(kneeAngle = it))
            }
        }
        squat()
        assertEquals(1, engine.summary().reps)
        repeat(5) { engine.process(null) }
        assertEquals(1, engine.summary().reps)
        squat()
        assertEquals(2, engine.summary().reps)
    }

    private fun hideArm(frame: PoseFrame, side: BodySide): PoseFrame {
        val indexes = if (side == BodySide.LEFT) {
            listOf(PoseIndex.LEFT_SHOULDER, PoseIndex.LEFT_ELBOW, PoseIndex.LEFT_HIP)
        } else {
            listOf(PoseIndex.RIGHT_SHOULDER, PoseIndex.RIGHT_ELBOW, PoseIndex.RIGHT_HIP)
        }
        return PoseFrame(
            landmarks = frame.landmarks.mapIndexed { i, lm ->
                if (i in indexes) lm.copy(visibility = 0f) else lm
            },
            imageWidth = frame.imageWidth, imageHeight = frame.imageHeight,
            timestampMs = frame.timestampMs,
        )
    }

    // ----- overlay mapping --------------------------------------------------------------------------

    private fun overlayFrame(): PoseFrame = PoseFrame(
        landmarks = List(PoseIndex.COUNT) { i ->
            when (i) {
                PoseIndex.LEFT_KNEE -> Landmark(0.25f, 0.5f, 0.95f)
                PoseIndex.RIGHT_KNEE -> Landmark(0.75f, 0.5f, 0.95f)
                PoseIndex.LEFT_ANKLE -> Landmark(0.25f, 0.9f, 0.2f)
                else -> Landmark(0.5f, 0.5f, 0.95f)
            }
        },
        imageWidth = 480, imageHeight = 640, timestampMs = 0,
    )

    @Test
    fun `points fill the screen and crop the overflow, centred`() {
        // 480x640 picture on a square 1000x1000 screen: scale is 1000/480, so the
        // picture is 1000 wide and 1333 tall, cropped by 167 top and bottom.
        val mapping = OverlayMapping(overlayFrame(), 1000f, 1000f, mirror = false)
        val left = mapping.screenPoint(PoseIndex.LEFT_KNEE)
        assertEquals(250f, left.x, 0.01f)
        assertEquals(500f, left.y, 0.01f)
        val right = mapping.screenPoint(PoseIndex.RIGHT_KNEE)
        assertEquals(750f, right.x, 0.01f)
    }

    @Test
    fun `the front camera drawing is mirrored, the back camera is not`() {
        val front = OverlayMapping(overlayFrame(), 1000f, 1000f, mirror = true)
        assertEquals(750f, front.screenPoint(PoseIndex.LEFT_KNEE).x, 0.01f)
        assertEquals(250f, front.screenPoint(PoseIndex.RIGHT_KNEE).x, 0.01f)
        // Mirroring never moves a point up or down.
        assertEquals(500f, front.screenPoint(PoseIndex.LEFT_KNEE).y, 0.01f)
    }

    @Test
    fun `unseen and missing landmarks are not drawn`() {
        val mapping = OverlayMapping(overlayFrame(), 1000f, 1000f, mirror = false)
        assertTrue(mapping.visible(PoseIndex.LEFT_KNEE))
        assertFalse(mapping.visible(PoseIndex.LEFT_ANKLE))
        assertFalse(mapping.visible(PoseIndex.COUNT + 5))
    }

    @Test
    fun `the gauge centres on one joint or between two, and hides when unseen`() {
        val mapping = OverlayMapping(overlayFrame(), 1000f, 1000f, mirror = false)
        val one = mapping.gaugeCentre(PoseGauge(listOf(PoseIndex.LEFT_KNEE), 0.5f, false))!!
        assertEquals(250f, one.x, 0.01f)
        val between = mapping.gaugeCentre(
            PoseGauge(listOf(PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE), 0.5f, false),
        )!!
        assertEquals(500f, between.x, 0.01f)
        assertNull(mapping.gaugeCentre(PoseGauge(emptyList(), 0.5f, false)))
        assertNull(
            "an unseen anchor hides the ring",
            mapping.gaugeCentre(PoseGauge(listOf(PoseIndex.LEFT_ANKLE), 0.5f, false)),
        )
    }

    @Test
    fun `gauge progress is clamped to the ring`() {
        assertEquals(0f, PoseGauge(emptyList(), -0.5f, false).sweepDegrees, 0f)
        assertEquals(180f, PoseGauge(emptyList(), 0.5f, false).sweepDegrees, 0f)
        assertEquals(360f, PoseGauge(emptyList(), 1.5f, true).sweepDegrees, 0f)
    }
}
