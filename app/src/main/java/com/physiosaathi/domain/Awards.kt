package com.physiosaathi.domain

/**
 * The things the app congratulates somebody for.
 *
 * ## What this is not
 *
 * It is not a score, a level, a league or a losable thing. Once an award is earned it stays
 * earned: somebody recovering from an operation will have bad weeks, and an app that took a
 * badge away on the week a patient was in pain would be punishing them for their injury. The
 * streak counter already shows what is happening lately; this shows what they have done.
 *
 * ## Why these ones
 *
 * Every award here is for something the person actually did and the app actually measured.
 * There is no award for opening the app, none for a day of doing nothing, and none for
 * anything the phone only estimates. A cycling session is timed, not counted, so no award is
 * given for distance cycled -- awarding somebody for a number the app guessed would make the
 * congratulation worthless and the figure look more solid than it is.
 *
 * Thresholds are deliberately low at the start. The first exercise and the first full day
 * matter most to somebody who is not sure they can do this at all, and a first award that
 * takes a fortnight to reach is a first award most people never see.
 *
 * ## Medical care
 *
 * None of these tell anybody to do more. [MONTH_OF_EXERCISE] is the longest and asks for 30
 * days in a row of the plan, which is the plan a physiotherapist set -- it is not the app
 * inventing a harder target. Nothing here rewards exceeding the plan, exercising while in
 * pain, or beating a previous figure, and the step awards use the person's OWN step goal
 * rather than a number the app picked.
 */
enum class Award {
    /** The very first exercise session finished, however short. */
    FIRST_EXERCISE,

    /** Everything the plan asked for on one day. */
    FIRST_FULL_DAY,

    /** Seven days in a row of finishing the plan. */
    WEEK_OF_EXERCISE,

    /** Thirty days in a row. The one the user asked for by name. */
    MONTH_OF_EXERCISE,

    /** Fifty exercise sessions in total, whenever they happened. */
    FIFTY_SESSIONS,

    /** The first walk, run or anything else recorded. */
    FIRST_ACTIVITY,

    /** Their own daily step goal reached for the first time. */
    FIRST_STEP_GOAL,

    /** Their own step goal reached on seven days, not necessarily in a row. */
    SEVEN_STEP_GOALS,

    /** Their own step goal reached on thirty days. */
    THIRTY_STEP_GOALS,
    ;

    companion object {
        /**
         * Which awards [stats] has earned.
         *
         * In declaration order, so the list reads from the easiest to the longest and a new
         * award always appears below the ones already there rather than jumping the queue.
         */
        fun earnedBy(stats: AwardStats): List<Award> = entries.filter { it.isEarnedBy(stats) }
    }

    /** Whether this one award is earned. Pure, so every threshold is testable on its own. */
    fun isEarnedBy(stats: AwardStats): Boolean = when (this) {
        FIRST_EXERCISE -> stats.totalSessions >= 1
        FIRST_FULL_DAY -> stats.fullPlanDays >= 1
        WEEK_OF_EXERCISE -> stats.bestFullDayStreak >= 7
        MONTH_OF_EXERCISE -> stats.bestFullDayStreak >= 30
        FIFTY_SESSIONS -> stats.totalSessions >= 50
        FIRST_ACTIVITY -> stats.totalActivities >= 1
        FIRST_STEP_GOAL -> stats.stepGoalDays >= 1
        SEVEN_STEP_GOALS -> stats.stepGoalDays >= 7
        THIRTY_STEP_GOALS -> stats.stepGoalDays >= 30
    }

