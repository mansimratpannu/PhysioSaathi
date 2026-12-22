package com.physiosaathi.domain

import kotlin.math.max
import kotlin.math.roundToInt

// ┌──────────────────────────────────────────────────────────────────────────────┐
// │  EVERY NUMBER HERE IS AN ESTIMATE, AND MUST BE REVIEWED BY A                 │
// │  PHYSIOTHERAPIST BEFORE REAL USE.                                            │
// │                                                                              │
// │  The phone counts steps. Everything else — how far, how fast, how many       │
// │  calories — is worked out FROM that count and from the patient's height and  │
// │  weight. There is no GPS in this app: the promise on the front of the README │
// │  is that nothing leaves the phone, and a location permission would be a new  │
// │  way to break it. The cost is that distance is an estimate, and the app says  │
// │  so wherever it shows one.                                                   │
// └──────────────────────────────────────────────────────────────────────────────┘

/** Walking or running. Worked out from how fast the feet go, not asked of the patient. */
enum class Gait { WALK, RUN }

/** Where the stride length came from, so the screen can be honest about the distance. */
enum class StrideSource {
    /** The patient measured their own stride and typed it in: the best we can do. */
    MEASURED,

    /** Worked out from their height. */
    HEIGHT,

    /** An adult average, because we were told neither. */
    AVERAGE,
}

/** A stride length and where it came from. */
data class Stride(val centimetres: Float, val source: StrideSource)

/**
 * How a distance was arrived at.
 *
 * The app shows all four the same way -- as kilometres -- so it has to be able to say which
 * one it is holding. A patient reading their history deserves to know that Tuesday's ride was
 * measured and Wednesday's walk was worked out from the length of their legs.
 */
enum class DistanceSource {
    /** Satellites, while the activity was being recorded. */
    MEASURED,

    /** Steps multiplied by a stride, which is an estimate however good the stride is. */
    STEPS,

    /** The person said so. */
    ENTERED,

    /** There is no distance, and none is shown. */
    NONE,
}

/** What one walk or run came to. Everything bar [steps] and [durationMs] is an estimate. */
data class WalkResult(
    val steps: Int,
    val durationMs: Long,
    val gait: Gait,
    val stride: Stride,
    val metres: Int,
    /** Null when we were never told the patient's weight: a guess here would be a lie. */
    val kilocalories: Int?,
    val cadenceSpm: Float,
    val speedKmh: Float,
    val activity: ActivityType = ActivityType.WALK,
    /** Where the distance came from, so the screen never passes a guess off as a measurement. */
    val distanceSource: DistanceSource = DistanceSource.NONE,
) {
    val kilometres: Float get() = metres / 1000f

    /** Minutes per kilometre, the number runners actually use. Null below a sensible distance. */
    val paceMinPerKm: Float?
        get() = if (metres < MIN_PACE_METRES || durationMs <= 0L) null
        else (durationMs / 60_000f) / kilometres

    companion object {
        /** Below 100 m a pace figure is noise. */
        const val MIN_PACE_METRES = 100
    }
}

object Walking {

