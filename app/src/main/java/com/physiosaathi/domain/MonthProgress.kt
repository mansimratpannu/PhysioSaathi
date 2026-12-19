package com.physiosaathi.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** Which picture a day wears in the calendar. */
enum class DayIcon {
    /** A guided exercise session. */
    EXERCISE,

    /** Walking, a hike, stairs. */
    WALK,

    /** Jogging or running. */
    RUN,

    CYCLE,

    /** Meditation, and anything else recorded that is neither walking nor wheels. */
    OTHER,
}

/**
 * One square of the month grid.
 *
 * A day with nothing recorded carries no icon and shows its number instead. That is the whole
 * design: the grid should read at a glance as "the days I did something", and a month of
 * identical icons would say nothing at all.
 */
data class ProgressDay(
    val date: LocalDate,
    /** False for the days either side that only fill the first and last rows. */
    val inMonth: Boolean,
    val icon: DayIcon?,
    /** True when more than one kind of thing was recorded. Drawn as a small dot. */
    val more: Boolean,
    /**
     * How much of that day's plan was finished, or null when nothing was planned.
     *
     * The calendar colours the day from this. It used to carry only "complete or not",
     * which is why the grid could not draw the three colours its own legend promised.
     */
    val kind: DayKind?,
) {
    /** True when everything planned for that day was finished. */
    val planComplete: Boolean get() = kind == DayKind.COMPLETE

    val dayOfMonth: Int get() = date.dayOfMonth
    val isToday: Boolean get() = date == LocalDate.now()
}

/** One row of the grid, plus whether the week counts as kept up. */
data class ProgressWeek(
    val days: List<ProgressDay>,
    /** True when something was recorded on at least [MonthProgress.DAYS_FOR_A_WEEK] days. */
    val kept: Boolean,
)

/**
 * The month, as a grid of weeks.
 *
 * Why a calendar and not a chart: a patient asking "have I been keeping this up?" is asking
 * about days, and a line graph answers a question they did not ask. Thirty circles, some with
 * pictures in them, answers it in one look.
 *
 * Weeks always start on Monday here, matching the column headings. The app lets a patient
 * choose their week start elsewhere for the charts; a calendar grid is a different thing, and
 * a grid whose columns moved about would be unreadable.
 */
object MonthProgress {

    /** How many active days make a week count as kept. Five of seven, so a rest day is fine. */
    const val DAYS_FOR_A_WEEK = 5

    /**
     * Builds the grid.
     *
     * @param activities what was recorded on each day, as the kinds of thing done
     * @param statuses how much of the plan was finished, for the completion ring
     */
    fun build(
        month: YearMonth,
        activities: Map<Long, Set<DayIcon>>,
        statuses: Map<Long, DayStatus>,
    ): List<ProgressWeek> {
        val first = month.atDay(1)
        // Back up to the Monday on or before the 1st, so the columns line up all month.
        val gridStart = first.minusDays((first.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())

        val last = month.atEndOfMonth()
        val gridEnd = last.plusDays((DayOfWeek.SUNDAY.value - last.dayOfWeek.value).toLong())

        val weeks = mutableListOf<ProgressWeek>()
        var cursor = gridStart
        while (!cursor.isAfter(gridEnd)) {
            val days = (0L..6L).map { offset ->
                val date = cursor.plusDays(offset)
                val epochDay = date.toEpochDay()
                val kinds = activities[epochDay].orEmpty()
                ProgressDay(
                    date = date,
                    inMonth = YearMonth.from(date) == month,
                    icon = pick(kinds),
                    more = kinds.size > 1,
                    kind = statuses[epochDay]?.kind,
                )
            }
            weeks += ProgressWeek(
                days = days,
                // Only the days inside the month count, so the half-weeks at either end are not
                // judged on days that belong to a different month's record.
                kept = days.count { it.inMonth && it.icon != null } >= DAYS_FOR_A_WEEK,
            )
            cursor = cursor.plusDays(7)
        }
        return weeks
    }

    /**
     * Which single icon stands for a day.
     *
     * Exercise wins when it happened, because this is a rehabilitation app and the session is
     * the thing the plan actually asked for. The rest fall back in the order somebody would
     * describe their own day.
     */
    fun pick(kinds: Set<DayIcon>): DayIcon? = when {
        kinds.isEmpty() -> null
        DayIcon.EXERCISE in kinds -> DayIcon.EXERCISE
        DayIcon.RUN in kinds -> DayIcon.RUN
        DayIcon.CYCLE in kinds -> DayIcon.CYCLE
        DayIcon.WALK in kinds -> DayIcon.WALK
        else -> DayIcon.OTHER
    }

    /** Which icon an activity belongs under. */
    fun iconFor(activity: ActivityType): DayIcon = when (activity) {
        ActivityType.WALK, ActivityType.HIKE, ActivityType.STAIRS -> DayIcon.WALK
        ActivityType.RUN -> DayIcon.RUN
        ActivityType.CYCLE -> DayIcon.CYCLE
        else -> DayIcon.OTHER
    }

    /** How many separate things were recorded in the month. The figure beside the streak. */
    fun countActivities(weeks: List<ProgressWeek>): Int =
        weeks.sumOf { week -> week.days.count { it.inMonth && it.icon != null } }
}
