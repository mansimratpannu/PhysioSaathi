package com.physiosaathi.domain

/**
 * The kinds of activity a person can record.
 *
 * The phone counts steps and nothing else, so these fall into two groups and the app is plain
 * about which is which. Pretending to measure a bicycle ride with a pedometer would be worse
 * than saying we cannot.
 */
enum class ActivityType(
    /** True when the step counter genuinely measures this, so steps and distance are real. */
    val countsSteps: Boolean,
    /**
     * A fixed effort level, used when speed cannot tell us.
     *
     * METs are multiples of sitting still: 1 MET is resting, 8 METs is eight times that. These
     * come from the general published figures for an average adult and are ESTIMATES. Walking
     * and running are left null because their speed is measured, and a measured speed says more
     * than a table does.
     */
    val fixedMet: Float?,
) {
    WALK(countsSteps = true, fixedMet = null),
    RUN(countsSteps = true, fixedMet = null),

    /** Steps are real, but speed understates it: rough ground and slopes cost more. */
    HIKE(countsSteps = true, fixedMet = 6.0f),

    /** Each step climbs. The hardest thing a pedometer can honestly measure. */
    STAIRS(countsSteps = true, fixedMet = 8.0f),

    /**
     * The one activity here the step counter cannot measure.
     *
     * Swimming, the gym, yoga, dancing, sport and "other" used to sit alongside it and were
     * removed: every one of them was a stopwatch with a guessed effort attached, which is not
     * worth a row in a list. Cycling stays because the rider can say how far they went, and
     * with a distance and a time the figures stop being guesses. See [entersDistance].
     *
     * A ride recorded before those were removed still opens -- see Converters.textToActivity.
     */
    CYCLE(countsSteps = false, fixedMet = 6.8f),

    /**
     * Sitting still on purpose.
     *
     * The odd one out, and deliberately so. Everything else here was removed or kept on the
     * question "can this be measured, or is it a stopwatch with a guess attached" -- and by
     * that test meditation should have gone with yoga and the gym. It stays because the
     * question does not apply: nobody sits down to meditate wanting to know how far they
     * went. The minutes ARE the thing being recorded, not a stand-in for something the phone
     * could not reach, so the figure on the screen is the whole truth rather than part of it.
     *
     * The MET is the published figure for sitting quietly. It is barely above resting, which
     * is correct and worth not inflating: this is not here to earn anybody calories.
     */
    MEDITATE(countsSteps = false, fixedMet = 1.3f),
    ;

    /**
     * True when a distance may be shown for this activity.
     *
     * Only steps give us a distance. For a bicycle the app records the time and estimates the
     * energy, and shows no kilometres at all rather than an invented figure.
     */
    val hasDistance: Boolean get() = countsSteps || entersDistance

    /**
     * True when the person can type the distance in themselves.
     *
     * A cyclist usually knows their route or has it on a bike computer, and a figure they
     * supply is a real measurement of something -- unlike a pedometer reading taken while
     * their legs went round and their body did not bob at all. Nothing is assumed: leave the
     * box empty and no distance is shown, exactly as before.
     */
    val entersDistance: Boolean get() = this == CYCLE

    /** True when the figures shown are measured rather than estimated from the clock alone. */
    val isMeasured: Boolean get() = countsSteps

    companion object {
        /** The ones a pedometer measures, offered first because their figures mean more. */
        val STEP_BASED: List<ActivityType> get() = entries.filter { it.countsSteps }

        /** The ones where only the time is real. */
        val TIME_ONLY: List<ActivityType> get() = entries.filter { !it.countsSteps }

        /** What to assume for a walk recorded before activities existed. */
        val DEFAULT = WALK
    }
}

/**
 * The running total of steps the phone itself keeps, turned into steps per day.
 *
 * ## Why it works without the app running
 *
 * The step counter in the phone counts on its own, all day, whether or not anything is
 * listening. It reports a total since the phone last started. So the app does not need to
 * watch: it needs only to read that total now and then and keep the differences.
 *
 * That is why there is no permanent notification in the status bar. The alternative -- a
 * service that watches all day -- costs battery, and a notification that people swipe away
 * silently stops the counting.
 *
 * ## What it costs
 *
 * The app knows the total, not when each step was taken. Steps are credited to the day the
 * reading is taken, so the few taken between the last reading of one day and the first of the
 * next land on the wrong day. Reading every half hour keeps that small.
 */
object DaySteps {

    /**
     * How many steps to add for a new reading.
     *
     * Three cases, and the awkward ones are the point:
     *
     *  - **No previous reading.** Zero. The total includes everything since the phone started,
     *    possibly days of walking done before the app was ever opened, and claiming it as
     *    today's would be a lie on the first screen a person ever sees.
     *  - **Lower than last time.** The phone restarted and the count began again, so the new
     *    total is itself the steps since then.
     *  - **Normally.** The difference.
     */
    fun delta(rawNow: Long, rawLast: Long?): Long = when {
        rawNow < 0 -> 0
        rawLast == null -> 0
        rawNow < rawLast -> rawNow
        else -> rawNow - rawLast
    }

    /** Distance for a day's steps, with the same stride rules a recorded walk uses. */
    fun metres(steps: Int, heightCm: Int?, measuredStrideCm: Float? = null): Int {
        val stride = Walking.stride(heightCm, Gait.WALK, measuredStrideCm)
        return (steps * stride.centimetres / 100f).toInt()
    }
}
