@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.session

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.DemoPoses
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.FakePoses
import com.physiosaathi.engine.HoldStatus
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.navigation.Routes
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * The exercise session: what is counted, when the patient rests, and what is saved.
 *
 * The camera is replaced by the same made-up poses the engine's own tests use, so a "rep" here
 * is a real knee bend going through the real rep counter. Time is the test's: the countdowns
 * run on the test dispatcher and the clock on screen on Robolectric's SystemClock, and both
 * only move when a test moves them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SessionViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database: PhysioDatabase = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val history = HistoryRepository(database)
    private val settings = SettingsRepository(MemoryPreferences())
    private val made = mutableListOf<SessionViewModel>()

    @After
    fun tearDown() = database.close()

    private fun viewModel(
        exercise: String? = Exercises.MINI_SQUAT.id,
        side: String? = Side.EITHER.name,
        reps: Int? = 3,
        sets: Int? = 1,
        planItem: Long? = 0L,
        hold: Int? = 0,
    ): SessionViewModel {
        val args = buildMap<String, Any?> {
            put(Routes.ARG_EXERCISE, exercise)
            put(Routes.ARG_SIDE, side)
            put(Routes.ARG_REPS, reps)
            put(Routes.ARG_SETS, sets)
            put(Routes.ARG_PLAN_ITEM, planItem)
            put(Routes.ARG_HOLD, hold)
        }
        return SessionViewModel(SavedStateHandle(args), settings, history).also { made += it }
    }

    /**
     * runTest, plus stopping every session afterwards. A session's clock ticks for as long as
     * the session lives, so one left running would keep the test's scheduler busy forever.
     */
    private fun sessionTest(body: suspend TestScope.() -> Unit) = runTest(main.dispatcher.scheduler) {
        try {
            body()
        } finally {
            made.forEach { it.viewModelScope.cancel() }
        }
    }

    /** Knee bends from standing (172°) to a mini squat (130°) and back, as the camera would see them. */
    private fun SessionViewModel.squat(times: Int) =
        FakePoses.repAngles(172.0, 130.0, reps = times).forEach { onPose(FakePoses.sideViewLegs(it)) }

    /** Past the five seconds the patient gets to walk back from the phone. */
    private fun TestScope.startAndGetReady(vm: SessionViewModel) {
        vm.start()
        runCurrent()
        advanceTimeBy(SessionViewModel.GET_READY_SECONDS * 1_000L)
        runCurrent()
    }

    private suspend fun savedSessions(): List<SessionEntity> =
        history.observeSessions(0, 1_000_000).first { it.isNotEmpty() }

    @Test
    fun `the route's arguments set the exercise, and nonsense in them falls back safely`() = sessionTest {
        val planned = viewModel(exercise = "seated_knee_extension", side = "LEFT", reps = 8, sets = 3, planItem = 12)
        assertEquals("seated_knee_extension", planned.exercise.id)
        assertEquals(Side.LEFT, planned.side)
        assertEquals(24, planned.targetReps)
        assertEquals(12L, planned.planItemId)

        val broken = viewModel(exercise = "no_such_exercise", side = "SIDEWAYS", reps = 0, sets = -1, planItem = null)
        assertEquals(Exercises.MINI_SQUAT, broken.exercise)
        assertEquals(Side.EITHER, broken.side)
        assertEquals(SessionViewModel.DEFAULT_REPS, broken.repsPerSet)
        assertEquals(1, broken.sets)
        assertEquals(0L, broken.planItemId)
    }

    @Test
    fun `nothing is counted while the patient walks back into place`() = sessionTest {
        val vm = viewModel()
        vm.start()
        runCurrent()
        assertEquals(SessionPhase.GET_READY, vm.state.value.phase)
        assertEquals(SessionViewModel.GET_READY_SECONDS, vm.state.value.secondsLeft)

        vm.squat(2)
        assertEquals(0, vm.state.value.reps)

        advanceTimeBy(SessionViewModel.GET_READY_SECONDS * 1_000L)
        runCurrent()
        assertEquals(SessionPhase.ACTIVE, vm.state.value.phase)

        vm.squat(1)
        assertEquals(1, vm.state.value.reps)
    }

    @Test
    fun `start now skips the countdown`() = sessionTest {
        val vm = viewModel()
        vm.start()
        runCurrent()
        vm.skipCountdown()
        assertEquals(SessionPhase.ACTIVE, vm.state.value.phase)
        assertEquals(0, vm.state.value.secondsLeft)
    }

    @Test
    fun `accuracy is not claimed before the first rep`() = sessionTest {
        val vm = viewModel()
        startAndGetReady(vm)
        assertNull(vm.state.value.accuracy)
        vm.squat(1)
        assertEquals(100, vm.state.value.accuracy)
    }

    @Test
    fun `a two-set plan rests between sets, then finishes and saves itself`() = sessionTest {
        val vm = viewModel(reps = 3, sets = 2, planItem = 7)
        startAndGetReady(vm)

        vm.squat(3)
        runCurrent()
        assertEquals(SessionPhase.RESTING, vm.state.value.phase)
        assertEquals(1, vm.state.value.setJustFinished)
        assertEquals(SessionViewModel.REST_SECONDS, vm.state.value.secondsLeft)
        assertEquals(2 to 0, vm.setProgress(vm.state.value.reps))

        vm.squat(2)
        assertEquals("moving about during the rest is not counted", 3, vm.state.value.reps)

        advanceTimeBy(SessionViewModel.REST_SECONDS * 1_000L)
        runCurrent()
        assertEquals(SessionPhase.ACTIVE, vm.state.value.phase)

        vm.squat(3)
        runCurrent()
        val state = vm.state.value
        assertEquals(SessionPhase.SUMMARY, state.phase)
        assertEquals(6, state.result!!.summary.reps)
        assertFalse(state.result!!.stoppedForPain)

        val saved = savedSessions().single()
        assertEquals(7L, saved.planExerciseId)
        assertEquals("mini_squat", saved.exerciseId)
        assertEquals(6, saved.targetReps)
        assertEquals(6, saved.reps)
        assertEquals(0, saved.repsWithWarning)
        assertFalse(saved.stoppedForPain)
        assertNotNull("the range of motion is saved for the report", saved.bestAngle)
        assertNull("no pain answer yet", saved.painLevel)
    }

    @Test
    fun `a practice session is saved without a plan item`() = sessionTest {
        val vm = viewModel(reps = 1, planItem = 0)
        startAndGetReady(vm)
        vm.squat(1)
        runCurrent()
        assertNull(savedSessions().single().planExerciseId)
    }

    @Test
    fun `STOP for pain ends the session at once, saves it as stopped, and keeps the pain answer`() = sessionTest {
        val vm = viewModel(reps = 10)
        startAndGetReady(vm)
        vm.squat(2)

        vm.finish(stoppedForPain = true)
        val state = vm.state.value
        assertEquals(SessionPhase.SUMMARY, state.phase)
        assertTrue(state.result!!.stoppedForPain)

        vm.squat(3)
        assertEquals("nothing more is counted once stopped", 2, vm.state.value.reps)

        // The summary asks 0-10 now: 8 is stored as the score, with the old level (2 = bad)
        // derived from it for the report and trends.
        vm.setPainLevel(8).join()
        assertEquals(8, vm.state.value.painLevel)

        val saved = history.observeSessions(0, 1_000_000).first { it.singleOrNull()?.painLevel != null }.single()
        assertTrue(saved.stoppedForPain)
        assertEquals(2, saved.reps)
        assertEquals(10, saved.targetReps)
        assertEquals(2, saved.painLevel)
        assertEquals(8, saved.painScore)
    }

    @Test
    fun `finishing before starting saves nothing`() = sessionTest {
        val vm = viewModel()
        vm.finish(stoppedForPain = false)
        assertEquals(SessionPhase.INSTRUCTIONS, vm.state.value.phase)
        assertNull(vm.state.value.result)
        runCurrent()
        assertEquals(0, history.sessionCount())
    }

    @Test
    fun `while paused nothing is counted and the clock stands still, but the skeleton still draws`() = sessionTest {
        val vm = viewModel(reps = 10)
        startAndGetReady(vm)
        vm.squat(1)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(30))
        vm.togglePause()
        val pausedAt = vm.state.value.elapsedMs
        assertTrue(vm.state.value.paused)

        val frame = FakePoses.sideViewLegs(150.0)
        vm.onPose(frame)
        assertEquals(frame, vm.pose.value)
        vm.squat(2)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        advanceTimeBy(SessionViewModel.CLOCK_TICK_MS * 4)
        assertEquals(1, vm.state.value.reps)
        assertEquals(pausedAt, vm.state.value.elapsedMs)

        vm.togglePause()
        vm.squat(1)
        assertEquals(2, vm.state.value.reps)
    }

    /**
     * The clock on screen leaves paused time out, and so must the duration saved with the
     * session, which is what the history and the doctor's report show.
     */
    @Test
    fun `the saved duration leaves out the time spent paused, as the clock on screen does`() = sessionTest {
        val vm = viewModel(reps = 10)
        vm.start()
        runCurrent()
        vm.skipCountdown()

        ShadowSystemClock.advanceBy(Duration.ofMinutes(2))
        vm.togglePause()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(10))
        vm.togglePause()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        advanceTimeBy(SessionViewModel.CLOCK_TICK_MS)
        runCurrent()   // the tick due at exactly this moment
        val onScreen = vm.state.value.elapsedMs
        vm.finish(stoppedForPain = false)

        assertEquals(Duration.ofMinutes(3).toMillis(), vm.state.value.result!!.durationMs)
        assertEquals(Duration.ofMinutes(3).toMillis(), savedSessions().single().durationMs)
        assertEquals("the summary agrees with the clock", onScreen, vm.state.value.result!!.durationMs)
    }

    @Test
    fun `finishing while paused saves only the time before the pause`() = sessionTest {
        val vm = viewModel(reps = 10)
        vm.start()
        runCurrent()
        vm.skipCountdown()

        ShadowSystemClock.advanceBy(Duration.ofMinutes(4))
        vm.togglePause()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(20))
        vm.finish(stoppedForPain = true)

        assertEquals(Duration.ofMinutes(4).toMillis(), savedSessions().single().durationMs)
    }

    @Test
    fun `the set counter reads the way the screen shows it`() = sessionTest {
        val vm = viewModel(reps = 10, sets = 3)
        assertEquals(1 to 0, vm.setProgress(0))
        assertEquals(1 to 7, vm.setProgress(7))
        assertEquals(2 to 0, vm.setProgress(10))
        assertEquals(3 to 9, vm.setProgress(29))
        assertEquals("finished shows the last set full", 3 to 10, vm.setProgress(30))
    }

    @Test
    fun `tap counting rests between sets, finishes and saves without claiming a form check`() = sessionTest {
        val vm = viewModel(reps = 2, sets = 2, planItem = 7)
        vm.startTapCounting()
        runCurrent()
        assertEquals(CountingMode.TAP, vm.state.value.countingMode)
        vm.tapRep()
        assertEquals("nothing is counted while getting ready", 0, vm.state.value.reps)
        vm.skipCountdown()

        vm.tapRep(); vm.tapRep()
        assertEquals(SessionPhase.RESTING, vm.state.value.phase)
        vm.tapRep()
        assertEquals("taps during the rest are not counted", 2, vm.state.value.reps)
        vm.skipCountdown()
        vm.tapRep()
        assertNull("tap-counted reps claim no accuracy", vm.state.value.accuracy)
        vm.tapRep()
        runCurrent()

        val state = vm.state.value
        assertEquals(SessionPhase.SUMMARY, state.phase)
        assertEquals(CountingMode.TAP, state.result!!.countingMode)
        assertEquals(4, state.result!!.summary.reps)
        val saved = savedSessions().single()
        assertEquals(4, saved.reps)
        assertEquals(0, saved.repsWithWarning)
        assertNull("no camera saw these reps, so no range of motion is claimed", saved.bestAngle)
    }

    @Test
    fun `a mistaken tap can be undone, and taps while paused do not count`() = sessionTest {
        val vm = viewModel(reps = 10)
        vm.startTapCounting()
        runCurrent()
        vm.skipCountdown()
        vm.tapRep(); vm.tapRep(); vm.undoTapRep()
        assertEquals(1, vm.state.value.reps)
        vm.togglePause()
        vm.tapRep(); vm.undoTapRep()
        assertEquals(1, vm.state.value.reps)
        vm.togglePause()
        vm.undoTapRep(); vm.undoTapRep()
        assertEquals("never below zero", 0, vm.state.value.reps)
    }

    @Test
    fun `switching to tapping mid-session keeps the reps the camera already counted`() = sessionTest {
        val vm = viewModel(reps = 10)
        startAndGetReady(vm)
        vm.squat(2)
        vm.switchToTapCounting()
        vm.squat(2)
        assertEquals("the camera no longer counts", 2, vm.state.value.reps)
        vm.tapRep()
        assertEquals(3, vm.state.value.reps)
        vm.finish(stoppedForPain = false)
        runCurrent()
        assertEquals(3, savedSessions().single().reps)
        assertNotNull("the camera's range of motion is kept", savedSessions().single().bestAngle)
    }

    // ---------- Timed holds ----------

    /** Shows the camera the exercise's own figure for [seconds], in position or out of it. */
    private fun SessionViewModel.showFigure(exercise: ExerciseDefinition, inPosition: Boolean, seconds: Int) {
        val pose = DemoPoses.poseAt(exercise, if (inPosition) 1f else 0f)
        val frame = PoseFrame(DemoPoses.landmarks(pose, front = exercise.cameraView == CameraView.FRONT), 1000, 1000, 0)
        repeat(seconds * 10) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(100))
            onPose(frame)
        }
    }

    @Test
    fun `the camera times each hold, rests between sets and saves the holds as reps`() = sessionTest {
        val plank = Exercises.PLANK_HOLD
        val vm = viewModel(exercise = plank.id, reps = 2, sets = 2, planItem = 7)
        assertEquals(CountingMode.CAMERA, vm.startMode)
        startAndGetReady(vm)
        assertEquals(HoldStatus.WAITING, vm.state.value.hold!!.status)

        vm.showFigure(plank, inPosition = true, seconds = 6)
        assertEquals(HoldStatus.HOLDING, vm.state.value.hold!!.status)
        assertEquals(0, vm.state.value.reps)
        vm.showFigure(plank, inPosition = false, seconds = 2)
        assertEquals("letting go loses the time", 0L, vm.state.value.hold!!.heldMs)

        vm.showFigure(plank, inPosition = true, seconds = 11)
        assertEquals(1, vm.state.value.reps)
        assertNull("a hold is only counted when it is good, so it has no accuracy", vm.state.value.accuracy)
        vm.showFigure(plank, inPosition = false, seconds = 2)
        vm.showFigure(plank, inPosition = true, seconds = 11)
        runCurrent()
        assertEquals(SessionPhase.RESTING, vm.state.value.phase)

        vm.skipCountdown()
        repeat(2) {
            vm.showFigure(plank, inPosition = false, seconds = 2)
            vm.showFigure(plank, inPosition = true, seconds = 11)
        }
        runCurrent()
        assertEquals(SessionPhase.SUMMARY, vm.state.value.phase)
        val saved = savedSessions().single()
        assertEquals(4, saved.reps)
        assertNull("a hold has no range of motion to report", saved.bestAngle)
    }

    @Test
    fun `a hold lasts as long as the doctor chose, with the camera and without`() = sessionTest {
        val balance = Exercises.SINGLE_LEG_BALANCE
        val vm = viewModel(exercise = balance.id, reps = 2, hold = 25)
        startAndGetReady(vm)
        vm.showFigure(balance, inPosition = true, seconds = 24)
        assertEquals("ten seconds is no longer enough", 0, vm.state.value.reps)
        vm.showFigure(balance, inPosition = true, seconds = 2)
        assertEquals(1, vm.state.value.reps)

        val timed = viewModel(exercise = balance.id, reps = 2, hold = 25)
        timed.startTapCounting()
        runCurrent()
        timed.skipCountdown()
        timed.startHoldTimer()
        advanceTimeBy(24_000)
        runCurrent()
        assertEquals(0, timed.state.value.reps)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, timed.state.value.reps)
    }

    @Test
    fun `with no time chosen a hold lasts ten seconds, and a movement never has one`() = sessionTest {
        for (none in listOf(null, 0)) assertEquals(10, viewModel(exercise = Exercises.PLANK_HOLD.id, hold = none).exercise.hold!!.seconds)
        assertNull(viewModel(hold = 30).exercise.hold)
    }

    @Test
    fun `pausing in the middle of a hold starts that hold again`() = sessionTest {
        val balance = Exercises.SINGLE_LEG_BALANCE
        val vm = viewModel(exercise = balance.id, reps = 3)
        startAndGetReady(vm)
        vm.showFigure(balance, inPosition = true, seconds = 8)
        vm.togglePause()
        assertEquals(0L, vm.state.value.hold!!.heldMs)
        vm.showFigure(balance, inPosition = true, seconds = 5)
        assertEquals("the timer ran while paused", 0L, vm.state.value.hold!!.heldMs)
        vm.togglePause()
        vm.showFigure(balance, inPosition = true, seconds = 5)
        assertEquals(0, vm.state.value.reps)
        vm.showFigure(balance, inPosition = true, seconds = 6)
        assertEquals(1, vm.state.value.reps)
    }

    @Test
    fun `without the camera the patient starts the timer, and it counts the hold`() = sessionTest {
        val vm = viewModel(exercise = Exercises.TANDEM_BALANCE.id, reps = 2)
        vm.startTapCounting()
        runCurrent()
        vm.startHoldTimer()
        assertEquals("not while getting ready", HoldStatus.WAITING, vm.state.value.hold!!.status)
        vm.skipCountdown()

        vm.tapRep()
        assertEquals("a hold cannot be tapped without being held", 0, vm.state.value.reps)

        vm.startHoldTimer()
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals(4_000L, vm.state.value.hold!!.heldMs)
        vm.stopHoldTimer()
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals("a hold stopped early does not count", 0, vm.state.value.reps)

        vm.startHoldTimer()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(1, vm.state.value.reps)
        assertEquals(HoldStatus.DONE, vm.state.value.hold!!.status)

        vm.startHoldTimer()
        advanceTimeBy(5_000)
        vm.togglePause()
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals("the timer ran on while paused", 1, vm.state.value.reps)
        vm.togglePause()
        vm.startHoldTimer()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(SessionPhase.SUMMARY, vm.state.value.phase)
        assertEquals(CountingMode.TAP, vm.state.value.result!!.countingMode)
        assertEquals(2, savedSessions().single().reps)
    }

    @Test
    fun `stopping for pain in the middle of a timed hold does not count it`() = sessionTest {
        val vm = viewModel(exercise = Exercises.PLANK_HOLD.id, reps = 2)
        vm.startTapCounting()
        runCurrent()
        vm.skipCountdown()
        vm.startHoldTimer()
        advanceTimeBy(6_000)
        vm.finish(stoppedForPain = true)
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(SessionPhase.SUMMARY, vm.state.value.phase)
        assertEquals(0, savedSessions().single().reps)
    }

    @Test
    fun `a retired exercise in an old plan is still counted, by tapping`() = sessionTest {
        val vm = viewModel(exercise = Exercises.CLAMSHELL_BAND.id)
        assertEquals(Exercises.CLAMSHELL_BAND, vm.exercise)
        assertEquals(CountingMode.TAP, vm.startMode)
    }
}
