package com.physiosaathi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The timed holds: the clock runs only while the camera sees the position being kept.
 *
 * The positions come from the demo figure, so these tests also say that a patient who copies
 * the figure is timed.
 */
class HoldEngineTest {

    private val holds = Exercises.ALL.filter { it.hold != null }

    /** Feeds an engine frames at the app's own pace, and remembers what it last said. */
    private class Camera(val exercise: ExerciseDefinition, side: Side = Side.EITHER) {
        val engine = MovementEngine.of(exercise, side)
        var now = 50_000L
        lateinit var last: EngineUpdate
        var completed = 0

        fun show(frame: PoseFrame?, ms: Long) = apply {
            val until = now + ms
            while (now < until) {
                now += FRAME_MS
                last = engine.process(frame, now)
                if (last.repJustCompleted) completed++
            }
        }

        val hold get() = last.hold!!
    }

    private fun figure(exercise: ExerciseDefinition, progress: Float) = PoseFrame(
        DemoPoses.landmarks(DemoPoses.poseAt(exercise, progress), front = exercise.cameraView == CameraView.FRONT),
        imageWidth = 1000, imageHeight = 1000, timestampMs = 0,
    )

    private fun inPosition(exercise: ExerciseDefinition) = figure(exercise, 1f)
    private fun outOfPosition(exercise: ExerciseDefinition) = figure(exercise, 0f)

    @Test fun `balance and plank are the timed ones, ten seconds each`() {
        assertEquals(setOf("tandem_balance", "single_leg_balance", "plank_hold"), holds.map { it.id }.toSet())
        assertTrue(holds.all { it.hold!!.seconds == 10 && it.cameraCounted })
    }

    @Test fun `copying the figure for the full time counts one hold`() {
        for (exercise in holds) {
            val camera = Camera(exercise).show(outOfPosition(exercise), 1_000)
            assertEquals(exercise.id, HoldStatus.WAITING, camera.hold.status)
            assertNotNull("${exercise.id} does not say what to do", camera.hold.fix)

            camera.show(inPosition(exercise), 9_000)
            assertEquals(exercise.id, HoldStatus.HOLDING, camera.hold.status)
            assertEquals("${exercise.id} counted before the time was up", 0, camera.last.reps)
            assertTrue("${exercise.id} held ${camera.hold.heldMs}", camera.hold.heldMs in 8_000..9_000)

            camera.show(inPosition(exercise), 1_500)
            assertEquals(exercise.id, HoldStatus.DONE, camera.hold.status)
            assertEquals(exercise.id, 1, camera.last.reps)
            assertEquals("${exercise.id} announced more than once", 1, camera.completed)
        }
    }

    @Test fun `coming out of position puts the timer back to zero`() {
        for (exercise in holds) {
            val camera = Camera(exercise).show(inPosition(exercise), 8_000).show(outOfPosition(exercise), 2_000)
            assertEquals(exercise.id, HoldStatus.WAITING, camera.hold.status)
            assertEquals(exercise.id, 0L, camera.hold.heldMs)

            camera.show(inPosition(exercise), 8_000)
            assertEquals("${exercise.id}: two short holds made a long one", 0, camera.last.reps)
            camera.show(inPosition(exercise), 3_000)
            assertEquals(exercise.id, 1, camera.last.reps)
        }
    }

    @Test fun `a flicker of the camera does not lose the hold`() {
        for (exercise in holds) {
            val camera = Camera(exercise).show(inPosition(exercise), 5_000)
            camera.show(null, 400)
            assertEquals(exercise.id, HoldStatus.HOLDING, camera.hold.status)
            assertFalse("the screen still says to step back", camera.last.bodyVisible)
            camera.show(inPosition(exercise), 5_000)
            assertEquals(exercise.id, 1, camera.last.reps)
        }
    }

    @Test fun `the clock does not run while the body cannot be seen`() {
        val plank = Exercises.PLANK_HOLD
        val camera = Camera(plank).show(inPosition(plank), 5_000)
        val before = camera.hold.heldMs
        camera.show(null, 400)
        assertEquals(before, camera.hold.heldMs)
        camera.show(null, 20_000)
        assertEquals("nobody there is nobody holding", 0, camera.last.reps)
        assertEquals(HoldStatus.WAITING, camera.hold.status)
    }

    @Test fun `standing still for a minute is one hold, not six`() {
        val balance = Exercises.SINGLE_LEG_BALANCE
        val camera = Camera(balance).show(inPosition(balance), 60_000)
        assertEquals(1, camera.last.reps)
        assertEquals(HoldStatus.DONE, camera.hold.status)

        camera.show(outOfPosition(balance), 2_000).show(inPosition(balance), 11_000)
        assertEquals(2, camera.last.reps)
    }

    @Test fun `a gap with no frames at all, as when paused or resting, ends the hold`() {
        val balance = Exercises.SINGLE_LEG_BALANCE
        val camera = Camera(balance).show(inPosition(balance), 8_000)
        camera.now += 45_000
        camera.show(inPosition(balance), 3_000)
        assertEquals("the pause was counted as holding", 0, camera.last.reps)
    }

