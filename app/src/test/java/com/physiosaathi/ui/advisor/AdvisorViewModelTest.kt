@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.advisor

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WalkRepository
import com.physiosaathi.sync.AiAdvisorRepository
import com.physiosaathi.sync.AiModel
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.WeightRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.WeightProgress
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The advisor screen: the advice it shows, the weighings it records, and the two buttons that
 * change the plan. Neither button may change more than it says.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AdvisorViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database: PhysioDatabase = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val settings = SettingsRepository(MemoryPreferences())
    private val plan = PlanRepository(database)
    private val today = todayEpochDay()
    private val made = mutableListOf<AdvisorViewModel>()

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private fun TestScope.viewModel() =
        AdvisorViewModel(settings, plan, WeightRepository(database, settings), HistoryRepository(database), WalkRepository(database), AiAdvisorRepository(AiModel { null }, null) { today })
            .also {
                made += it
                runCurrent()
            }

    private val kneePatient = PatientProfile(
        goal = Goal.RECOVER,
        ageYears = 58,
        heightCm = 165,
        weightKg = 74f,
        affectedAreas = setOf(BodyPart.KNEE),
        affectedSide = Side.LEFT,
    )

    private suspend fun insert(row: PlanExerciseEntity) = row.copy(id = database.planDao().insertExercise(row))

    @Test
    fun `adding a suggestion puts it in the plan at the suggested amount, and it is not offered twice`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.save(kneePatient).join()
        val advice = vm.advice.first { it != null && (it.recommended + it.optional).isNotEmpty() }!!
        val suggestion = (advice.recommended + advice.optional).first()

        vm.addToPlan(suggestion).join()

        val row = database.planDao().getExercises().single()
        assertEquals(suggestion.exercise.id, row.exerciseId)
        assertEquals(suggestion.side, row.side)
        assertEquals(suggestion.dose.sets, row.sets)
        assertEquals(suggestion.dose.repsPerSet, row.repsPerSet)
        assertEquals(suggestion.dose.timesPerDay, row.timesPerDay)
        assertEquals(today, row.startDay)
        assertTrue(suggestion.exercise.id to suggestion.side in vm.alreadyPlanned.first { it.isNotEmpty() })
    }

    @Test
    fun `a weighing is recorded and becomes the profile's weight`() = runTest(main.dispatcher.scheduler) {
        settings.setProfile(kneePatient)
        val vm = viewModel()

        vm.recordWeight(72.5f).join()

        assertEquals(72.5f, vm.review.first { it?.latestKg != null }!!.latestKg!!, 0.001f)
        assertEquals(72.5f, settings.currentProfile().weightKg!!, 0.001f)
    }

    @Test
    fun `a weighing no person could weigh is ignored`() = runTest(main.dispatcher.scheduler) {
        settings.setProfile(kneePatient)
        val vm = viewModel()

        vm.recordWeight(7.25f).join()   // a slip of the decimal point

        assertTrue(database.weightDao().all().isEmpty())
        assertEquals(74f, settings.currentProfile().weightKg!!, 0.001f)
        assertNull(vm.review.value?.latestKg)
    }

    @Test
    fun `accepting the suggestion adds a rep to each exercise from today, and raises the step goal`() = runTest(main.dispatcher.scheduler) {
        val squat = insert(PlanExerciseEntity(exerciseId = "mini_squat", side = Side.LEFT, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = today - 10))
        val goalBefore = settings.currentStepGoal()
        val vm = viewModel()

        vm.acceptSuggestion().join()

        val rows = database.planDao().getExercises()
        val now = rows.single { it.endDay == null }
        assertEquals(10 + WeightProgress.EXTRA_REPS_PER_SET, now.repsPerSet)
        assertEquals(today, now.startDay)
        assertEquals("last week's plan is kept as it was", 10, rows.single { it.id == squat.id }.repsPerSet)
        assertEquals(today - 1, rows.single { it.id == squat.id }.endDay)
        assertEquals(WeightProgress.raisedStepGoal(goalBefore), settings.currentStepGoal())
    }

    /**
     * Found while writing these tests, and fixed in the same change (WeightRepository).
     *
     * The button went through every row in the plan table, including exercises the patient had
     * already removed and the old versions of ones they had changed. Each of those came back
     * into the plan as a new active exercise, and its real end date was overwritten with
     * yesterday's, so the history said it had been done until yesterday.
     */
    @Test
    fun `accepting the suggestion leaves removed exercises and old versions alone`() = runTest(main.dispatcher.scheduler) {
        val removed = insert(PlanExerciseEntity(exerciseId = "heel_raise", side = Side.EITHER, sets = 2, repsPerSet = 8, timesPerDay = 1, startDay = today - 30, endDay = today - 20))
        val oldVersion = insert(PlanExerciseEntity(exerciseId = "mini_squat", side = Side.LEFT, sets = 2, repsPerSet = 8, timesPerDay = 2, startDay = today - 30, endDay = today - 15))
        insert(PlanExerciseEntity(exerciseId = "mini_squat", side = Side.LEFT, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = today - 14))
        val vm = viewModel()

        vm.acceptSuggestion().join()

        val rows = database.planDao().getExercises()
        val active = rows.filter { it.endDay == null }
        assertEquals("only the one exercise the patient is doing now", listOf("mini_squat"), active.map { it.exerciseId })
        assertEquals(11, active.single().repsPerSet)
        assertEquals("a removed exercise keeps its own end date", today - 20, rows.single { it.id == removed.id }.endDay)
        assertEquals("an old version keeps its own end date", today - 15, rows.single { it.id == oldVersion.id }.endDay)
        assertEquals(4, rows.size)
    }
}