    /**
     * How far along this award is, as done-out-of-needed.
     *
     * Shown on the ones not yet earned so they are a thing in progress rather than a locked
     * box. Returns null for awards with nothing sensible to count towards.
     */
    fun progress(stats: AwardStats): Pair<Int, Int>? = when (this) {
        FIRST_EXERCISE -> stats.totalSessions to 1
        FIRST_FULL_DAY -> stats.fullPlanDays to 1
        WEEK_OF_EXERCISE -> stats.bestFullDayStreak to 7
        MONTH_OF_EXERCISE -> stats.bestFullDayStreak to 30
        FIFTY_SESSIONS -> stats.totalSessions to 50
        FIRST_ACTIVITY -> stats.totalActivities to 1
        FIRST_STEP_GOAL -> stats.stepGoalDays to 1
        SEVEN_STEP_GOALS -> stats.stepGoalDays to 7
        THIRTY_STEP_GOALS -> stats.stepGoalDays to 30
    }
}

/**
 * Everything the awards are decided from, counted once and passed in.
 *
 * A plain data class rather than a pile of repository calls so the rules above stay pure and
 * can be tested without a database.
 *
 * @param totalSessions exercise sessions ever finished.
 * @param fullPlanDays days on which everything the plan asked for was done.
 * @param bestFullDayStreak the longest run of consecutive full days, ever -- not the current
 *   one. A patient who managed a month and then had a bad week keeps the month.
 * @param totalActivities walks, runs, rides and the rest ever recorded.
 * @param stepGoalDays days on which the person reached their own step goal.
 */
data class AwardStats(
    val totalSessions: Int = 0,
    val fullPlanDays: Int = 0,
    val bestFullDayStreak: Int = 0,
    val totalActivities: Int = 0,
    val stepGoalDays: Int = 0,
) {
    companion object {
        /**
         * Works the figures out from what the history already knows.
         *
         * @param statuses every day the app has a record for.
         * @param stepsByDay steps counted per day.
         * @param stepGoal the goal the person set for themselves.
         */
        fun from(
            statuses: Collection<DayStatus>,
            totalSessions: Int,
            totalActivities: Int,
            stepsByDay: Map<Long, Int>,
            stepGoal: Int,
        ): AwardStats {
            val full = statuses.filter { it.planned > 0 && it.done >= it.planned }.map { it.day }.toSortedSet()
            var best = 0
            var run = 0
            var previous: Long? = null
            for (day in full) {
                run = if (previous != null && day == previous + 1) run + 1 else 1
                if (run > best) best = run
                previous = day
            }
            return AwardStats(
                totalSessions = totalSessions,
                fullPlanDays = full.size,
                bestFullDayStreak = best,
                totalActivities = totalActivities,
                // A goal of zero would make every day an achievement, including the days
                // somebody left the phone on the table.
                stepGoalDays = if (stepGoal <= 0) 0 else stepsByDay.count { it.value >= stepGoal },
            )
        }
    }
}

/**
 * A level, earned by collecting awards.
 *
 * The awards each mark one specific thing done. A level is the other half of that: a single
 * figure that says how far somebody has come altogether, which is easier to hold in the head
 * than "four of nine" and easier to want the next of.
 *
 * The thresholds are deliberately close together at the start and further apart later. The
 * first level up should arrive on the first day somebody finishes an exercise, because that
 * is the day they are deciding whether this app is worth opening again; the last should take
 * months, because by then they have a reason of their own.
 *
 * [awardsNeeded] is the count at which the level begins.
 */
enum class Level(val awardsNeeded: Int) {
    STARTING(0),
    FINDING_FEET(1),
    STEADY(3),
    STRONG(5),
    DEDICATED(7),
    UNSTOPPABLE(9),
    ;

    /** 1 to 6, for showing. Levels counted from zero would be a strange thing to be told. */
    val number: Int get() = ordinal + 1

    companion object {
        /** The level somebody with this many awards is on. */
        fun forAwards(count: Int): Level = entries.last { count >= it.awardsNeeded }

        /** The next one up, or null at the top. */
        fun after(count: Int): Level? = entries.firstOrNull { count < it.awardsNeeded }

        /** How many more awards until the next level. Null once there is no next level. */
        fun awardsToNext(count: Int): Int? = after(count)?.let { it.awardsNeeded - count }
    }
}