    @Test fun `noise in the picture does not stop a good hold`() {
        val noise = listOf(0f, 0.004f, -0.005f, 0.002f, -0.003f, 0.005f, -0.004f)
        for (exercise in holds) {
            val camera = Camera(exercise)
            val still = inPosition(exercise)
            repeat(180) { n ->
                val shaken = still.landmarks.mapIndexed { i, l ->
                    l.copy(x = l.x + noise[(n + i) % noise.size], y = l.y + noise[(n * 3 + i) % noise.size])
                }
                camera.show(PoseFrame(shaken, 1000, 1000, 0), FRAME_MS)
            }
            assertEquals(exercise.id, 1, camera.last.reps)
        }
    }

    @Test fun `a hold claims no angle and no form warnings`() {
        val plank = Exercises.PLANK_HOLD
        val camera = Camera(plank).show(outOfPosition(plank), 2_000).show(inPosition(plank), 11_000)
        val summary = camera.engine.summary()
        assertEquals(1, summary.reps)
        assertNull(summary.bestAngle)
        assertNull(summary.mostCommonWarning)
        assertNull(camera.last.activeWarning)
    }

    // ---------- What is and is not the position ----------

    /** What the patient is told to put right, or null when the pose passes. */
    private fun fixFor(exercise: ExerciseDefinition, frame: PoseFrame): String? =
        Camera(exercise).show(frame, 1_000).hold.fix?.id

    @Test fun `standing on both feet is not a single-leg balance`() {
        assertEquals("foot_up", fixFor(Exercises.SINGLE_LEG_BALANCE, FakePoses.frontView()))
    }

    @Test fun `either foot may be the one in the air, whichever side the plan names`() {
        val lifted = inPosition(Exercises.SINGLE_LEG_BALANCE)
        val swap = PoseIndex.run {
            mapOf(LEFT_KNEE to RIGHT_KNEE, RIGHT_KNEE to LEFT_KNEE, LEFT_ANKLE to RIGHT_ANKLE, RIGHT_ANKLE to LEFT_ANKLE)
        }
        val other = PoseFrame(lifted.landmarks.indices.map { lifted.landmarks[swap[it] ?: it] }, 1000, 1000, 0)
        for (side in Side.entries) {
            for (frame in listOf(lifted, other)) {
                val camera = Camera(Exercises.SINGLE_LEG_BALANCE, side).show(frame, 1_000)
                assertEquals("$side", HoldStatus.HOLDING, camera.hold.status)
            }
        }
    }

    @Test fun `tipping over sideways is not balancing`() {
        val tipped = FakePoses.frontView(leftLegAngle = 40.0, trunkLean = 30.0)
        assertEquals("lean_sideways", fixFor(Exercises.SINGLE_LEG_BALANCE, tipped))
    }

    @Test fun `feet side by side are not heel to toe`() {
        assertEquals("feet_in_line", fixFor(Exercises.TANDEM_BALANCE, FakePoses.frontView()))
    }

    @Test fun `standing up is not a plank`() {
        assertEquals("plank_level", fixFor(Exercises.PLANK_HOLD, FakePoses.sideViewLegsWithArm(armFromTrunk = 90.0)))
    }

    @Test fun `lying flat is not a plank, though the body is level and straight`() {
        for (arm in listOf(5.0, 175.0)) {
            assertEquals("plank_arms", fixFor(Exercises.PLANK_HOLD, FakePoses.sideViewLegsWithArm(trunkLean = 88.0, armFromTrunk = arm)))
        }
    }

    @Test fun `hips up in the air are not a plank`() {
        assertEquals("plank_straight", fixFor(Exercises.PLANK_HOLD, outOfPosition(Exercises.PLANK_HOLD)))
    }

    @Test fun `a plank on the knees counts too`() {
        val pose = DemoPoses.poseAt(Exercises.PLANK_HOLD, 1f).copy(knee = 100f)
        val frame = PoseFrame(DemoPoses.landmarks(pose, front = false), 1000, 1000, 0)
        assertNull(fixFor(Exercises.PLANK_HOLD, frame))
    }

    @Test fun `a plank is timed when the camera only sees the near side of the body`() {
        val far = PoseIndex.run { setOf(RIGHT_SHOULDER, RIGHT_ELBOW, RIGHT_WRIST, RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE) }
        val seen = inPosition(Exercises.PLANK_HOLD)
        val frame = PoseFrame(seen.landmarks.mapIndexed { i, l -> if (i in far) l.copy(visibility = 0.1f) else l }, 1000, 1000, 0)
        assertEquals(1, Camera(Exercises.PLANK_HOLD).show(frame, 11_000).last.reps)
    }

    private companion object {
        /** Fifteen frames a second. */
        const val FRAME_MS = 66L
    }
}
