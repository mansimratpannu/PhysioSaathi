package com.physiosaathi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The demo figure on the instructions page must show the movement the engine actually counts.
 * These tests measure the drawn figure with the same [JointMeasure] the live session uses, so
 * a demo can never drift away from the thresholds it is meant to be illustrating.
 */
class DemoPosesTest {

    /** The exercises counted by movement. The timed holds have [HoldEngineTest]. */
    private val counted = Exercises.ALL.filter { it.cameraCounted && it.hold == null }

    /** The figure is built in a square 0..1 box, so a square frame keeps the angles true. */
    private fun frame(exercise: ExerciseDefinition, progress: Float): PoseFrame {
        val pose = DemoPoses.poseAt(exercise, progress)
        return PoseFrame(
            landmarks = DemoPoses.landmarks(pose, front = exercise.cameraView == CameraView.FRONT),
            imageWidth = 1000,
            imageHeight = 1000,
            timestampMs = 0,
        )
    }

    private fun measure(exercise: ExerciseDefinition, progress: Float): Float =
        JointMeasure.measure(frame(exercise, progress), exercise.primaryAngle, BodySide.LEFT)

    private fun counter(exercise: ExerciseDefinition) =
        RepCounter(exercise.direction, exercise.restAngle, exercise.targetAngle)

    @Test fun `every demo starts in the resting position the engine recognises`() {
        for (exercise in counted) {
            val angle = measure(exercise, 0f)
            assertTrue(
                "${exercise.id} starts at $angle, which the engine does not call resting " +
                    "(rest is ${exercise.restAngle})",
                counter(exercise).isAtRest(angle),
            )
        }
    }

    @Test fun `every demo reaches past the target angle, but not absurdly far`() {
        for (exercise in counted) {
            val angle = measure(exercise, 1f)
            assertTrue(
                "${exercise.id} only reaches $angle, short of its target ${exercise.targetAngle}",
                counter(exercise).isAtTarget(angle),
            )
            // Deliberately a little past the threshold so that copying the figure counts. A
            // demo that went far beyond would ask the patient for more than the doctor did.
            val span = kotlin.math.abs(exercise.targetAngle - exercise.restAngle)
            val past = kotlin.math.abs(angle - exercise.targetAngle)
            assertTrue(
                "${exercise.id} overshoots its target by $past degrees, over half the movement",
                past <= span * 0.5f,
            )
        }
    }

    @Test fun `what is drawn is what the engine would read`() {
        // Camera-counted only: tap-only demos illustrate, they do not claim
        // the camera reads them.
        for (exercise in counted) {
            for (p in listOf(0f, 0.5f, 1f)) {
                val posed = DemoPoses.poseAt(exercise, p)
                val expected = when (exercise.primaryAngle) {
                    Joint.KNEE -> posed.knee
                    Joint.ANKLE_FLEX -> posed.ankleFlex
                    Joint.SHOULDER_ABDUCTION -> posed.arm
                    // Standing, thigh-from-down is the hip angle. Lying, the trunk is
                    // horizontal, so the leg-against-trunk angle is thigh + 90.
                    Joint.HIP_ABDUCTION ->
                        when {
                        exercise.id in setOf("standing_knee_lifts", "marching_high_knees") -> posed.thigh / 1.02f
                        exercise.posture == Posture.LYING_OR_SEATED && exercise.id != "side_lying_leg_raise" -> posed.thigh + 90f
                        else -> posed.thigh
                    }
                    Joint.NECK_TILT -> posed.neck
                    else -> continue
                }
                assertEquals("${exercise.id} at $p", expected, measure(exercise, p), TOLERANCE)
            }
        }
    }

