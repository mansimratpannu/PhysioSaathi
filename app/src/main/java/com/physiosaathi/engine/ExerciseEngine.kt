package com.physiosaathi.engine

/** What the engine says after each camera frame. */
data class EngineUpdate(
    /** False when the needed body points are not visible: show "step back". */
    val bodyVisible: Boolean,
    /** Smoothed main angle, or null if not visible. */
    val primaryAngle: Float?,
    val reps: Int,
    val repsWithWarning: Int,
    /** The form rule failing right now (show it in red), or null for good form. */
    val activeWarning: FormCheck?,
    /** True only on the frame where a rep was completed. */
    val repJustCompleted: Boolean,
    /**
     * The side the angle was measured on, or null when the body was not visible.
     * The screen needs it to know which knee (or shoulder) to draw the live gauge around.
     */
    val measuredSide: BodySide? = null,
    /** How the current hold is going. Null for an exercise that is counted by movement. */
    val hold: HoldProgress? = null,
)

/** Totals for a finished session. */
data class EngineSummary(
    val reps: Int,
    val repsWithWarning: Int,
    /** For each warning id: in how many reps it happened. */
    val warningCounts: Map<String, Int>,
    /**
     * The furthest the main angle reached in the exercise's own direction: the SMALLEST angle
     * for a bending exercise, the LARGEST for a raising one. Null if the body was never seen.
     *
     * This is the patient's range of motion for the session. The repetition count says whether
     * the exercise was done; this says whether it is getting easier, which is what the
     * treatment is actually aiming at.
     */
    val bestAngle: Float? = null,
) {
    /** The warning that happened in the most reps, or null if form was always good. */
    val mostCommonWarning: String? get() = warningCounts.maxByOrNull { it.value }?.key
}

/**
 * Turns a stream of [PoseFrame]s into reps and form warnings for one [ExerciseDefinition].
 *
 * For every frame:
 *  1. pick the body side (fixed, or the best-visible one if the exercise allows EITHER),
 *  2. skip the frame if the needed landmarks are not visible ("step back"),
 *  3. measure and smooth the main angle and the form-check values,
 *  4. feed the main angle to the [RepCounter],
 *  5. remember which form rules failed during the current rep.
 */
