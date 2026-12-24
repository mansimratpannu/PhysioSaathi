package com.physiosaathi.engine

import androidx.annotation.StringRes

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
    /**
     * How far through the movement the body is: 0 at rest, 1 where the repetition counts. Of
     * parts that move together it is the one furthest behind. Null while that is not known.
     */
    val progress: Float? = null,
    /** What to do with the part being left out of a movement of several parts, or null. */
    @StringRes val missingRes: Int? = null,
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
 *  4. feed the main angle, and any part that has to move with it, to the [RepCounter],
 *  5. remember which form rules failed during the current rep.
 */
class ExerciseEngine(
    private val definition: ExerciseDefinition,
    requestedSide: Side = definition.side,
    smoothingWindow: Int = if (definition.quick) 3 else 5,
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
    private val restFinder = definition.ownRest?.let { RestFinder(definition.direction) }
    private var framesAtTarget = 0
    private val partSmoothers = definition.together.map { Smoother(smoothingWindow) }
    private var framesPartMissing = 0
    private val primarySmoother = Smoother(smoothingWindow)
    private val checkSmoothers = definition.formChecks.associateWith { Smoother(smoothingWindow) }
    private val failStreaks = definition.formChecks.associateWith { 0 }.toMutableMap()

    private var repsWithWarning = 0
    private val warningCounts = mutableMapOf<String, Int>()
    private val warningsThisRep = mutableSetOf<String>()
    private var bestAngle: Float? = null

    /** The time makes no difference here: a movement is counted by where the body has been. */
    override fun process(frame: PoseFrame?, nowMs: Long): EngineUpdate {
        val side = frame?.let { seen ->
            pickSide(seen)?.takeIf { s ->
                definition.together.all { JointMeasure.canMeasure(seen, it.joint, it.sideFor(s)) }
            }
        }
        if (frame == null || side == null) {
            lostBody()
            return update(visible = false, angle = null, warning = null, repDone = false, side = null)
        }

        val angle = primarySmoother.add(JointMeasure.measure(frame, definition.primaryAngle, side))
        bestAngle = furthest(bestAngle, angle)

        val main = mainProgress(angle)
        val parts = definition.together.mapIndexed { i, part ->
            part.progress(partSmoothers[i].add(JointMeasure.measure(frame, part.joint, part.sideFor(side))))
        }
        val everything = listOfNotNull(main) + parts
        val atTarget = main != null && everything.all { it >= 1f }
        val atRest = main == null || everything.all { it <= 0f }

        // Form rules only matter while the patient is moving (not while standing still at rest).
        val moving = counter.state == RepCounter.State.TARGET || !atRest
        val activeWarning = if (moving) checkForm(frame, side) else {
            resetFormStreaks()
            null
        }
        activeWarning?.let { warningsThisRep += it.id }

        val repDone = counter.update(atTarget, atRest)
        giveUpOnRest()
        if (repDone) {
            if (warningsThisRep.isNotEmpty()) {
                repsWithWarning++
                warningsThisRep.forEach { id -> warningCounts[id] = (warningCounts[id] ?: 0) + 1 }
            }
            warningsThisRep.clear()
        } else if (counter.state == RepCounter.State.REST && atRest) {
            // Back at rest without completing a rep (a half rep): forget its warnings.
            warningsThisRep.clear()
        }
        return update(
            visible = true, angle = angle, warning = activeWarning, repDone = repDone, side = side,
            progress = main?.let { everything.min().coerceIn(0f, 1f) },
            missingRes = if (main == null) null else missingPart(main, parts),
        )
    }

    /** 0 at rest, 1 at the target. Null while the patient's own resting angle is still being learnt. */
    private fun mainProgress(angle: Float): Float? {
        val own = definition.ownRest
        if (own == null || restFinder == null) {
            return (angle - definition.restAngle) / (definition.targetAngle - definition.restAngle)
        }
        if (counter.state == RepCounter.State.REST) restFinder.add(angle)
        val level = restFinder.level ?: return null
        val past = if (definition.direction == RepDirection.INCREASE) angle - level else level - angle
        return (past - own.back) / (own.reach - own.back)
    }

    /**
     * Nobody stays up this long. The resting angle was learnt wrong, or the phone has been
     * moved: learn it again, instead of waiting for ever for the patient to come back to it.
     */
    private fun giveUpOnRest() {
        if (restFinder == null) return
        framesAtTarget = if (counter.state == RepCounter.State.TARGET) framesAtTarget + 1 else 0
        if (framesAtTarget < TARGET_TOO_LONG_FRAMES) return
        framesAtTarget = 0
        counter.startOver()
        restFinder.forget()
        warningsThisRep.clear()
    }

    /** The message for a part that stays behind while another is already where it should be. */
    @StringRes
    private fun missingPart(main: Float, parts: List<Float>): Int? {
        // The main part has no message of its own: its twin on the other side has the same one.
        val behind = definition.together.firstOrNull { main < 1f && it.joint == definition.primaryAngle }
            ?: definition.together.filterIndexed { i, _ -> parts[i] < 1f }.firstOrNull()
        val someAreThere = main >= 1f || parts.any { it >= 1f }
        val missing = counter.state == RepCounter.State.REST && someAreThere && behind != null
        framesPartMissing = if (missing) framesPartMissing + 1 else 0
        return behind?.messageRes?.takeIf { framesPartMissing >= PART_MISSING_FRAMES }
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
            partSmoothers.forEach(Smoother::reset)
            restFinder?.forget()
            checkSmoothers.values.forEach(Smoother::reset)
        }
        chosenSide = best
        framesWithoutChosenSide = 0
        return best
    }

    private fun lostBody() {
        // Old angles are no longer trustworthy; start smoothing afresh when the body is back.
        primarySmoother.reset()
        partSmoothers.forEach(Smoother::reset)
        framesPartMissing = 0
        checkSmoothers.values.forEach(Smoother::reset)
        resetFormStreaks()
    }

    private fun resetFormStreaks() = failStreaks.keys.forEach { failStreaks[it] = 0 }

    private fun update(
        visible: Boolean, angle: Float?, warning: FormCheck?, repDone: Boolean, side: BodySide?,
        progress: Float? = null, @StringRes missingRes: Int? = null,
    ) = EngineUpdate(
        bodyVisible = visible,
        primaryAngle = angle,
        reps = counter.reps,
        repsWithWarning = repsWithWarning,
        activeWarning = warning,
        repJustCompleted = repDone,
        measuredSide = side,
        progress = progress,
        missingRes = missingRes,
    )

    private companion object {
        /** About 2 seconds at 15 frames per second. */
        const val SIDE_SWITCH_FRAMES = 30

        /** About 10 seconds. */
        const val TARGET_TOO_LONG_FRAMES = 150

        /** About half a second: arms and legs never arrive in the same frame. */
        const val PART_MISSING_FRAMES = 8
    }
}