    /**
     * Turns a step count and a stopwatch into the figures the screen shows.
     *
     * The order matters. Gait is decided from CADENCE, which needs no stride at all, and the
     * stride is then chosen for that gait. Doing it the other way round would be circular:
     * the stride depends on whether they are running, and the speed used to tell depends on
     * the stride.
     */
    fun summarise(
        steps: Int,
        durationMs: Long,
        heightCm: Int? = null,
        weightKg: Float? = null,
        measuredStrideCm: Float? = null,
        activity: ActivityType = ActivityType.WALK,
        enteredMetres: Int? = null,
        measuredMetres: Int? = null,
    ): WalkResult {
        val safeSteps = max(0, if (activity.countsSteps) steps else 0)
        val safeMs = max(0L, durationMs)
        val cadence = cadence(safeSteps, safeMs)
        val gait = gaitFrom(cadence)
        val stride = stride(heightCm, gait, measuredStrideCm)
        // Four cases, in order of how much they can be trusted, and no invented kilometres
        // in any of them. A satellite measurement wins outright, including over steps: a
        // stride worked out from somebody's height is a decent guess and this is not a guess
        // at all. Failing that, steps where there are steps, then whatever the rider typed,
        // and then nothing -- and when it is nothing the screen shows no distance rather than
        // a zero, which would read as "you went nowhere".
        val source = when {
            measuredMetres != null && measuredMetres > 0 -> DistanceSource.MEASURED
            activity.countsSteps -> DistanceSource.STEPS
            activity.entersDistance && enteredMetres != null && enteredMetres > 0 -> DistanceSource.ENTERED
            else -> DistanceSource.NONE
        }
        val metres = when (source) {
            DistanceSource.MEASURED -> measuredMetres!!
            DistanceSource.STEPS -> (safeSteps * stride.centimetres / 100f).roundToInt()
            DistanceSource.ENTERED -> max(0, enteredMetres!!)
            DistanceSource.NONE -> 0
        }
        val speed = speedKmh(metres, safeMs)
        return WalkResult(
            steps = safeSteps,
            durationMs = safeMs,
            gait = gait,
            stride = stride,
            metres = metres,
            // A speed is passed only when it means something. On a ride with no distance
            // typed in the speed is zero, which is not slowness but ignorance, and the energy
            // falls back to the activity's own figure rather than crediting them with a rest.
            kilocalories = kilocalories(speed, weightKg, safeMs, activity, hasRealSpeed = metres > 0),
            distanceSource = source,
            cadenceSpm = cadence,
            speedKmh = speed,
            activity = activity,
        )
    }

    /** Steps per minute. Zero for a walk with no time on the clock yet. */
    fun cadence(steps: Int, durationMs: Long): Float =
        if (durationMs <= 0L) 0f else steps / (durationMs / 60_000f)

    /**
     * Running is told from cadence, not from speed: a short patient and a tall one run at very
     * different speeds but turn their legs over at a similar rate. 130 steps a minute is the
     * usual teaching line between a brisk walk and a jog (placeholder).
     */
    fun gaitFrom(cadenceSpm: Float): Gait = if (cadenceSpm >= RUN_CADENCE_SPM) Gait.RUN else Gait.WALK

    /**
     * How long one step is.
     *
     * A measured stride always wins. Failing that, a step is a fairly steady fraction of a
     * person's height — about 0.41 of it walking, and longer running, because a runner reaches
     * further with each stride. With no height either, we fall back to an adult average and
     * say so on the screen, so nobody reads the distance as a measurement.
     */
    fun stride(heightCm: Int?, gait: Gait, measuredStrideCm: Float? = null): Stride {
        if (measuredStrideCm != null && measuredStrideCm in MIN_STRIDE_CM..MAX_STRIDE_CM) {
            return Stride(measuredStrideCm, StrideSource.MEASURED)
        }
        val fraction = if (gait == Gait.RUN) RUN_STRIDE_FRACTION else WALK_STRIDE_FRACTION
        if (heightCm != null && heightCm in PatientProfile.MIN_HEIGHT_CM..PatientProfile.MAX_HEIGHT_CM) {
            return Stride(heightCm * fraction, StrideSource.HEIGHT)
        }
        val average = if (gait == Gait.RUN) AVERAGE_RUN_STRIDE_CM else AVERAGE_WALK_STRIDE_CM
        return Stride(average, StrideSource.AVERAGE)
    }

    /**
     * The pace ordinary, unrecorded walking is assumed to happen at, kilometres an hour.
     *
     * Deliberately an unhurried everyday pace rather than a brisk one. These are the steps
     * somebody took around a house, an office or a shop, and guessing high would quietly
     * inflate the day's calorie total for doing nothing in particular.
     */
    const val AMBIENT_PACE_KMH = 3.5f

    /**
     * Energy used by [steps] of ordinary walking that belong to no recorded walk.
     *
     * The step counter reports a running total, not a stretch of time, so there is no duration
     * to hand to [kilocalories] directly. This turns the steps into a distance using the
     * patient's own stride and then into a duration at [AMBIENT_PACE_KMH], so the figure still
     * comes out of the same MET method as every other calorie number in the app rather than a
     * second, parallel rule of thumb.
     *
     * Zero without a body weight, as everywhere else: the caller decides whether that means
     * "nothing" or "cannot say".
     *
     * [measuredStrideCm] is the patient's measured stride when they have set one, and is
     * preferred over the height estimate exactly as it is for a recorded walk. Leaving it
     * out would put the two halves of one calorie total on different distances, and
     * understate the half belonging to whoever took the trouble to measure.
     */
    fun kilocaloriesFromSteps(
        steps: Int,
        weightKg: Float?,
        heightCm: Int?,
        measuredStrideCm: Float? = null,
    ): Int {
        if (steps <= 0) return 0
        val strideCm = stride(heightCm, Gait.WALK, measuredStrideCm).centimetres
        val metres = steps * strideCm / 100f
        val hours = (metres / 1000f) / AMBIENT_PACE_KMH
        return kilocalories(
            speedKmh = AMBIENT_PACE_KMH,
            weightKg = weightKg,
            durationMs = (hours * 3_600_000f).toLong(),
            activity = ActivityType.WALK,
            hasRealSpeed = true,
        ) ?: 0
    }