class ExerciseEngine(
    private val definition: ExerciseDefinition,
    requestedSide: Side = definition.side,
    smoothingWindow: Int = 5,
    /** A form rule must fail this many frames in a row before we warn (filters jitter). */
    private val warningConfirmFrames: Int = 3,
) : MovementEngine {
    private val fixedSide: BodySide? = when (requestedSide) {
        Side.LEFT -> BodySide.LEFT
        Side.RIGHT -> BodySide.RIGHT
        Side.EITHER -> null
    }
    private var chosenSide: BodySide? = fixedSide
    private var framesWithoutChosenSide = 0

    private val counter = RepCounter(definition.direction, definition.restAngle, definition.targetAngle)
    private val primarySmoother = Smoother(smoothingWindow)
    private val checkSmoothers = definition.formChecks.associateWith { Smoother(smoothingWindow) }
    private val failStreaks = definition.formChecks.associateWith { 0 }.toMutableMap()

    private var repsWithWarning = 0
    private val warningCounts = mutableMapOf<String, Int>()
    private val warningsThisRep = mutableSetOf<String>()
    private var bestAngle: Float? = null

    /** The time makes no difference here: a movement is counted by where the body has been. */
    override fun process(frame: PoseFrame?, nowMs: Long): EngineUpdate {
        val side = frame?.let { pickSide(it) }
        if (frame == null || side == null) {
            lostBody()
            return update(visible = false, angle = null, warning = null, repDone = false, side = null)
        }

        val angle = primarySmoother.add(JointMeasure.measure(frame, definition.primaryAngle, side))
        bestAngle = furthest(bestAngle, angle)

        // Form rules only matter while the patient is moving (not while standing still at rest).
        val moving = counter.state == RepCounter.State.TARGET || !counter.isAtRest(angle)
        val activeWarning = if (moving) checkForm(frame, side) else {
            resetFormStreaks()
            null
        }
        activeWarning?.let { warningsThisRep += it.id }

        val repDone = counter.update(angle)
        if (repDone) {
            if (warningsThisRep.isNotEmpty()) {
                repsWithWarning++
                warningsThisRep.forEach { id -> warningCounts[id] = (warningCounts[id] ?: 0) + 1 }
            }
            warningsThisRep.clear()
        } else if (counter.state == RepCounter.State.REST && counter.isAtRest(angle)) {
            // Back at rest without completing a rep (a half rep): forget its warnings.
            warningsThisRep.clear()
        }
        return update(visible = true, angle = angle, warning = activeWarning, repDone = repDone, side = side)
    }

    override fun summary() = EngineSummary(counter.reps, repsWithWarning, warningCounts.toMap(), bestAngle)

    /**
     * Keeps whichever of the two angles is further along the exercise's own direction.
     * Standing still at the start can never win: resting is the opposite end of the movement.
     */
    private fun furthest(best: Float?, angle: Float): Float = when {
        best == null -> angle
        definition.direction == RepDirection.DECREASE -> minOf(best, angle)
        else -> maxOf(best, angle)
    }

    /** Returns the first failing form rule (after [warningConfirmFrames] frames in a row), or null. */
    private fun checkForm(frame: PoseFrame, side: BodySide): FormCheck? {
        var failing: FormCheck? = null
        for (check in definition.formChecks) {
            if (!JointMeasure.canMeasure(frame, check.joint, side)) {
                failStreaks[check] = 0          // can't see it: skip this rule for this frame
                continue
            }
            val value = checkSmoothers.getValue(check).add(JointMeasure.measure(frame, check.joint, side))
            val streak = if (check.fails(value)) failStreaks.getValue(check) + 1 else 0
            failStreaks[check] = streak
            if (streak >= warningConfirmFrames && failing == null) failing = check
        }
        return failing
    }

    /**
     * For a fixed side: that side, if visible. For EITHER: keep the side we chose before;
     * choose again (the better-visible side) only after it has been out of view for a while.
     */
    private fun pickSide(frame: PoseFrame): BodySide? {
        val needed = definition.primaryAngle
        fixedSide?.let { return if (JointMeasure.canMeasure(frame, needed, it)) it else null }

        chosenSide?.let { current ->
            if (JointMeasure.canMeasure(frame, needed, current)) {
                framesWithoutChosenSide = 0
                return current
            }
            if (++framesWithoutChosenSide < SIDE_SWITCH_FRAMES) return null
        }
        val best = BodySide.entries
            .filter { JointMeasure.canMeasure(frame, needed, it) }
            .maxByOrNull { s -> JointMeasure.landmarksFor(needed, s).minOf { frame.landmarks[it].visibility } }
        if (best != chosenSide) {
            primarySmoother.reset()
            checkSmoothers.values.forEach(Smoother::reset)
        }
        chosenSide = best
        framesWithoutChosenSide = 0
        return best
    }

    private fun lostBody() {
        // Old angles are no longer trustworthy; start smoothing afresh when the body is back.
        primarySmoother.reset()
        checkSmoothers.values.forEach(Smoother::reset)
        resetFormStreaks()
    }

    private fun resetFormStreaks() = failStreaks.keys.forEach { failStreaks[it] = 0 }

    private fun update(visible: Boolean, angle: Float?, warning: FormCheck?, repDone: Boolean, side: BodySide?) = EngineUpdate(
        bodyVisible = visible,
        primaryAngle = angle,
        reps = counter.reps,
        repsWithWarning = repsWithWarning,
        activeWarning = warning,
        repJustCompleted = repDone,
        measuredSide = side,
    )

    private companion object {
        /** About 2 seconds at 15 frames per second. */
        const val SIDE_SWITCH_FRAMES = 30
    }
}