    @Test fun `a demo repetition would be counted by the engine`() {
        // The strongest check available: play the figure through the engine, exactly as if the
        // patient had copied it perfectly in front of the camera. One rep must be counted.
        for (exercise in counted) {
            val side = if (exercise.oneSided) Side.LEFT else exercise.side
            val engine = ExerciseEngine(exercise, requestedSide = side)
            // Down and back up, with a pause at each end, like DemoPoses.progressAt does.
            val sweep = FakePoses.ramp(0.0, 1.0, 12) + List(4) { 1.0 } +
                FakePoses.ramp(1.0, 0.0, 12) + List(4) { 0.0 }
            sweep.forEach { p -> engine.process(frame(exercise, p.toFloat())) }
            assertEquals("${exercise.id}: the demo movement is not a countable rep", 1, engine.summary().reps)
        }
    }

    @Test fun `the demo never shows a form mistake the exercise warns about`() {
        // A figure that leaned too far or bent an elbow would be teaching the patient the very
        // error the session then complains about.
        for (exercise in Exercises.KNOWN) {
            for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val f = frame(exercise, p)
                for (check in exercise.formChecks) {
                    if (!JointMeasure.canMeasure(f, check.joint, BodySide.LEFT)) continue
                    val value = JointMeasure.measure(f, check.joint, BodySide.LEFT)
                    assertTrue(
                        "${exercise.id} at $p breaks its own rule ${check.id} (measured $value)",
                        !check.fails(value),
                    )
                }
            }
        }
    }

    @Test fun `the whole figure stays inside the drawing`() {
        for (exercise in Exercises.KNOWN) {
            for (p in listOf(0f, 0.5f, 1f)) {
                val pose = DemoPoses.poseAt(exercise, p)
                DemoPoses.landmarks(pose, front = exercise.cameraView == CameraView.FRONT)
                    .filter { it.visibility > 0f }
                    .forEach {
                        assertTrue("${exercise.id} at $p draws x=${it.x} outside the box", it.x in -0.02f..1.02f)
                        assertTrue("${exercise.id} at $p draws y=${it.y} outside the box", it.y in -0.02f..1.02f)
                    }
            }
        }
    }

    @Test fun `a standing figure keeps its feet on the floor`() {
        val pose = DemoPoses.poseAt(Exercises.MINI_SQUAT, 1f)
        val marks = DemoPoses.landmarks(pose, front = false)
        val lowest = listOf(
            PoseIndex.LEFT_HEEL, PoseIndex.LEFT_FOOT_INDEX, PoseIndex.LEFT_ANKLE,
        ).maxOf { marks[it].y }
        assertEquals(DemoPoses.FLOOR, lowest, 0.001f)
    }

    @Test fun `a heel raise lifts the body instead of pushing the foot through the floor`() {
        val down = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.CALF_RAISE, 0f), front = false)
        val up = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.CALF_RAISE, 1f), front = false)
        // The toes stay down, the heel comes up, and the hips rise with it.
        assertEquals(DemoPoses.FLOOR, maxOf(up[PoseIndex.LEFT_FOOT_INDEX].y, up[PoseIndex.LEFT_HEEL].y), 0.001f)
        assertTrue("the heel did not come up", up[PoseIndex.LEFT_HEEL].y < down[PoseIndex.LEFT_HEEL].y)
        assertTrue("the body did not rise", up[PoseIndex.LEFT_HIP].y < down[PoseIndex.LEFT_HIP].y)
    }

    @Test fun `a seated figure stays on the chair`() {
        for (exercise in listOf(Exercises.SEATED_KNEE_EXTENSION, Exercises.HEEL_SLIDE, Exercises.ANKLE_PUMP)) {
            for (p in listOf(0f, 1f)) {
                val marks = DemoPoses.landmarks(DemoPoses.poseAt(exercise, p), front = false)
                assertEquals("${exercise.id} left the chair", DemoPoses.SEAT_HEIGHT, marks[PoseIndex.LEFT_HIP].y, 0.001f)
            }
        }
    }

    @Test fun `a squat sinks and stands up again`() {
        val standing = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.MINI_SQUAT, 0f), front = false)
        val bent = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.MINI_SQUAT, 1f), front = false)
        assertTrue("the hips did not go down", bent[PoseIndex.LEFT_HIP].y > standing[PoseIndex.LEFT_HIP].y)
    }

    @Test fun `in a front view the two sides are drawn apart, in a side view they overlap`() {
        val front = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.SHOULDER_ABDUCTION, 0f), front = true)
        val side = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.MINI_SQUAT, 0f), front = false)
        assertTrue(front[PoseIndex.LEFT_SHOULDER].x > front[PoseIndex.RIGHT_SHOULDER].x + 0.05f)
        assertEquals(side[PoseIndex.LEFT_SHOULDER].x, side[PoseIndex.RIGHT_SHOULDER].x, 0.0001f)
    }

    @Test fun `in a glute bridge the shoulders and feet stay down and the hips rise`() {
        val down = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.GLUTE_BRIDGE, 0f), front = false)
        val up = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.GLUTE_BRIDGE, 1f), front = false)
        for (marks in listOf(down, up)) {
            assertEquals("shoulders off the floor", marks[PoseIndex.LEFT_ANKLE].y, marks[PoseIndex.LEFT_SHOULDER].y, 0.03f)
            assertTrue("knees below the hips", marks[PoseIndex.LEFT_KNEE].y < marks[PoseIndex.LEFT_HIP].y)
        }
        assertTrue("the hips did not rise", up[PoseIndex.LEFT_HIP].y < down[PoseIndex.LEFT_HIP].y - 0.04f)
    }

    @Test fun `only the limb being exercised moves in a front view`() {
        val rest = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.SHOULDER_ABDUCTION, 0f), front = true)
        val raised = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.SHOULDER_ABDUCTION, 1f), front = true)
        assertTrue("the raised arm did not move", raised[PoseIndex.LEFT_WRIST].y < rest[PoseIndex.LEFT_WRIST].y - 0.05f)
        assertEquals("the other arm moved", rest[PoseIndex.RIGHT_WRIST].y, raised[PoseIndex.RIGHT_WRIST].y, 0.0001f)
    }

    @Test fun `tap-counted and timed demos still move`() {
        for (exercise in Exercises.KNOWN.filter { !it.cameraCounted || it.hold != null }) {
            val a = DemoPoses.landmarks(DemoPoses.poseAt(exercise, 0f), exercise.cameraView == CameraView.FRONT)
            val b = DemoPoses.landmarks(DemoPoses.poseAt(exercise, 1f), exercise.cameraView == CameraView.FRONT)
            val moved = a.zip(b).any { (x, y) -> kotlin.math.abs(x.x - y.x) + kotlin.math.abs(x.y - y.y) > 0.01f }
            assertTrue("${exercise.id} demo does not move", moved)
        }
    }

    // ---------- Timing ----------

    @Test fun `the demo rests, moves to the target, holds and comes back`() {
        assertEquals(0f, DemoPoses.progressAt(0), 0.01f)
        assertEquals(1f, DemoPoses.progressAt((DemoPoses.CYCLE_MS * 0.42f).toLong()), 0.01f)
        assertEquals(0f, DemoPoses.progressAt((DemoPoses.CYCLE_MS * 0.95f).toLong()), 0.01f)
        // Halfway through the downward move it is somewhere in between, not at either end.
        val middle = DemoPoses.progressAt((DemoPoses.CYCLE_MS * 0.175f).toLong())
        assertTrue("middle of the movement was $middle", middle > 0.2f && middle < 0.8f)
    }

    @Test fun `the demo loops and never leaves 0 to 1`() {
        for (ms in 0L until DemoPoses.CYCLE_MS * 3 step 37) {
            val p = DemoPoses.progressAt(ms)
            assertTrue("progress $p at $ms", p in 0f..1f)
        }
        assertEquals(DemoPoses.progressAt(123), DemoPoses.progressAt(123 + DemoPoses.CYCLE_MS), 0.0001f)
    }

    private companion object {
        /**
         * In a front view the shoulders are a little wider than the hips, so the line the arm
         * angle is measured from tilts by about three degrees - the same small offset the
         * recorded test poses have.
         */
        const val TOLERANCE = 4.5f
    }
}
