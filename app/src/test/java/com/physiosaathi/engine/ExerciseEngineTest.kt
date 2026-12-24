package com.physiosaathi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseEngineTest {

    private fun ExerciseEngine.run(frames: List<PoseFrame>): List<EngineUpdate> = frames.map(::process)

    // ---------- Joint measurements on fake poses ----------

    @Test fun `knee angle is measured correctly on a side view`() {
        val frame = FakePoses.sideViewLegs(kneeAngle = 130.0)
        assertEquals(130f, JointMeasure.measure(frame, Joint.KNEE, BodySide.LEFT), 0.5f)
    }

    @Test fun `trunk lean is measured`() {
        val frame = FakePoses.sideViewLegs(kneeAngle = 170.0, trunkLean = 50.0)
        assertEquals(50f, JointMeasure.measure(frame, Joint.TRUNK_LEAN, BodySide.LEFT), 0.5f)
    }

    @Test fun `shoulder abduction and elbow are measured`() {
        val frame = FakePoses.frontView(leftArmAngle = 90.0, elbowBend = 40.0)
        // The angle is measured from the side of the torso (hip → shoulder). In the fake body the
        // shoulders are 10 px wider than the hips over a 160 px trunk, so that line tilts by atan(10/160).
        val torsoTilt = Math.toDegrees(kotlin.math.atan(10.0 / 160.0)).toFloat()
        assertEquals(90f + torsoTilt, JointMeasure.measure(frame, Joint.SHOULDER_ABDUCTION, BodySide.LEFT), 0.5f)
        assertEquals(140f, JointMeasure.measure(frame, Joint.ELBOW, BodySide.LEFT), 0.5f)
    }

    @Test fun `hip abduction is measured against the trunk`() {
        val frame = FakePoses.frontView(leftLegAngle = 30.0)
        assertEquals(30f, JointMeasure.measure(frame, Joint.HIP_ABDUCTION, BodySide.LEFT), 0.5f)
    }

    @Test fun `knee past toes is positive only when the knee is in front of the toes`() {
        val normal = FakePoses.sideViewLegs(kneeAngle = 150.0)
        val forward = FakePoses.sideViewLegs(kneeAngle = 130.0, kneeForwardShift = 20.0)
        assertTrue(JointMeasure.measure(normal, Joint.KNEE_PAST_TOES, BodySide.LEFT) < 15f)
        assertTrue(JointMeasure.measure(forward, Joint.KNEE_PAST_TOES, BodySide.LEFT) > 15f)
    }

    // ---------- Full engine on recorded sequences ----------

    @Test fun `mini squat - five good reps`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val frames = FakePoses.repAngles(172.0, 130.0, reps = 5).map { FakePoses.sideViewLegs(it) }
        val updates = engine.run(frames)
        assertEquals(5, updates.last().reps)
        assertEquals(0, updates.last().repsWithWarning)
        assertEquals(5, updates.count { it.repJustCompleted })
        assertNull(engine.summary().mostCommonWarning)
    }

    @Test fun `mini squat - leaning forward is a rep with a warning`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        // Good rep, then two reps leaning 60° forward, then a good rep.
        val good = FakePoses.repAngles(172.0, 130.0, reps = 1).map { FakePoses.sideViewLegs(it) }
        val leaning = FakePoses.repAngles(172.0, 130.0, reps = 2).map { a ->
            // lean grows with the bend, like a real person folding forward
            FakePoses.sideViewLegs(a, trunkLean = if (a < 158) 60.0 else 10.0)
        }
        val updates = engine.run(good + leaning + good)
        val summary = engine.summary()
        assertEquals(4, summary.reps)
        assertEquals(2, summary.repsWithWarning)
        assertEquals("lean_forward", summary.mostCommonWarning)
        assertTrue(updates.any { it.activeWarning?.id == "lean_forward" })
    }

    @Test fun `mini squat - knee too far forward is detected`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val frames = FakePoses.repAngles(172.0, 128.0, reps = 2).map { a ->
            FakePoses.sideViewLegs(a, kneeForwardShift = if (a < 150) 25.0 else 0.0)
        }
        engine.run(frames)
        assertEquals(2, engine.summary().reps)
        assertEquals(2, engine.summary().warningCounts["knee_forward"])
    }

    @Test fun `no warning while standing still at rest`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        // Standing (knee 172°) but leaning a lot: not moving, so no warning.
        val updates = engine.run(List(30) { FakePoses.sideViewLegs(172.0, trunkLean = 60.0) })
        assertTrue(updates.all { it.activeWarning == null })
    }

    @Test fun `low visibility frames show step back and do not count`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val hidden = FakePoses.repAngles(172.0, 130.0, reps = 3).map { FakePoses.sideViewLegs(it, visibility = 0.2f) }
        val updates = engine.run(hidden)
        assertTrue(updates.none { it.bodyVisible })
        assertEquals(0, updates.last().reps)
    }

    @Test fun `no person at all is handled`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val u = engine.process(null)
        assertFalse(u.bodyVisible)
        assertNull(u.primaryAngle)
    }

    @Test fun `body briefly out of view mid-rep still finishes the rep`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val down = FakePoses.ramp(172.0, 130.0, 10).map { FakePoses.sideViewLegs(it) }
        val gone = List(5) { FakePoses.sideViewLegs(130.0, visibility = 0.1f) }
        val up = (FakePoses.ramp(130.0, 172.0, 10) + List(4) { 172.0 }).map { FakePoses.sideViewLegs(it) }
        engine.run(down + gone + up)
        assertEquals(1, engine.summary().reps)
    }

    @Test fun `seated knee extension counts reps`() {
        val engine = ExerciseEngine(Exercises.SEATED_KNEE_EXTENSION, requestedSide = Side.RIGHT)
        engine.run(FakePoses.repAngles(90.0, 170.0, reps = 4).map { FakePoses.seated(it) })
        assertEquals(4, engine.summary().reps)
        assertEquals(0, engine.summary().repsWithWarning)
    }

    @Test fun `shoulder abduction - bent elbow gives a warning`() {
        val engine = ExerciseEngine(Exercises.SHOULDER_ABDUCTION, requestedSide = Side.LEFT)
        val straight = FakePoses.repAngles(10.0, 95.0, reps = 2).map { FakePoses.frontView(leftArmAngle = it) }
        val bent = FakePoses.repAngles(10.0, 95.0, reps = 1).map { FakePoses.frontView(leftArmAngle = it, elbowBend = 60.0) }
        engine.run(straight + bent)
        val s = engine.summary()
        assertEquals(3, s.reps)
        assertEquals(1, s.repsWithWarning)
        assertEquals("bend_elbow", s.mostCommonWarning)
    }

    @Test fun `hip abduction - leaning away cannot fake a rep`() {
        // Leg only lifted 30° but trunk leaning 20° towards the standing leg: real hip angle is 10°.
        val engine = ExerciseEngine(Exercises.HIP_ABDUCTION, requestedSide = Side.LEFT)
        engine.run(FakePoses.repAngles(2.0, 30.0, reps = 2).map { a ->
            FakePoses.frontView(leftLegAngle = a, trunkLean = if (a > 12) -20.0 else 0.0)
        })
        assertEquals(0, engine.summary().reps)
    }

    @Test fun `shoulder abduction on the other side does not count`() {
        // Patient set up the RIGHT arm, but raises the LEFT one: no reps.
        val engine = ExerciseEngine(Exercises.SHOULDER_ABDUCTION, requestedSide = Side.RIGHT)
        engine.run(FakePoses.repAngles(10.0, 95.0, reps = 2).map { FakePoses.frontView(leftArmAngle = it) })
        assertEquals(0, engine.summary().reps)
    }

    @Test fun `hip abduction counts reps and catches leaning sideways`() {
        val engine = ExerciseEngine(Exercises.HIP_ABDUCTION, requestedSide = Side.LEFT)
        val good = FakePoses.repAngles(2.0, 35.0, reps = 2).map { FakePoses.frontView(leftLegAngle = it) }
        // Compensating: the patient leans 20° towards the standing leg and swings the leg higher (50°).
        // The engine measures the leg against the TRUNK, so leaning cannot fake a rep:
        // 50° - 20° lean = 30° real hip angle, which still passes the 25° target, with a warning.
        val leaning = FakePoses.repAngles(2.0, 50.0, reps = 1).map { a ->
            FakePoses.frontView(leftLegAngle = a, trunkLean = if (a > 12) -20.0 else 0.0)
        }
        engine.run(good + leaning)
        val s = engine.summary()
        assertEquals(3, s.reps)
        assertEquals(1, s.repsWithWarning)
        assertEquals("lean_sideways", s.mostCommonWarning)
    }

    @Test fun `noisy squat recording still counts correctly`() {
        // Real landmarks jitter. Add +-4° deterministic noise to every frame.
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val noise = listOf(0.0, 3.5, -4.0, 2.0, -1.5, 4.0, -3.0, 1.0)
        val frames = FakePoses.repAngles(172.0, 128.0, reps = 6, stepsPerHalf = 12)
            .mapIndexed { i, a -> FakePoses.sideViewLegs(a + noise[i % noise.size]) }
        engine.run(frames)
        assertEquals(6, engine.summary().reps)
    }

    @Test fun `every built-in exercise has valid thresholds and unique id`() {
        val ids = Exercises.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        Exercises.ALL.forEach { def ->
            // Constructing a counter checks the threshold order.
            RepCounter(def.direction, def.restAngle, def.targetAngle)
            assertEquals(def, Exercises.byId(def.id))
        }
    }

    // The resting positions below are typical of what the pose model reported between the
    // labelled repetitions of REHAB24-6. The first limits were stricter and missed those reps.

    @Test fun `wall push-ups count when straight arms read as slightly bent`() {
        val engine = ExerciseEngine(Exercises.WALL_PUSH_UP, Side.LEFT)
        engine.run(
            FakePoses.repAngles(156.0, 90.0, reps = 5, holdFrames = 6)
                .map { FakePoses.frontView(leftArmAngle = 60.0, elbowBend = 180.0 - it) },
        )
        assertEquals(5, engine.summary().reps)
    }

    @Test fun `mini lunges count when the front leg does not read as fully straight`() {
        val engine = ExerciseEngine(Exercises.MINI_LUNGE, Side.LEFT)
        engine.run(FakePoses.repAngles(146.0, 110.0, reps = 5, holdFrames = 6).map { FakePoses.sideViewLegs(it) })
        assertEquals(5, engine.summary().reps)
    }

    @Test fun `wall arm slides count when the hands come back to shoulder height`() {
        val engine = ExerciseEngine(Exercises.WALL_ARM_SLIDES, Side.LEFT)
        engine.run(
            FakePoses.repAngles(75.0, 140.0, reps = 5, holdFrames = 6).map { FakePoses.frontView(leftArmAngle = it) },
        )
        assertEquals(5, engine.summary().reps)
    }

    // ---------- Range of motion ----------

    @Test fun `best angle for a bending exercise is the deepest bend`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        engine.run(FakePoses.repAngles(172.0, 130.0, reps = 2).map { FakePoses.sideViewLegs(it) })
        engine.run(FakePoses.repAngles(172.0, 118.0, reps = 1).map { FakePoses.sideViewLegs(it) })
        assertEquals(118f, engine.summary().bestAngle!!, 3f)
    }

    @Test fun `best angle for a raising exercise is the highest raise`() {
        val engine = ExerciseEngine(Exercises.SHOULDER_ABDUCTION, Side.LEFT)
        engine.run(FakePoses.repAngles(15.0, 85.0, reps = 1).map { FakePoses.frontView(leftArmAngle = it) })
        engine.run(FakePoses.repAngles(15.0, 100.0, reps = 1).map { FakePoses.frontView(leftArmAngle = it) })
        assertTrue(engine.summary().bestAngle!! > 95f)
    }

    @Test fun `standing still afterwards never beats the deepest bend`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        engine.run(FakePoses.repAngles(172.0, 125.0, reps = 1).map { FakePoses.sideViewLegs(it) })
        engine.run(List(60) { FakePoses.sideViewLegs(175.0) })   // stand upright for a long while
        assertEquals(125f, engine.summary().bestAngle!!, 3f)
    }

    @Test fun `best angle is null when the body was never seen`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        repeat(5) { engine.process(null) }
        assertNull(engine.summary().bestAngle)
    }


    // ---------- The live gauge ----------

    @Test fun `the side the angle was measured on is reported`() {
        val engine = ExerciseEngine(Exercises.SHOULDER_ABDUCTION, Side.LEFT)
        val updates = engine.run(listOf(FakePoses.frontView(leftArmAngle = 45.0)))
        assertEquals(BodySide.LEFT, updates.last().measuredSide)
    }

    @Test fun `no side is reported when the body is not seen`() {
        val engine = ExerciseEngine(Exercises.MINI_SQUAT)
        val update = engine.process(null)
        assertFalse(update.bodyVisible)
        assertNull(update.measuredSide)
        assertNull(update.primaryAngle)
    }

    @Test fun `the gauge is anchored on the joint the angle is measured at`() {
        assertEquals(listOf(PoseIndex.LEFT_KNEE), JointMeasure.gaugeAnchor(Joint.KNEE, BodySide.LEFT))
        assertEquals(listOf(PoseIndex.RIGHT_KNEE), JointMeasure.gaugeAnchor(Joint.KNEE, BodySide.RIGHT))
        assertEquals(listOf(PoseIndex.LEFT_ELBOW), JointMeasure.gaugeAnchor(Joint.ELBOW, BodySide.LEFT))
        assertEquals(listOf(PoseIndex.RIGHT_SHOULDER), JointMeasure.gaugeAnchor(Joint.SHOULDER_ABDUCTION, BodySide.RIGHT))
        assertEquals(listOf(PoseIndex.LEFT_HIP), JointMeasure.gaugeAnchor(Joint.HIP_ABDUCTION, BodySide.LEFT))
    }

    @Test fun `the trunk gauge sits between both hips`() {
        // The trunk angle is measured between two lines, not at one point, so it has no vertex.
        assertEquals(listOf(PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP), JointMeasure.gaugeAnchor(Joint.TRUNK_LEAN, BodySide.LEFT))
    }

    @Test fun `every exercise has a gauge anchor the engine can actually see`() {
        // If an exercise measured a joint whose anchor was never visible, its ring would never
        // be drawn. The anchor must be one of the landmarks the measurement itself needs.
        for (exercise in Exercises.ALL) {
            for (side in BodySide.entries) {
                val needed = JointMeasure.landmarksFor(exercise.primaryAngle, side)
                val anchor = JointMeasure.gaugeAnchor(exercise.primaryAngle, side)
                assertTrue(
                    "${exercise.id} on $side: anchor $anchor is not among $needed",
                    needed.containsAll(anchor),
                )
            }
        }
    }

    // ---------- The exercises added in M9 ----------

    @Test fun `ankle angle is measured on a side view`() {
        val flat = FakePoses.sideViewAnkle(ankleAngle = 100.0)
        val toesUp = FakePoses.sideViewAnkle(ankleAngle = 80.0)
        assertEquals(100f, JointMeasure.measure(flat, Joint.ANKLE_FLEX, BodySide.LEFT), 0.5f)
        assertEquals(80f, JointMeasure.measure(toesUp, Joint.ANKLE_FLEX, BodySide.LEFT), 0.5f)
    }

    @Test fun `neck tilt is measured against the trunk, not the picture`() {
        // Head tilted 30 degrees while the whole body also leans 20: the NECK has still moved 30.
        val frame = FakePoses.frontView(trunkLean = 20.0, neckTilt = 30.0)
        assertEquals(30f, JointMeasure.measure(frame, Joint.NECK_TILT, BodySide.LEFT), 0.5f)
        // Leaning the body alone is not a neck movement at all.
        val leaningOnly = FakePoses.frontView(trunkLean = 25.0)
        assertEquals(0f, JointMeasure.measure(leaningOnly, Joint.NECK_TILT, BodySide.LEFT), 0.5f)
    }

    @Test fun `heel slide counts reps`() {
        val engine = ExerciseEngine(Exercises.HEEL_SLIDE, requestedSide = Side.LEFT)
        engine.run(FakePoses.repAngles(172.0, 108.0, reps = 4).map { FakePoses.seated(it) })
        val s = engine.summary()
        assertEquals(4, s.reps)
        assertEquals(0, s.repsWithWarning)
    }

    @Test fun `heel slide - a half slide does not count`() {
        val engine = ExerciseEngine(Exercises.HEEL_SLIDE, requestedSide = Side.LEFT)
        // Knee only bent to 130 degrees: short of the 115 degree target.
        engine.run(FakePoses.repAngles(172.0, 130.0, reps = 3).map { FakePoses.seated(it) })
        assertEquals(0, engine.summary().reps)
    }

    @Test fun `sit to stand counts reps`() {
        val engine = ExerciseEngine(Exercises.SIT_TO_STAND)
        engine.run(FakePoses.repAngles(100.0, 172.0, reps = 5).map { FakePoses.sideViewLegs(it) })
        assertEquals(5, engine.summary().reps)
    }

    @Test fun `sit to stand - folding right over is a warning`() {
        val engine = ExerciseEngine(Exercises.SIT_TO_STAND)
        val good = FakePoses.repAngles(100.0, 172.0, reps = 1).map { FakePoses.sideViewLegs(it) }
        // Leaning forward to rise is allowed up to 50 degrees; this patient folds to 65.
        val folded = FakePoses.repAngles(100.0, 172.0, reps = 1).map { a ->
            FakePoses.sideViewLegs(a, trunkLean = if (a < 160) 65.0 else 5.0)
        }
        engine.run(good + folded)
        val s = engine.summary()
        assertEquals(2, s.reps)
        assertEquals(1, s.repsWithWarning)
        assertEquals("lean_forward", s.mostCommonWarning)
    }

    @Test fun `ankle pumps count reps`() {
        val engine = ExerciseEngine(Exercises.ANKLE_PUMP, requestedSide = Side.RIGHT)
        engine.run(FakePoses.repAngles(103.0, 80.0, reps = 6).map { FakePoses.sideViewAnkle(it) })
        val s = engine.summary()
        assertEquals(6, s.reps)
        assertEquals(0, s.repsWithWarning)
    }

    @Test fun `calf raise counts reps and measures the best height`() {
        val engine = ExerciseEngine(Exercises.CALF_RAISE)
        engine.run((standing(102.0) + FakePoses.repAngles(102.0, 140.0, reps = 3)).map { FakePoses.sideViewAnkle(it) })
        val s = engine.summary()
        assertEquals(3, s.reps)
        assertTrue("best angle was ${s.bestAngle}", s.bestAngle!! > 135f)
    }

    /** A second of standing still before the first repetition, as after the countdown. */
    private fun standing(ankle: Double) = List(15) { ankle }

    @Test fun `calf raise counts wherever the patient's own flat foot reads`() {
        // With a fixed "foot flat below 105" limit, every one of these but the first counted nothing.
        for (flat in listOf(98.0, 108.0, 118.0, 128.0)) {
            val engine = ExerciseEngine(Exercises.CALF_RAISE)
            val jitter = listOf(1.5, -2.0, 0.5, -1.0, 2.0)
            engine.run(
                (standing(flat) + FakePoses.repAngles(flat, flat + 25, reps = 5))
                    .mapIndexed { i, a -> FakePoses.sideViewAnkle(a + jitter[i % jitter.size]) },
            )
            assertEquals("foot flat at $flat", 5, engine.summary().reps)
        }
    }

    @Test fun `calf raise - barely lifting the heels, or standing still, is not a rep`() {
        val engine = ExerciseEngine(Exercises.CALF_RAISE)
        engine.run((standing(118.0) + FakePoses.repAngles(118.0, 127.0, reps = 4) + List(200) { 118.0 }).map { FakePoses.sideViewAnkle(it) })
        assertEquals(0, engine.summary().reps)
    }

    @Test fun `calf raise - counting comes back by itself after the phone is moved`() {
        val engine = ExerciseEngine(Exercises.CALF_RAISE)
        engine.run((standing(100.0) + FakePoses.repAngles(100.0, 125.0, reps = 2)).map { FakePoses.sideViewAnkle(it) })
        assertEquals(2, engine.summary().reps)
        // The same flat foot now reads 122, which looks like being up on the toes.
        engine.run(List(170) { FakePoses.sideViewAnkle(122.0) })
        assertEquals("standing still was counted", 2, engine.summary().reps)
        engine.run(FakePoses.repAngles(122.0, 147.0, reps = 3).map { FakePoses.sideViewAnkle(it) })
        assertEquals(5, engine.summary().reps)
    }

    @Test fun `calf raise - the ring is full exactly when the rep counts`() {
        val engine = ExerciseEngine(Exercises.CALF_RAISE)
        assertNull("no ring before the resting angle is known", engine.process(FakePoses.sideViewAnkle(118.0)).progress)
        assertEquals(0f, engine.run(standing(118.0).map { FakePoses.sideViewAnkle(it) }).last().progress!!, 0.01f)
        assertEquals(1f, engine.run(List(8) { FakePoses.sideViewAnkle(140.0) }).last().progress!!, 0.01f)
    }

    // ---------- Step jack: arms and legs together ----------

    /** [out] is how far the left leg steps to the side, in degrees. */
    private fun jack(leftArm: Double, rightArm: Double, out: Double) =
        FakePoses.repAngles(0.0, 1.0, reps = 3).map {
            FakePoses.frontView(leftArmAngle = 12 + (leftArm - 12) * it, rightArmAngle = 12 + (rightArm - 12) * it, leftLegAngle = 2 + (out - 2) * it)
        }

    @Test fun `step jack counts when both arms go up and a foot steps out`() {
        val engine = ExerciseEngine(Exercises.STEP_JACK)
        val updates = engine.run(jack(leftArm = 140.0, rightArm = 140.0, out = 20.0))
        assertEquals(3, updates.last().reps)
        assertTrue("a good rep was corrected", updates.all { it.missingRes == null })
    }

    @Test fun `step jack - one arm, or no step, is not a rep, and says what is missing`() {
        val arms = com.physiosaathi.R.string.move_both_arms
        val foot = com.physiosaathi.R.string.move_foot_out
        val cases = listOf(
            Triple("left arm only", jack(140.0, 12.0, 2.0), arms),
            Triple("right arm only", jack(12.0, 140.0, 2.0), arms),
            Triple("one arm and the step", jack(140.0, 12.0, 20.0), arms),
            Triple("both arms, no step", jack(140.0, 140.0, 2.0), foot),
            Triple("the step, no arms", jack(12.0, 12.0, 20.0), arms),
        )
        for ((name, frames, message) in cases) {
            val updates = ExerciseEngine(Exercises.STEP_JACK).run(frames)
            assertEquals(name, 0, updates.last().reps)
            assertTrue(name, updates.any { it.missingRes == message })
        }
    }

    // ---------- Jumping jack ----------

    /** Jumping at [perSecond], seen 15 times a second, with the arms [armsLate] seconds behind the feet. */
    private fun jumping(perSecond: Double, seconds: Int, armsLate: Double = 0.0): List<PoseFrame> {
        fun out(t: Double) = (0.5 - 0.5 * Math.cos(2 * Math.PI * perSecond * t.coerceAtLeast(0.0))).toFloat()
        return List(seconds * 15) { i ->
            val t = i / 15.0
            val pose = DemoPoses.poseAt(Exercises.JUMPING_JACK, out(t))
                .copy(arm = DemoPoses.poseAt(Exercises.JUMPING_JACK, out(t - armsLate)).arm)
            PoseFrame(DemoPoses.landmarks(pose, front = true), 1000, 1000, i * 66L)
        }
    }

    @Test fun `jumping jacks are counted at the speed they are done`() {
        for (perSecond in listOf(0.5, 0.8, 1.0)) {
            for (late in listOf(0.0, 0.07)) {
                val engine = ExerciseEngine(Exercises.JUMPING_JACK)
                engine.run(jumping(perSecond, seconds = 20, armsLate = late) + List(5) { jumping(1.0, 1).first() })
                assertEquals("$perSecond a second, arms $late late", (20 * perSecond).toInt(), engine.summary().reps)
            }
        }
    }

    @Test fun `a jumping jack needs both arms and the feet`() {
        val arms = com.physiosaathi.R.string.move_both_arms
        val feet = com.physiosaathi.R.string.move_feet_apart
        for ((frames, message) in listOf(jack(140.0, 12.0, 20.0) to arms, jack(140.0, 140.0, 2.0) to feet)) {
            val updates = ExerciseEngine(Exercises.JUMPING_JACK).run(frames)
            assertEquals(0, updates.last().reps)
            assertTrue(updates.any { it.missingRes == message })
        }
    }

    // ---------- Knee lifts ----------

    @Test fun `knee lifts count a knee lifted forwards, seen from the front`() {
        val up = FakePoses.frontView(leftKneeLift = 60.0)
        assertEquals(60f, JointMeasure.measure(up, Joint.KNEE_LIFT, BodySide.LEFT), 1.5f)
        for (exercise in listOf(Exercises.STANDING_KNEE_LIFTS, Exercises.MARCHING_HIGH_KNEES)) {
            val engine = ExerciseEngine(exercise)
            engine.run(FakePoses.repAngles(0.0, 60.0, reps = 4).map { FakePoses.frontView(leftKneeLift = it) })
            assertEquals(exercise.id, 4, engine.summary().reps)
        }
    }

    @Test fun `calf raise - bending the knees is a warning`() {
        val engine = ExerciseEngine(Exercises.CALF_RAISE)
        val good = (standing(102.0) + FakePoses.repAngles(102.0, 140.0, reps = 1)).map { FakePoses.sideViewAnkle(it) }
        // Bending the knees lifts the heel without using the calf: knee at 120 degrees.
        val cheating = FakePoses.repAngles(102.0, 140.0, reps = 2).map { a ->
            FakePoses.sideViewAnkle(a, kneeAngle = if (a > 110) 120.0 else 175.0)
        }
        engine.run(good + cheating)
        val s = engine.summary()
        assertEquals(3, s.reps)
        assertEquals(2, s.repsWithWarning)
        assertEquals("straight_knee", s.mostCommonWarning)
    }

    @Test fun `shoulder flexion counts reps and catches a bent elbow`() {
        val engine = ExerciseEngine(Exercises.SHOULDER_FLEXION, requestedSide = Side.LEFT)
        val straight = FakePoses.repAngles(10.0, 95.0, reps = 2).map { FakePoses.frontView(leftArmAngle = it) }
        val bent = FakePoses.repAngles(10.0, 95.0, reps = 1).map { FakePoses.frontView(leftArmAngle = it, elbowBend = 60.0) }
        engine.run(straight + bent)
        val s = engine.summary()
        assertEquals(3, s.reps)
        assertEquals(1, s.repsWithWarning)
        assertEquals("bend_elbow", s.mostCommonWarning)
    }

    @Test fun `neck side bend counts reps on either side`() {
        val engine = ExerciseEngine(Exercises.NECK_SIDE_BEND)
        // Three tilts to the patient's left, then three the other way: all six are reps.
        val left = FakePoses.repAngles(2.0, 32.0, reps = 3).map { FakePoses.frontView(neckTilt = it) }
        val right = FakePoses.repAngles(2.0, 32.0, reps = 3).map { FakePoses.frontView(neckTilt = -it) }
        engine.run(left + right)
        assertEquals(6, engine.summary().reps)
    }

    @Test fun `neck side bend - leaning the whole body is a warning`() {
        val engine = ExerciseEngine(Exercises.NECK_SIDE_BEND)
        val good = FakePoses.repAngles(2.0, 32.0, reps = 1).map { FakePoses.frontView(neckTilt = it) }
        // The patient tips the whole body over instead of only the head.
        val whole = FakePoses.repAngles(2.0, 32.0, reps = 2).map { a ->
            FakePoses.frontView(neckTilt = a, trunkLean = if (a > 10) 30.0 else 0.0)
        }
        engine.run(good + whole)
        val s = engine.summary()
        assertEquals(3, s.reps)
        assertEquals(2, s.repsWithWarning)
        assertEquals("body_still", s.mostCommonWarning)
    }

    @Test fun `there are twenty-eight built-in exercises covering five body parts`() {
        assertEquals(28, Exercises.ALL.size)
        assertEquals(BodyPart.entries.toSet(), Exercises.ALL.map { it.bodyPart }.toSet())
        val joints = Exercises.ALL.map { it.primaryAngle }.toSet()
        assertEquals(
            setOf(
                Joint.KNEE, Joint.ANKLE_FLEX, Joint.SHOULDER_ABDUCTION, Joint.HIP_ABDUCTION, Joint.NECK_TILT,
                Joint.ELBOW, Joint.TRUNK_LEAN, Joint.HIP_BEND, Joint.FOOT_LIFT, Joint.FEET_APART, Joint.KNEE_LIFT,
            ),
            joints,
        )
    }

    @Test fun `a deleted exercise is gone, except for its name in old records`() {
        assertEquals(setOf("clamshell_band", "heel_to_toe_walk", "side_stepping"), Exercises.DELETED.keys)
        for (id in Exercises.DELETED.keys) {
            assertNull(Exercises.byId(id))
            assertNotNull(Exercises.nameRes(id))
            assertFalse(id in com.physiosaathi.sync.DoctorPlanSync.KNOWN_EXERCISES)
        }
        assertNull("a doctor's own exercise has no built-in name", Exercises.nameRes("custom:Wall sit"))
    }

    // ---------- Band row and glute bridge ----------

    @Test fun `band row counts pulls, and not half pulls`() {
        val engine = ExerciseEngine(Exercises.RESISTANCE_BAND_ROW, Side.LEFT)
        fun pull(rest: Double, target: Double, reps: Int) = FakePoses.repAngles(rest, target, reps, holdFrames = 6)
            .map { FakePoses.frontView(leftArmAngle = 40.0, elbowBend = 180.0 - it) }
        engine.run(pull(160.0, 90.0, 5))
        assertEquals(5, engine.summary().reps)
        engine.run(pull(160.0, 120.0, 3))
        assertEquals(5, engine.summary().reps)
    }

    @Test fun `glute bridge counts full lifts, and not half lifts`() {
        fun lift(from: Double, to: Double, reps: Int) = FakePoses.repAngles(from, to, reps, holdFrames = 6).map {
            val pose = DemoPoses.poseAt(Exercises.GLUTE_BRIDGE, it.toFloat())
            PoseFrame(DemoPoses.landmarks(pose, front = false), 1000, 1000, 0)
        }
        val engine = ExerciseEngine(Exercises.GLUTE_BRIDGE)
        engine.run(lift(0.0, 1.0, 5))
        assertEquals(5, engine.summary().reps)
        engine.run(lift(0.0, 0.6, 3))
        assertEquals(5, engine.summary().reps)
    }

    @Test fun `every form check measures something other than the exercise itself`() {
        // A rule on the main angle would fire on the very movement being asked for.
        for (exercise in Exercises.ALL) {
            for (check in exercise.formChecks) {
                assertTrue(
                    "${exercise.id}: form check ${check.id} watches its own primary angle",
                    check.joint != exercise.primaryAngle,
                )
            }
        }
    }

}
