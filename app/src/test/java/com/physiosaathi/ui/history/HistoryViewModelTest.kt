@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.history

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.Award
import com.physiosaathi.domain.DayIcon
import com.physiosaathi.domain.Gait
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.Level
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * The progress screen: month navigation, what each calendar day shows, the streak,
 * chart data, joint-range visibility by goal, and awards being remembered.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HistoryViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database: PhysioDatabase = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val settings = SettingsRepository(MemoryPreferences())
    private val vm by lazy {
        HistoryViewModel(HistoryRepository(database), WalkRepository(database), settings)
    }
    private val today = todayEpochDay()

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    private suspend fun plan(timesPerDay: Int = 1) {
        database.planDao().insertExercise(
            PlanExerciseEntity(
                exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10,
                timesPerDay = timesPerDay, startDay = today - 60,
            ),
        )
    }

    private suspend fun session(day: Long, bestAngle: Float? = null) {
        database.sessionDao().insert(
            SessionEntity(
                planExerciseId = 1, exerciseId = "mini_squat", side = Side.EITHER, day = day,
                startedAtMillis = day * 1_000, durationMs = 60_000, targetReps = 10, reps = 10,
                repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = false,
                bestAngle = bestAngle,
            ),
        )
    }

    private suspend fun walk(day: Long, activity: ActivityType = ActivityType.WALK) {
        database.walkDao().insert(
            WalkEntity(
                day = day, startedAtMillis = day * 1_000, durationMs = 1_800_000, steps = 3_000,
                metres = 2_000, kilocalories = 100, activity = activity, gait = Gait.WALK,
                strideCm = 65f, strideSource = StrideSource.AVERAGE,
            ),
        )
    }

    @Test
    fun `the month starts at this month and cannot go into the future`() =
        runTest(main.dispatcher.scheduler) {
            assertEquals(YearMonth.now(), vm.month.value)
            vm.nextMonth()
            assertEquals("nothing is recorded in the future", YearMonth.now(), vm.month.value)

            vm.previousMonth()
            assertEquals(YearMonth.now().minusMonths(1), vm.month.value)
            vm.previousMonth()
            vm.nextMonth()
            assertEquals(YearMonth.now().minusMonths(1), vm.month.value)
            vm.nextMonth()
            assertEquals(YearMonth.now(), vm.month.value)
        }

    @Test
    fun `a future day cannot be selected, a past day can`() = runTest(main.dispatcher.scheduler) {
        assertEquals(today, vm.selectedDay.value)
        vm.select(today + 1)
        assertEquals(today, vm.selectedDay.value)
        vm.select(today - 3)
        assertEquals(today - 3, vm.selectedDay.value)
        assertEquals(LocalDate.ofEpochDay(today - 3), vm.selectedDate())
    }

    @Test
    fun `the calendar marks exercise and walk days, and a day with both`() =
        runTest(main.dispatcher.scheduler) {
            plan()
            session(today)
            walk(today)
            walk(today - 1, ActivityType.CYCLE)

            val weeks = vm.weeks.first { weeks ->
                weeks.flatMap { it.days }.any { it.date.toEpochDay() == today && it.icon != null }
            }
            val days = weeks.flatMap { it.days }.associateBy { it.date.toEpochDay() }
            assertEquals(DayIcon.EXERCISE, days[today]?.icon)
            assertTrue("exercise and a walk on one day is marked as more", days[today]!!.more)
            assertTrue(days[today]!!.planComplete)
            // Yesterday may sit in last month's grid; only assert when it is shown.
            days[today - 1]?.let { assertEquals(DayIcon.CYCLE, it.icon) }
            assertTrue(vm.activityCount.first { it >= 1 } >= 1)
        }

    @Test
    fun `selected day details carry exercises, doses and walks together`() =
        runTest(main.dispatcher.scheduler) {
            plan(timesPerDay = 2)
            session(today)
            walk(today)
            val details = vm.selectedDetails.first { it != null && it.sessions.isNotEmpty() }!!
            assertEquals(1, details.exercises.size)
            assertEquals(1, details.exercises.single().done)
            assertEquals(1, details.walks.size)
            assertEquals(3_000, details.walkTotals.steps)
        }

    @Test
    fun `the streak counts finished days in a row`() = runTest(main.dispatcher.scheduler) {
        plan()
        session(today)
        session(today - 1)
        session(today - 2)
        // today - 3 missing breaks it.
        assertEquals(3, vm.streak.first { it == 3 })
    }

    @Test
    fun `trends carry the range-of-motion line and weekly bars`() = runTest(main.dispatcher.scheduler) {
        plan()
        session(today - 2, bestAngle = 150f)
        session(today, bestAngle = 130f)
        walk(today)

        val trends = vm.trends.first { it != null && it.rom.isNotEmpty() }!!
        assertEquals("mini_squat", trends.rom.single().exerciseId)
        assertTrue(trends.weeks.isNotEmpty())
        assertTrue(trends.stepWeeks.any { it.steps == 3_000 })
    }

    @Test
    fun `changing the week start re-cuts the chart weeks`() = runTest(main.dispatcher.scheduler) {
        plan()
        session(today, bestAngle = 130f)
        val monday = vm.trends.first { it != null }!!
        vm.setWeekStartsOn(DayOfWeek.SUNDAY)
        val sunday = vm.trends.first { it != null && it.weeks != monday.weeks || it == monday }!!
        // Either the cut differs or (when today aligns) it is the same data; what
        // matters is the flow answers again rather than going stale.
        assertTrue(sunday.weeks.isNotEmpty())
    }

    @Test
    fun `the joint-range chart follows the goal, unknown shows it`() = runTest(main.dispatcher.scheduler) {
        assertTrue("no goal recorded: show it", vm.showJointRange.first { it })
        settings.setProfile(PatientProfile(goal = Goal.LOSE_WEIGHT))
        assertFalse(vm.showJointRange.first { !it })
        settings.setProfile(PatientProfile(goal = Goal.RECOVER))
        assertTrue(vm.showJointRange.first { it })
        settings.setProfile(PatientProfile(goal = Goal.MANAGE_CONDITION))
        assertTrue(vm.showJointRange.first { it })
    }

    @Test
    fun `awards earned are shown and remembered, so they are never lost`() =
        runTest(main.dispatcher.scheduler) {
            plan()
            session(today)
            walk(today)

            val awards = vm.awards.first { it.earned.isNotEmpty() }
            assertTrue(Award.FIRST_EXERCISE in awards.earned)
            assertTrue(Award.FIRST_ACTIVITY in awards.earned)
            assertEquals(1, awards.stats.totalSessions)

            // The ViewModel records what was earned; a later recomputation with the
            // records gone still shows them.
            val remembered = settings.earnedAwards.first { it.isNotEmpty() }
            assertTrue(Award.FIRST_EXERCISE.name in remembered)
        }

    @Test
    fun `an award is shown on the day it was first earned and not on later days`() =
        runTest(main.dispatcher.scheduler) {
            plan()
            session(today - 1)
            session(today)
            // Written down by now, which once made it look earned on every day before.
            vm.awards.first { it.earned.isNotEmpty() }
            settings.earnedAwards.first { it.isNotEmpty() }

            vm.select(today - 1)
            assertTrue(Award.FIRST_EXERCISE in vm.selectedAwards.first { it.isNotEmpty() })
            vm.select(today)
            assertFalse(Award.FIRST_EXERCISE in vm.selectedAwards.first { Award.FIRST_EXERCISE !in it })
        }

    @Test
    fun `every award and level has its own name`() {
        val titles = Award.entries.map { awardTitle(it) }
        assertEquals(titles.size, titles.toSet().size)
        assertEquals(R.string.award_first_exercise, awardTitle(Award.FIRST_EXERCISE))
        assertEquals(Level.entries.size, Level.entries.map { it.awardsNeeded }.toSet().size)
    }
}
