package com.physiosaathi.domain

import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.RepDirection
import com.physiosaathi.engine.Side
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.max

/*
 * Trends over time (pure Kotlin, unit-tested), for the charts on the history screen.
 *
 * WHY: the app already records the furthest the joint moved in every session, but it only
 * ever shows that one number, for one session. A single number cannot answer the question the
 * patient and the doctor actually have - "is this working?" - because the answer is a
 * direction, not a value. Fifteen reps a day for three weeks with a knee that still will not
 * bend past 150 degrees means the exercises were DONE and the treatment is NOT working, and
 * nothing in the app said so before this.
 */

/** The best the joint managed on one day, and the worst pain reported that day. */
data class RomPoint(val day: Long, val angle: Float, val painLevel: Int?)

/**
 * How far one exercise's joint has moved, day by day.
 *
 * [direction] decides which way is better: for a bending exercise a SMALLER angle is further,
 * for a raising one a LARGER angle is. [heightOf] hides that from the chart, which always
 * draws better as higher up.
 */
data class RomTrend(
    val exerciseId: String,
    val side: Side,
    val direction: RepDirection,
    /** The angle that earns a repetition. Drawn as the line to aim at. */
    val targetAngle: Float,
    /** One point per day, oldest first. Never empty. */
    val points: List<RomPoint>,
) {
    val first: Float get() = points.first().angle

    val latest: Float get() = points.last().angle

    /** The furthest the joint has ever moved, in this exercise's own direction. */
    val best: Float
        get() = if (direction == RepDirection.DECREASE) points.minOf { it.angle } else points.maxOf { it.angle }

    /** Degrees further than on the first day. Negative means the joint moves less than it did. */
    val improvement: Float
        get() = if (direction == RepDirection.DECREASE) first - best else best - first

    /** True once the patient has reached the angle the exercise asks for. */
    val reachedTarget: Boolean
        get() = if (direction == RepDirection.DECREASE) best <= targetAngle else best >= targetAngle

    /** The degrees covered by the chart: every point, the target line, and a little air. */
    val range: ClosedFloatingPointRange<Float>
        get() {
            val values = points.map { it.angle } + targetAngle
            val low = values.min()
            val high = values.max()
            val pad = max((high - low) * 0.12f, 4f)
            return (low - pad)..(high + pad)
        }

    /**
     * Where [angle] belongs up the chart: 0 at the bottom, 1 at the top, where the top is
     * always the better end whichever way the joint moves.
     */
    fun heightOf(angle: Float): Float {
        val span = range.endInclusive - range.start
        if (span <= 0f) return 0.5f
        val fraction = if (direction == RepDirection.INCREASE) {
            (angle - range.start) / span
        } else {
            (range.endInclusive - angle) / span
        }
        return fraction.coerceIn(0f, 1f)
    }
}

/** One week of the adherence chart: sessions done against sessions planned. */
data class WeekBar(val startDay: Long, val done: Int, val planned: Int) {
    /** 0 to 1. A week with nothing planned is empty rather than complete. */
    val fraction: Float get() = if (planned <= 0) 0f else (done.toFloat() / planned).coerceIn(0f, 1f)

    val complete: Boolean get() = planned > 0 && done >= planned
}

/**
 * One week of walking: the steps taken, and the goal for that many days.
 *
 * The goal is multiplied by the days actually in the window, so the first and last weeks of a
 * part-week range are not shown as failures.
 */
data class StepWeek(val startDay: Long, val steps: Int, val goalForWeek: Int, val metres: Int) {
    val fraction: Float get() = if (goalForWeek <= 0) 0f else (steps.toFloat() / goalForWeek).coerceIn(0f, 1f)

    val complete: Boolean get() = goalForWeek > 0 && steps >= goalForWeek

    val kilometres: Float get() = metres / 1000f
}

object Trends {