    /** Average speed over the whole walk, kilometres an hour. */
    fun speedKmh(metres: Int, durationMs: Long): Float =
        if (durationMs <= 0L) 0f else (metres / 1000f) / (durationMs / 3_600_000f)

    /**
     * Energy used, kilocalories.
     *
     * The standard estimate: a MET value for the effort, times body weight in kilograms, times
     * hours. Without a weight there is no answer worth giving, so this returns null and the
     * screen asks for the weight instead of printing a made-up number.
     */
    fun kilocalories(
        speedKmh: Float,
        weightKg: Float?,
        durationMs: Long,
        activity: ActivityType = ActivityType.WALK,
        hasRealSpeed: Boolean = activity.countsSteps,
    ): Int? {
        if (weightKg == null || weightKg < PatientProfile.MIN_WEIGHT_KG || weightKg > PatientProfile.MAX_WEIGHT_KG) return null
        if (durationMs <= 0L) return 0
        val hours = durationMs / 3_600_000f
        // A measured speed beats a table every time. Walking and running always have one;
        // cycling has one as soon as a distance is typed in, and then uses the cycling ladder
        // rather than a single average that treats a gentle potter and a hard ride alike.
        val met = when {
            activity.countsSteps -> activity.fixedMet ?: met(speedKmh)
            activity.entersDistance && hasRealSpeed -> cyclingMet(speedKmh)
            else -> activity.fixedMet ?: met(speedKmh)
        }
        return (met * weightKg * hours).roundToInt()
    }

    /**
     * Effort on a bicycle, from speed.
     *
     * The usual published bands. They are a ladder rather than a formula for the same reason
     * the walking one is: somebody pottering to the shops should not be credited with a hard
     * ride because an average said so. PLACEHOLDER, like every other threshold in this app,
     * until a physiotherapist has looked at them.
     */
    fun cyclingMet(speedKmh: Float): Float = when {
        speedKmh <= 0f -> REST_MET
        speedKmh < 16f -> 4.0f     // a gentle potter
        speedKmh < 19f -> 6.8f     // an ordinary ride
        speedKmh < 22f -> 8.0f
        speedKmh < 26f -> 10.0f
        speedKmh < 30f -> 12.0f
        else -> 15.8f              // racing
    }

    /**
     * How hard the effort is, as a multiple of sitting still ("MET").
     *
     * The bands follow the usual published figures for walking and running. They are a ladder,
     * not a formula, so a patient shuffling at 2 km/h is not credited with a brisk walk.
     */
    fun met(speedKmh: Float): Float = when {
        speedKmh <= 0f -> REST_MET
        speedKmh < 3.2f -> 2.0f    // strolling
        speedKmh < 4.0f -> 2.8f
        speedKmh < 4.8f -> 3.0f    // an ordinary walk
        speedKmh < 5.6f -> 3.5f
        speedKmh < 6.4f -> 5.0f    // brisk
        speedKmh < 8.0f -> 7.0f    // a jog
        speedKmh < 9.7f -> 8.3f
        speedKmh < 11.3f -> 9.8f
        else -> 11.0f
    }

    /** Rounds a distance for display: metres below a kilometre, kilometres above it. */
    fun showMetresAsKm(metres: Int): Boolean = metres >= 1000

    /** The daily step target a plan starts from, before a physiotherapist changes it. */
    const val DEFAULT_STEP_GOAL = 3_000

    /** Sensible bounds for a goal the patient can set, so a slip cannot make it unreachable. */
    const val MIN_STEP_GOAL = 100
    const val MAX_STEP_GOAL = 30_000

