package com.physiosaathi.engine

/**
 * What a session needs from whatever is watching the camera: feed it frames, read the count.
 *
 * [ExerciseEngine] counts a movement out and back. [HoldEngine] times a position being kept.
 */
interface MovementEngine {
    /** @param nowMs a clock that only goes forward. Needed for holds, and with no body in view. */
    fun process(frame: PoseFrame?, nowMs: Long = 0L): EngineUpdate

    fun summary(): EngineSummary

    companion object {
        fun of(definition: ExerciseDefinition, side: Side): MovementEngine =
            if (definition.hold != null) HoldEngine(definition, definition.hold, side) else ExerciseEngine(definition, side)
    }
}

/**
 * An exercise that is a position kept still, not a movement repeated.
 *
 * @param seconds how long one hold lasts. One full hold counts as one repetition.
 * @param position every rule that must be true at once for the patient to be in position. Its
 *   message says what to do to get there, and is shown while the rule fails.
 */
data class HoldPose(val seconds: Int, val position: List<FormCheck>) {
    val millis: Long get() = seconds * 1000L
}

enum class HoldStatus {
    /** Not in position: the timer is at zero. */
    WAITING,

    /** In position, and the timer is running. */
    HOLDING,

    /** Held for the full time. The patient has to come out of position before the next one. */
    DONE,
}

/** Where the patient is in the current hold. */
data class HoldProgress(
    val heldMs: Long = 0L,
    val status: HoldStatus = HoldStatus.WAITING,
    /** The first thing that is not right about the position, or null when it is good. */
    val fix: FormCheck? = null,
)

/**
 * Times a held position from a stream of [PoseFrame]s.
 *
 * The timer runs only while every rule of the [HoldPose] is true. Coming out of position puts
 * it back to zero, because ten seconds in three pieces is not a ten-second hold. A slip
 * shorter than [GRACE_MS] is forgiven: the pose model loses a foot for a frame or two even
 * when nobody has moved.
 *
 * After a full hold the patient has to leave the position before another can begin, so that
 * standing still for a minute is one long hold and not six repetitions.
 */
class HoldEngine(
    private val definition: ExerciseDefinition,
    private val hold: HoldPose,
    requestedSide: Side = definition.side,
    smoothingWindow: Int = 5,
) : MovementEngine {

    private val sides = when (requestedSide) {
        Side.LEFT -> listOf(BodySide.LEFT)
        Side.RIGHT -> listOf(BodySide.RIGHT)
        Side.EITHER -> BodySide.entries
    }
    private var side: BodySide? = null
    private val smoothers = hold.position.associateWith { Smoother(smoothingWindow) }

    private var reps = 0
    private var startedAt: Long? = null
    private var lastInPositionAt: Long? = null
    private var done = false

    override fun process(frame: PoseFrame?, nowMs: Long): EngineUpdate {
        // Out of position (or out of the picture, or paused) for too long: start again.
        lastInPositionAt?.let { last ->
            if (nowMs - last > GRACE_MS) {
                startedAt = null
                lastInPositionAt = null
                done = false
            }
        }

        val seen = frame?.let(::pickSide)
        if (frame == null || seen == null) {
            smoothers.values.forEach(Smoother::reset)
            return update(nowMs, fix = null, side = null, justDone = false)
        }

        // Every rule is measured on every frame, not only up to the first that fails, so that
        // each one's average is up to date when its turn comes.
        val failing = hold.position.filter { rule ->
            rule.fails(smoothers.getValue(rule).add(JointMeasure.measure(frame, rule.joint, seen)))
        }
        var justDone = false
        if (failing.isEmpty()) {
            lastInPositionAt = nowMs
            if (!done) {
                val start = startedAt ?: nowMs.also { startedAt = it }
                if (nowMs - start >= hold.millis) {
                    reps++
                    done = true
                    justDone = true
                }
            }
        }
        return update(nowMs, failing.firstOrNull(), seen, justDone)
    }

    /** No warnings: out of position the timer simply does not run. No angle: nothing moved. */
    override fun summary() = EngineSummary(reps, repsWithWarning = 0, warningCounts = emptyMap())

    /** Keeps to one side of the body while it can be seen, else the side the camera sees best. */
    private fun pickSide(frame: PoseFrame): BodySide? {
        fun needed(s: BodySide) = hold.position.flatMap { JointMeasure.landmarksFor(it.joint, s) }
        val visible = sides.filter { frame.allVisible(needed(it)) }
        val best = side?.takeIf { it in visible }
            ?: visible.maxByOrNull { s -> needed(s).minOf { frame.landmarks[it].visibility } }
            ?: return null
        if (best != side) smoothers.values.forEach(Smoother::reset)
        side = best
        return best
    }

    private fun update(nowMs: Long, fix: FormCheck?, side: BodySide?, justDone: Boolean): EngineUpdate {
        val start = startedAt
        val progress = when {
            done -> HoldProgress(hold.millis, HoldStatus.DONE)
            // The clock stands at the last moment they were seen in position, never ahead of it.
            start != null -> HoldProgress((lastInPositionAt ?: nowMs) - start, HoldStatus.HOLDING, fix)
            else -> HoldProgress(fix = fix)
        }
        return EngineUpdate(
            bodyVisible = side != null,
            primaryAngle = null,
            reps = reps,
            repsWithWarning = 0,
            activeWarning = null,
            repJustCompleted = justDone,
            measuredSide = side,
            hold = progress,
        )
    }

    companion object {
        /** How long a slip may last before the hold is over. Longer than a pose-model flicker. */
        const val GRACE_MS = 700L
    }
}
