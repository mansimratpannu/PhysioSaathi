package com.physiosaathi.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthProgressTest {

    private val june = YearMonth.of(2025, 6)

    private fun day(d: Int) = LocalDate.of(2025, 6, d).toEpochDay()

    @Test
    fun `every row is a full week and starts on Monday`() {
        val weeks = MonthProgress.build(june, emptyMap(), emptyMap())
        assertTrue(weeks.isNotEmpty())
        weeks.forEach { week ->
            assertEquals("a row should hold seven days", 7, week.days.size)
            assertEquals(DayOfWeek.MONDAY, week.days.first().date.dayOfWeek)
            assertEquals(DayOfWeek.SUNDAY, week.days.last().date.dayOfWeek)
        }
    }

    @Test
    fun `the grid covers the whole month and nothing is missing`() {
        val weeks = MonthProgress.build(june, emptyMap(), emptyMap())
        val inMonth = weeks.flatMap { it.days }.filter { it.inMonth }.map { it.dayOfMonth }
        assertEquals((1..30).toList(), inMonth)
    }

    @Test
    fun `days either side of the month are marked as not belonging to it`() {
        // June 2025 starts on a Sunday, so the first row is almost all May.
        val weeks = MonthProgress.build(june, emptyMap(), emptyMap())
        val firstRow = weeks.first().days
        assertEquals(6, firstRow.count { !it.inMonth })
        assertTrue(firstRow.last().inMonth)
        assertEquals(1, firstRow.last().dayOfMonth)
    }

    @Test
    fun `a day with nothing recorded carries no icon`() {
        val weeks = MonthProgress.build(june, emptyMap(), emptyMap())
        assertTrue(weeks.flatMap { it.days }.all { it.icon == null })
        assertTrue(weeks.flatMap { it.days }.none { it.more })
    }

    @Test
    fun `a day with one activity shows it without a dot`() {
        val weeks = MonthProgress.build(june, mapOf(day(10) to setOf(DayIcon.CYCLE)), emptyMap())
        val tenth = weeks.flatMap { it.days }.first { it.inMonth && it.dayOfMonth == 10 }
        assertEquals(DayIcon.CYCLE, tenth.icon)
        assertFalse(tenth.more)
    }

    @Test
    fun `a day with two activities gets the dot`() {
        val weeks = MonthProgress.build(june, mapOf(day(10) to setOf(DayIcon.CYCLE, DayIcon.WALK)), emptyMap())
        val tenth = weeks.flatMap { it.days }.first { it.inMonth && it.dayOfMonth == 10 }
        assertTrue(tenth.more)
    }

    @Test
    fun `an exercise session outranks everything else on the same day`() {
        // This is a rehabilitation app: the session is the thing the plan asked for.
        assertEquals(
            DayIcon.EXERCISE,
            MonthProgress.pick(setOf(DayIcon.WALK, DayIcon.CYCLE, DayIcon.EXERCISE, DayIcon.OTHER)),
        )
    }

    @Test
    fun `picking from nothing gives nothing`() {
        assertNull(MonthProgress.pick(emptySet()))
    }

    @Test
    fun `every activity type maps to an icon`() {
        // A new activity added later must not fall through to a blank square.
        ActivityType.entries.forEach { MonthProgress.iconFor(it) }
        assertEquals(DayIcon.WALK, MonthProgress.iconFor(ActivityType.HIKE))
        assertEquals(DayIcon.WALK, MonthProgress.iconFor(ActivityType.STAIRS))
        assertEquals(DayIcon.RUN, MonthProgress.iconFor(ActivityType.JOG))
        assertEquals(DayIcon.CYCLE, MonthProgress.iconFor(ActivityType.CYCLE))
        assertEquals(DayIcon.OTHER, MonthProgress.iconFor(ActivityType.YOGA))
    }

    @Test
    fun `a week counts as kept at five active days and not at four`() {
        val fourDays = (2..5).associate { day(it) to setOf(DayIcon.WALK) }
        val fiveDays = (2..6).associate { day(it) to setOf(DayIcon.WALK) }

        val weakWeek = MonthProgress.build(june, fourDays, emptyMap()).first { w -> w.days.any { it.dayOfMonth == 2 && it.inMonth } }
        assertFalse(weakWeek.kept)

        val goodWeek = MonthProgress.build(june, fiveDays, emptyMap()).first { w -> w.days.any { it.dayOfMonth == 2 && it.inMonth } }
        assertTrue(goodWeek.kept)
    }

    @Test
    fun `a week is not credited for days belonging to another month`() {
        // The first row of June 2025 is six days of May. Filling those must not make the row
        // count as a week kept up in June.
        val mayDays = (26..31).associate { LocalDate.of(2025, 5, it).toEpochDay() to setOf(DayIcon.WALK) }
        val weeks = MonthProgress.build(june, mayDays, emptyMap())
        assertFalse("May's days must not earn June a tick", weeks.first().kept)
    }

    @Test
    fun `the activity count only counts days inside the month`() {
        val spanning = mapOf(
            LocalDate.of(2025, 5, 30).toEpochDay() to setOf(DayIcon.WALK),
            day(3) to setOf(DayIcon.WALK),
            day(4) to setOf(DayIcon.EXERCISE),
        )
        val weeks = MonthProgress.build(june, spanning, emptyMap())
        assertEquals(2, MonthProgress.countActivities(weeks))
    }

    @Test
    fun `a finished plan marks the day complete`() {
        val statuses = mapOf(day(7) to DayStatus(day = day(7), planned = 3, done = 3))
        val weeks = MonthProgress.build(june, emptyMap(), statuses)
        val seventh = weeks.flatMap { it.days }.first { it.inMonth && it.dayOfMonth == 7 }
        assertTrue(seventh.planComplete)
    }

    @Test
    fun `a half-finished plan does not mark the day complete`() {
        val statuses = mapOf(day(7) to DayStatus(day = day(7), planned = 3, done = 1))
        val weeks = MonthProgress.build(june, emptyMap(), statuses)
        val seventh = weeks.flatMap { it.days }.first { it.inMonth && it.dayOfMonth == 7 }
        assertFalse(seventh.planComplete)
    }

    @Test
    fun `a month starting on a Monday needs no leading filler`() {
        val september = YearMonth.of(2025, 9)   // 1 September 2025 is a Monday
        val weeks = MonthProgress.build(september, emptyMap(), emptyMap())
        assertTrue(weeks.first().days.all { it.inMonth })
        assertEquals(1, weeks.first().days.first().dayOfMonth)
    }

    @Test
    fun `February in a leap year has all its days`() {
        val feb = YearMonth.of(2024, 2)
        val weeks = MonthProgress.build(feb, emptyMap(), emptyMap())
        assertEquals(29, weeks.flatMap { it.days }.count { it.inMonth })
    }
}
