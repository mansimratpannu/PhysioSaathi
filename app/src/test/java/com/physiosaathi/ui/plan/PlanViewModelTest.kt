package com.physiosaathi.ui.plan

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MainDispatcherRule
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

/**
 * The plan editor. What matters is that a change to the plan never rewrites the past: the
 * history and the doctor's report are measured against what the plan was on each day.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PlanViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database: PhysioDatabase = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    // Made on first use, inside a test: a ViewModel binds to the Main dispatcher when it is
    // created, and the test dispatcher is only in place once the rule has started.
    private val vm by lazy { PlanViewModel(PlanRepository(database)) }
    private val today = todayEpochDay()

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    private suspend fun everyRow() = database.planDao().getExercises()

    private suspend fun earlierExercise(id: String = "mini_squat", side: Side = Side.LEFT): PlanExerciseEntity {
        val row = PlanExerciseEntity(exerciseId = id, side = side, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = today - 10)
        return row.copy(id = database.planDao().insertExercise(row))
    }

    @Test
    fun `a new exercise goes in from today with what was typed`() = runTest(main.dispatcher.scheduler) {
        vm.save(ExerciseDraft("mini_squat", Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2), editing = null).join()

        val item = vm.exercises.first { it.isNotEmpty() }.single()
        assertEquals("mini_squat", item.exerciseId)
        assertEquals(Side.LEFT, item.side)
        assertEquals(3, item.sets)
        assertEquals(12, item.repsPerSet)
        assertEquals(2, item.timesPerDay)
        assertEquals(today, item.startDay)
    }

    @Test
    fun `the same exercise on the same side is a duplicate, the other side is not`() = runTest(main.dispatcher.scheduler) {
        vm.save(ExerciseDraft("mini_squat", Side.LEFT), editing = null).join()
        val saved = vm.exercises.first { it.isNotEmpty() }.single()

        assertTrue(vm.isDuplicate(ExerciseDraft("mini_squat", Side.LEFT), editing = null))
        assertFalse(vm.isDuplicate(ExerciseDraft("mini_squat", Side.RIGHT), editing = null))
        assertFalse("an item is not a duplicate of itself", vm.isDuplicate(ExerciseDraft("mini_squat", Side.LEFT), editing = saved))
    }

    @Test
    fun `changing an exercise added today just changes it`() = runTest(main.dispatcher.scheduler) {
        vm.save(ExerciseDraft("mini_squat", Side.LEFT, repsPerSet = 10), editing = null).join()
        val saved = vm.exercises.first { it.isNotEmpty() }.single()

        vm.save(ExerciseDraft("mini_squat", Side.LEFT, repsPerSet = 15), editing = saved).join()

        assertEquals(15, vm.exercises.first { it.singleOrNull()?.repsPerSet == 15 }.single().repsPerSet)
        assertEquals("no history row for a same-day change", 1, everyRow().size)
    }

    @Test
    fun `changing an older exercise keeps the old version as history`() = runTest(main.dispatcher.scheduler) {
        val old = earlierExercise()

        vm.save(ExerciseDraft("mini_squat", Side.LEFT, sets = 3, repsPerSet = 15), editing = old).join()

        val shown = vm.exercises.first { it.singleOrNull()?.repsPerSet == 15 }.single()
        assertEquals(today, shown.startDay)
        val rows = everyRow()
        assertEquals(2, rows.size)
        val past = rows.single { it.id == old.id }
        assertEquals("the old version ends yesterday", today - 1, past.endDay)
        assertEquals("and still says what was done then", 10, past.repsPerSet)
    }

    @Test
    fun `removing an older exercise hides it but keeps its history`() = runTest(main.dispatcher.scheduler) {
        val old = earlierExercise()
        assertEquals(1, vm.exercises.first { it.isNotEmpty() }.size)

        vm.remove(old).join()

        assertTrue(vm.exercises.first { it.isEmpty() }.isEmpty())
        assertEquals(today - 1, everyRow().single().endDay)
    }

    @Test
    fun `removing an exercise added today deletes it outright`() = runTest(main.dispatcher.scheduler) {
        vm.save(ExerciseDraft("ankle_pump", Side.EITHER), editing = null).join()
        val added = vm.exercises.first { it.isNotEmpty() }.single()

        vm.remove(added).join()

        assertTrue(everyRow().isEmpty())
    }

    @Test
    fun `a medicine is saved tidied, with its times in order, and removed again`() = runTest(main.dispatcher.scheduler) {
        vm.saveMedicine("  Paracetamol ", " 500 mg ", listOf(20 * 60, 8 * 60, 14 * 60), editing = null).join()

        val medicine = vm.medicines.first { it.isNotEmpty() }.single()
        assertEquals("Paracetamol", medicine.name)
        assertEquals("500 mg", medicine.dose)
        assertEquals(listOf(8 * 60, 14 * 60, 20 * 60), medicine.timesOfDay)

        vm.removeMedicine(medicine).join()
        assertTrue(vm.medicines.first { it.isEmpty() }.isEmpty())
    }
}
