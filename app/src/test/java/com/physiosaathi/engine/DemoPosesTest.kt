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
    private val counted = Exercises.ALL.filter { it.hold == null }

    /** The figure is built in a square 0..1 box, so a square frame keeps the angles true. */
    private fun frame(exercise: ExerciseDefinition, progress: Float): PoseFrame {
        val pose = DemoPoses.poseAt(exercise, progress)
        return PoseFrame(
            landmarks = DemoPoses.landmarks(pose, front = DemoPoses.drawnFromFront(exercise)),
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
                    // horizontal and the leg lifts from -90 away from the floor.
                    Joint.HIP_ABDUCTION ->
                        when {
                        exercise.posture == Posture.LYING_OR_SEATED && exercise.id != "side_lying_leg_raise" -> -90f - posed.thigh
                        else -> posed.thigh
                    }
                    Joint.NECK_TILT -> posed.neck
                    Joint.KNEE_LIFT -> posed.thigh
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
            val sweep = List(12) { 0.0 } + FakePoses.ramp(0.0, 1.0, 12) + List(4) { 1.0 } +
                FakePoses.ramp(1.0, 0.0, 12) + List(4) { 0.0 }
            sweep.forEach { p -> engine.process(frame(exercise, p.toFloat())) }
            assertEquals("${exercise.id}: the demo movement is not a countable rep", 1, engine.summary().reps)
        }
    }

    @Test fun `the demo never shows a form mistake the exercise warns about`() {
        // A figure that leaned too far or bent an elbow would be teaching the patient the very
        // error the session then complains about.
        for (exercise in Exercises.ALL) {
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
        for (exercise in Exercises.ALL) {
            for (p in listOf(0f, 0.5f, 1f)) {
                val pose = DemoPoses.poseAt(exercise, p)
                DemoPoses.landmarks(pose, front = DemoPoses.drawnFromFront(exercise))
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

    @Test fun `in a straight leg raise the leg goes up, and nothing goes through the floor`() {
        fun at(progress: Float) = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.STRAIGHT_LEG_RAISE, progress), front = false)
        val lifted = at(1f)
        assertTrue("the foot is not above the hips", lifted[PoseIndex.LEFT_ANKLE].y < lifted[PoseIndex.LEFT_HIP].y - 0.1f)
        assertTrue("the toes point down", lifted[PoseIndex.LEFT_FOOT_INDEX].y < lifted[PoseIndex.LEFT_HEEL].y)
        for (step in 0..10) {
            val marks = at(step / 10f)
            assertEquals("the hips left the floor", DemoPoses.FLOOR, marks[PoseIndex.LEFT_HIP].y, 0.001f)
            assertEquals("the back left the floor", DemoPoses.FLOOR, marks[PoseIndex.LEFT_SHOULDER].y, 0.001f)
            val lowest = marks.filter { it.visibility > 0f }.maxOf { it.y }
            assertTrue("something is under the floor at $step", lowest <= DemoPoses.FLOOR + 0.03f)
        }
    }

    @Test fun `lying on the side, the body lies down and only the top leg lifts`() {
        fun at(progress: Float) = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.SIDE_LYING_LEG_RAISE, progress), front = true)
        val rest = at(0f)
        val lifted = at(1f)
        for (marks in listOf(rest, lifted)) {
            val hips = marks[PoseIndex.RIGHT_HIP]
            val head = marks[PoseIndex.NOSE]
            assertTrue("the figure is not lying down", kotlin.math.abs(head.x - hips.x) > 3 * kotlin.math.abs(head.y - hips.y))
            assertTrue("one hip is not above the other", marks[PoseIndex.LEFT_HIP].y < hips.y - 0.05f)
            assertTrue("something is under the floor", marks.filter { it.visibility > 0f }.maxOf { it.y } <= DemoPoses.FLOOR + 0.03f)
        }
        assertTrue("the top leg did not lift", lifted[PoseIndex.LEFT_ANKLE].y < rest[PoseIndex.LEFT_ANKLE].y - 0.1f)
        assertEquals("the leg underneath moved", rest[PoseIndex.RIGHT_ANKLE].y, lifted[PoseIndex.RIGHT_ANKLE].y, 0.0001f)
    }

    @Test fun `lying face down, the thigh stays on the floor and the heel comes up`() {
        val rest = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.PRONE_KNEE_BEND, 0f), front = false)
        val bent = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.PRONE_KNEE_BEND, 1f), front = false)
        for (marks in listOf(rest, bent)) {
            assertEquals(DemoPoses.FLOOR, marks[PoseIndex.LEFT_HIP].y, 0.001f)
            assertEquals(DemoPoses.FLOOR, marks[PoseIndex.LEFT_KNEE].y, 0.001f)
        }
        assertTrue("the heel did not come up", bent[PoseIndex.LEFT_HEEL].y < rest[PoseIndex.LEFT_HEEL].y - 0.05f)
    }

    @Test fun `in a knee lift the knee comes up in front, bent, and the other leg stands`() {
        for (exercise in listOf(Exercises.STANDING_KNEE_LIFTS, Exercises.MARCHING_HIGH_KNEES)) {
            fun at(progress: Float) = DemoPoses.landmarks(DemoPoses.poseAt(exercise, progress), DemoPoses.drawnFromFront(exercise))
            val rest = at(0f)
            val lifted = at(1f)
            assertTrue("the knee did not come forward", lifted[PoseIndex.LEFT_KNEE].x > lifted[PoseIndex.LEFT_HIP].x + 0.1f)
            assertTrue("the knee is not bent", lifted[PoseIndex.LEFT_ANKLE].y > lifted[PoseIndex.LEFT_KNEE].y + 0.15f)
            assertTrue("the foot did not leave the floor", lifted[PoseIndex.LEFT_ANKLE].y < rest[PoseIndex.LEFT_ANKLE].y - 0.04f)
            assertEquals("the standing leg moved", rest[PoseIndex.RIGHT_ANKLE].y, lifted[PoseIndex.RIGHT_ANKLE].y, 0.001f)
        }
    }

    @Test fun `in a step jack both arms go up and one foot steps out`() {
        val rest = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.STEP_JACK, 0f), front = true)
        val out = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.STEP_JACK, 1f), front = true)
        for (wrist in listOf(PoseIndex.LEFT_WRIST, PoseIndex.RIGHT_WRIST)) assertTrue(out[wrist].y < rest[wrist].y - 0.2f)
        assertTrue(out[PoseIndex.LEFT_ANKLE].x > rest[PoseIndex.LEFT_ANKLE].x + 0.04f)
    }

    @Test fun `a step jack goes out with one foot and then the other, and each step counts`() {
        fun at(ms: Long) = DemoPoses.landmarks(DemoPoses.poseAtTime(Exercises.STEP_JACK, ms), front = true)
        val rest = at(0)
        val first = at((DemoPoses.CYCLE_MS * 0.42f).toLong())
        val second = at((DemoPoses.CYCLE_MS * 1.42f).toLong())
        assertTrue("the left foot did not step out", first[PoseIndex.LEFT_ANKLE].x > rest[PoseIndex.LEFT_ANKLE].x + 0.04f)
        assertEquals("the right foot moved too", rest[PoseIndex.RIGHT_ANKLE].x, first[PoseIndex.RIGHT_ANKLE].x, 0.002f)
        assertTrue("the right foot did not step out", second[PoseIndex.RIGHT_ANKLE].x < rest[PoseIndex.RIGHT_ANKLE].x - 0.04f)
        assertEquals("the left foot moved too", rest[PoseIndex.LEFT_ANKLE].x, second[PoseIndex.LEFT_ANKLE].x, 0.002f)

        // Nothing jumps when the legs change over, or when the loop starts again.
        for (change in listOf(DemoPoses.CYCLE_MS, DemoPoses.LOOP_MS)) {
            at(change - 1).zip(at(change)).forEach { (a, b) ->
                assertEquals(a.x, b.x, 0.004f)
                assertEquals(a.y, b.y, 0.004f)
            }
        }

        val engine = ExerciseEngine(Exercises.STEP_JACK)
        for (ms in 0L until 2 * DemoPoses.LOOP_MS step 66) engine.process(PoseFrame(at(ms), 1000, 1000, ms), ms)
        assertEquals(4, engine.summary().reps)
    }

    @Test fun `in a jumping jack both feet go out, and leave the floor on the way`() {
        fun at(progress: Float) = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.JUMPING_JACK, progress), front = true)
        fun floor(marks: List<Landmark>) = marks.filter { it.visibility > 0f }.maxOf { it.y }
        val rest = at(0f)
        val out = at(1f)
        assertTrue(out[PoseIndex.LEFT_ANKLE].x > rest[PoseIndex.LEFT_ANKLE].x + 0.03f)
        assertTrue(out[PoseIndex.RIGHT_ANKLE].x < rest[PoseIndex.RIGHT_ANKLE].x - 0.03f)
        for (wrist in listOf(PoseIndex.LEFT_WRIST, PoseIndex.RIGHT_WRIST)) assertTrue(out[wrist].y < rest[wrist].y - 0.2f)
        assertEquals(DemoPoses.FLOOR, floor(rest), 0.001f)
        assertEquals(DemoPoses.FLOOR, floor(out), 0.001f)
        assertTrue("it never jumps", floor(at(0.5f)) < DemoPoses.FLOOR - 0.02f)
    }

    @Test fun `other figures keep to one side`() {
        for (exercise in Exercises.ALL - Exercises.STEP_JACK) {
            assertTrue(exercise.id, (0L until DemoPoses.LOOP_MS step 500).none { DemoPoses.rightLegAt(exercise, it) })
        }
    }

    @Test fun `only the limb being exercised moves in a front view`() {
        val rest = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.SHOULDER_ABDUCTION, 0f), front = true)
        val raised = DemoPoses.landmarks(DemoPoses.poseAt(Exercises.SHOULDER_ABDUCTION, 1f), front = true)
        assertTrue("the raised arm did not move", raised[PoseIndex.LEFT_WRIST].y < rest[PoseIndex.LEFT_WRIST].y - 0.05f)
        assertEquals("the other arm moved", rest[PoseIndex.RIGHT_WRIST].y, raised[PoseIndex.RIGHT_WRIST].y, 0.0001f)
    }

    @Test fun `timed demos still move`() {
        for (exercise in Exercises.ALL.filter { it.hold != null }) {
            val a = DemoPoses.landmarks(DemoPoses.poseAt(exercise, 0f), DemoPoses.drawnFromFront(exercise))
            val b = DemoPoses.landmarks(DemoPoses.poseAt(exercise, 1f), DemoPoses.drawnFromFront(exercise))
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