    /**
     * Range of motion per exercise and side, one point per day.
     *
     * Grouped by SIDE as well as exercise: a left knee and a right knee recovering at
     * different speeds are two different lines, and averaging them would hide both.
     *
     * Sessions stopped for pain are kept. The joint really did stop there that day, and a dip
     * next to a pain mark is exactly what the doctor needs to see.
     */
    fun rom(sessions: List<SessionEntity>): List<RomTrend> =
        sessions
            .filter { it.bestAngle != null }
            .groupBy { it.exerciseId to it.side }
            .mapNotNull { (key, group) ->
                val (exerciseId, side) = key
                val definition = Exercises.byId(exerciseId) ?: return@mapNotNull null
                val points = group
                    .groupBy { it.day }
                    .map { (day, ofDay) ->
                        val angles = ofDay.mapNotNull { it.bestAngle }
                        RomPoint(
                            day = day,
                            angle = if (definition.direction == RepDirection.DECREASE) angles.min() else angles.max(),
                            // The worst pain of the day: the safety signal must not be averaged away.
                            painLevel = ofDay.mapNotNull { it.painLevel }.maxOrNull(),
                        )
                    }
                    .sortedBy { it.day }
                RomTrend(
                    exerciseId = exerciseId,
                    side = side,
                    direction = definition.direction,
                    targetAngle = definition.targetAngle,
                    points = points,
                )
            }
            // Most-measured first: that is the exercise the patient is actually working on.
            .sortedWith(compareByDescending<RomTrend> { it.points.size }.thenBy { it.exerciseId })

    /**
     * Exercise sessions done against planned, one bar per week, oldest first.
     *
     * Only the days inside [fromDay]..[toDay] are counted, so the first (part) week is not
     * marked as missed for days whose sessions were never loaded.
     */
    fun weeks(
        fromDay: Long,
        toDay: Long,
        exercises: List<PlanExerciseEntity>,
        sessions: List<SessionEntity>,
        weekStartsOn: DayOfWeek = DayOfWeek.MONDAY,
    ): List<WeekBar> {
        if (toDay < fromDay) return emptyList()
        val sessionsByDay = sessions.groupBy { it.day }
        val bars = mutableListOf<WeekBar>()
        var weekStart = startOfWeek(fromDay, weekStartsOn)
        while (weekStart <= toDay) {
            var planned = 0
            var done = 0
            for (day in maxOf(weekStart, fromDay)..minOf(weekStart + 6, toDay)) {
                val progress = Progress.exerciseProgress(day, exercises, sessionsByDay[day].orEmpty())
                planned += progress.sumOf { it.item.timesPerDay }
                // Extra sessions do not bank credit for another day.
                done += progress.sumOf { minOf(it.done, it.item.timesPerDay) }
            }
            bars += WeekBar(weekStart, done, planned)
            weekStart += 7
        }
        return bars
    }

    /**
     * Steps walked in each week of the range, lined up with the weeks [weeks] returns so the
     * two charts can sit above one another and be read together.
     *
     * [dailyGoal] is optional: with none, the bars still show the steps but claim nothing about
     * whether the week was a success.
     */
    fun stepWeeks(
        fromDay: Long,
        toDay: Long,
        walks: List<WalkStats>,
        weekStartsOn: DayOfWeek = DayOfWeek.MONDAY,
        dailyGoal: Int = 0,
    ): List<StepWeek> {
        if (toDay < fromDay) return emptyList()
        val byDay = walks.groupBy { it.day }
        val out = mutableListOf<StepWeek>()
        var weekStart = startOfWeek(fromDay, weekStartsOn)
        while (weekStart <= toDay) {
            var steps = 0
            var metres = 0
            var days = 0
            for (day in maxOf(weekStart, fromDay)..minOf(weekStart + 6, toDay)) {
                days++
                byDay[day]?.forEach { walk ->
                    steps += walk.steps
                    metres += walk.metres
                }
            }
            out += StepWeek(weekStart, steps, dailyGoal * days, metres)
            weekStart += 7
        }
        return out
    }

    /** The [weekStartsOn] on or before [day], as an epoch day. */
    fun startOfWeek(day: Long, weekStartsOn: DayOfWeek): Long {
        val date = LocalDate.ofEpochDay(day)
        val back = (date.dayOfWeek.value - weekStartsOn.value + 7) % 7
        return day - back
    }
}
