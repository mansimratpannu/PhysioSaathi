@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.walk

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.Gait
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.location.RideTracker
import com.physiosaathi.steps.DailyStepRecorder
import com.physiosaathi.steps.StepSensor
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * The walk screen. Robolectric has no pedometer, which is itself one of the cases:
 * a step activity must refuse to start and say why, while cycling (clock plus a
 * typed distance) must still record and save.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class WalkViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val sensor = StepSensor(context)
    private val vm by lazy {
        WalkViewModel(
            sensor = sensor,
            walks = WalkRepository(database),
            settings = settings,
            dailySteps = DailyStepRecorder(sensor, database.dayStepsDao(), settings),
            rides = RideTracker(context),
            appContext = context,
        )
    }
    private val today = todayEpochDay()

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    @Test
    fun `with no pedometer a walk will not start and the screen knows why`() =
        runTest(main.dispatcher.scheduler) {
            val ui = vm.ui.first { it.availability == StepSensor.Availability.NO_SENSOR }
            assertEquals(WalkState.IDLE, ui.state)
            assertNull(ui.result)

            vm.start()
            runCurrent()
            assertEquals(WalkState.IDLE, vm.ui.value.state)
            assertEquals(StepSensor.Availability.NO_SENSOR, vm.ui.value.availability)
        }

    @Test
    fun `cycling records by the clock and a typed distance, and saves`() =
        runTest(main.dispatcher.scheduler) {
            vm.setActivity(ActivityType.CYCLE)
            vm.setEnteredKilometres("5,5")
            vm.ui.first { it.activity == ActivityType.CYCLE && it.enteredMetres == 5_500 }

            vm.start()
            val tracking = vm.ui.first { it.state == WalkState.TRACKING }
            assertFalse("no location permission, so no satellite measuring", tracking.gpsMeasuring)

            ShadowSystemClock.advanceBy(Duration.ofMinutes(20))
            advanceTimeBy(1_000)
            runCurrent()
            vm.stop()

            val finished = vm.ui.first { it.state == WalkState.FINISHED && it.saved }
            assertEquals(5_500, finished.result?.metres)
            val saved = database.walkDao().getBetween(today, today).single()
            assertEquals(ActivityType.CYCLE, saved.activity)
            assertEquals(5_500, saved.metres)
            assertTrue(saved.durationMs >= 20 * 60_000L)
        }

    @Test
    fun `a tap on start then stop is not saved as an activity`() = runTest(main.dispatcher.scheduler) {
        vm.setActivity(ActivityType.CYCLE)
        vm.start()
        vm.ui.first { it.state == WalkState.TRACKING }
        vm.stop()
        val finished = vm.ui.first { it.state == WalkState.FINISHED }
        assertFalse(finished.saved)
        assertTrue(database.walkDao().getBetween(today, today).isEmpty())

        vm.reset()
        val idle = vm.ui.first { it.state == WalkState.IDLE }
        assertNull(idle.result)
        assertNull(idle.enteredMetres)
        assertFalse(idle.saved)
    }

    @Test
    fun `the activity cannot be changed mid-recording, and a typed distance does not follow`() =
        runTest(main.dispatcher.scheduler) {
            vm.setActivity(ActivityType.CYCLE)
            vm.setEnteredKilometres("10")
            vm.ui.first { it.enteredMetres == 10_000 }

            // Changing activity before starting clears the typed distance.
            vm.setActivity(ActivityType.WALK)
            vm.ui.first { it.activity == ActivityType.WALK && it.enteredMetres == null }

            vm.setActivity(ActivityType.CYCLE)
            vm.start()
            vm.ui.first { it.state == WalkState.TRACKING }
            vm.setActivity(ActivityType.WALK)
            runCurrent()
            assertEquals(ActivityType.CYCLE, vm.ui.value.activity)
            vm.stop()
        }

    @Test
    fun `today's walks and totals are shown, and one can be deleted`() =
        runTest(main.dispatcher.scheduler) {
            val id = database.walkDao().insert(
                WalkEntity(
                    day = today, startedAtMillis = 1, durationMs = 1_800_000, steps = 4_000,
                    metres = 2_600, kilocalories = 120, activity = ActivityType.WALK,
                    gait = Gait.WALK, strideCm = 65f, strideSource = StrideSource.AVERAGE,
                ),
            )
            val ui = vm.ui.first { it.todayWalks.isNotEmpty() }
            assertEquals(4_000, ui.today.steps)
            assertEquals(2_600, ui.today.metres)
            assertTrue(ui.stepGoal > 0)

            vm.deleteWalk(id).join()
            vm.ui.first { it.todayWalks.isEmpty() }
            assertTrue(database.walkDao().getBetween(today, today).isEmpty())
        }

    // ----- the decisions, without a phone ------------------------------------------------------

    @Test
    fun `a typed distance accepts a comma and refuses nonsense`() {
        assertEquals(5_500, WalkDecisions.enteredMetres("5,5"))
        assertEquals(5_500, WalkDecisions.enteredMetres(" 5.5 "))
        assertEquals(500_000, WalkDecisions.enteredMetres("500"))
        assertNull(WalkDecisions.enteredMetres(""))
        assertNull(WalkDecisions.enteredMetres("far"))
        assertNull(WalkDecisions.enteredMetres("0"))
        assertNull(WalkDecisions.enteredMetres("-3"))
        assertNull(WalkDecisions.enteredMetres("501"))
        assertNull(WalkDecisions.enteredMetres("1.2.3"))
    }

    @Test
    fun `only step activities need the pedometer to start`() {
        for (activity in ActivityType.entries) {
            assertEquals(
                activity.name,
                !activity.countsSteps,
                WalkDecisions.canStart(activity, StepSensor.Availability.NO_SENSOR),
            )
            assertTrue(WalkDecisions.canStart(activity, StepSensor.Availability.READY))
            assertEquals(
                activity.name,
                !activity.countsSteps,
                WalkDecisions.canStart(activity, StepSensor.Availability.NEEDS_PERMISSION),
            )
        }
    }

    @Test
    fun `a satellite distance only counts with a fix and movement`() {
        assertEquals(1_200, WalkDecisions.measuredMetres(hasFix = true, gpsMetres = 1_200))
        assertNull(WalkDecisions.measuredMetres(hasFix = true, gpsMetres = 0))
        assertNull(WalkDecisions.measuredMetres(hasFix = false, gpsMetres = 1_200))
    }

    @Test
    fun `worth keeping is steps for step activities, time for the rest, distance for either`() {
        assertFalse(WalkDecisions.worthKeeping(ActivityType.WALK, steps = 9, durationMs = 3_600_000, satelliteMetres = 0))
        assertTrue(WalkDecisions.worthKeeping(ActivityType.WALK, steps = 10, durationMs = 1_000, satelliteMetres = 0))
        assertFalse(WalkDecisions.worthKeeping(ActivityType.CYCLE, steps = 0, durationMs = 59_999, satelliteMetres = 0))
        assertTrue(WalkDecisions.worthKeeping(ActivityType.CYCLE, steps = 0, durationMs = 60_000, satelliteMetres = 0))
        assertTrue(
            "satellites saw movement even if the step count did not",
            WalkDecisions.worthKeeping(ActivityType.WALK, steps = 0, durationMs = 1_000, satelliteMetres = 50),
        )
    }

    @Test
    fun `every activity has its own label`() {
        val labels = ActivityType.entries.map { activityLabel(it) }
        assertEquals(labels.size, labels.toSet().size)
    }
}