    /** A measured stride outside these is a typing slip, not a person. */
    const val MIN_STRIDE_CM = 20f
    const val MAX_STRIDE_CM = 200f

    private const val RUN_CADENCE_SPM = 130f
    private const val WALK_STRIDE_FRACTION = 0.414f
    private const val RUN_STRIDE_FRACTION = 0.50f
    private const val AVERAGE_WALK_STRIDE_CM = 71f
    private const val AVERAGE_RUN_STRIDE_CM = 85f
    private const val REST_MET = 1.0f
}

/**
 * Turns the phone's step counter into "steps during THIS walk".
 *
 * Android's step counter does not count a walk; it counts every step since the phone last
 * started, and it goes back to zero when the phone restarts. So a walk is the difference
 * between the reading now and the reading when Start was pressed — except across a restart,
 * where the reading suddenly drops and a plain subtraction would give a negative number.
 *
 * Kept separate from the sensor, and free of Android, so the awkward cases can be tested
 * rather than hoped about.
 */
class StepTally {

    /** The reading when the current stretch began. Null until the first reading arrives. */
    private var baseline: Long? = null
    private var lastRaw: Long = 0L

    /** Steps banked from stretches before a restart. */
    private var banked: Int = 0

    /** Steps during this walk so far. */
    val steps: Int get() = banked + stretch()

    /**
     * Takes a fresh reading from the phone and returns the steps so far.
     *
     * The first reading only sets the starting point: a walk begins at zero steps, never at
     * however many the patient had taken since breakfast.
     */
    fun update(rawCounterValue: Long): Int {
        val base = baseline
        when {
            base == null -> {
                baseline = rawCounterValue
                lastRaw = rawCounterValue
            }
            rawCounterValue < base -> {
                // The counter went backwards, so the phone restarted mid-walk. Bank what we
                // had and start again from this reading. The steps taken during the restart
                // itself are lost, which is a better answer than a negative one.
                banked += stretch()
                baseline = rawCounterValue
                lastRaw = rawCounterValue
            }
            else -> lastRaw = rawCounterValue
        }
        return steps
    }

    /** Starts a new walk from the next reading. */
    fun reset() {
        baseline = null
        lastRaw = 0L
        banked = 0
    }

    private fun stretch(): Int = baseline?.let { (lastRaw - it).toInt() } ?: 0
}

/** A day's or a week's walking, added up. */
data class WalkTotals(
    val walks: Int,
    val steps: Int,
    val metres: Int,
    /**
     * Null only when NO walk in the set had a calorie estimate. A set where some walks have one
     * adds up the ones that do, because a partial total is still useful and the screen says how
     * rough all of this is anyway.
     */
    val kilocalories: Int?,
    val durationMs: Long,
) {
    val kilometres: Float get() = metres / 1000f
    val isEmpty: Boolean get() = walks == 0

    /** How much of the day's step goal is done, 0f..1f. */
    fun goalFraction(goal: Int): Float = if (goal <= 0) 0f else (steps.toFloat() / goal).coerceIn(0f, 1f)

    fun goalMet(goal: Int): Boolean = goal > 0 && steps >= goal

    companion object {
        val NONE = WalkTotals(0, 0, 0, null, 0L)
    }
}

/** Adding walks up. Separate from the database so it can be tested without one. */
object Walks {

    /** Adds up any set of walks: one day's, one week's, or a whole report period's. */
    fun total(walks: List<WalkStats>): WalkTotals {
        if (walks.isEmpty()) return WalkTotals.NONE
        val calories = walks.mapNotNull { it.kilocalories }
        return WalkTotals(
            walks = walks.size,
            steps = walks.sumOf { it.steps },
            metres = walks.sumOf { it.metres },
            kilocalories = if (calories.isEmpty()) null else calories.sum(),
            durationMs = walks.sumOf { it.durationMs },
        )
    }

    /** Totals per day, for the weekly bars and the day details. */
    fun byDay(walks: List<WalkStats>): Map<Long, WalkTotals> =
        walks.groupBy { it.day }.mapValues { (_, list) -> total(list) }
}

/**
 * The part of a stored walk that the adding-up needs.
 *
 * An interface so the pure code never has to import the database row, and the tests never have
 * to build one.
 */
interface WalkStats {
    val day: Long
    val steps: Int
    val metres: Int
    val kilocalories: Int?
    val durationMs: Long
}
