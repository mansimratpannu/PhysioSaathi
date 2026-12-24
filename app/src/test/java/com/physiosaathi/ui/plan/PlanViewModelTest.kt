@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.plan

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.PlanJson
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

/** The patient reads their plan here. Only things from before a doctor's plan can be taken away. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PlanViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val settings = SettingsRepository(MemoryPreferences())
    private val vm by lazy { PlanViewModel(PlanRepository(database), HistoryRepository(database), settings) }
    private val today = todayEpochDay()

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    private suspend fun squat(from: Long = today - 10): PlanExerciseEntity {
        val row = PlanExerciseEntity(exerciseId = "mini_squat", side = Side.LEFT, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = from)
        return row.copy(id = database.planDao().insertExercise(row))
    }

    @Test
    fun `something added before any doctor's plan can be removed, and its history stays`() = runTest(main.dispatcher.scheduler) {
        val old = squat()
        assertTrue(vm.state.first { !it.loading }.isOwnOldPlan)

        vm.remove(old).join()

        assertTrue(vm.state.first { it.isEmpty && !it.loading }.exercises.isEmpty())
        assertEquals(today - 1, database.planDao().getExercises().single().endDay)
    }

    @Test
    fun `the doctor's plan cannot be changed from here`() = runTest(main.dispatcher.scheduler) {
        settings.setDoctorPlan(PlanJson.writeStored(StoredPlan(1, DoctorPlan(note = "Slowly"), "Dr Rao")))
        val row = squat()
        val state = vm.state.first { !it.loading }
        assertFalse(state.isOwnOldPlan)
        assertEquals("Dr Rao", state.fromDoctor?.doctorName)

        vm.remove(row).join()

        assertEquals(listOf(row), database.planDao().getExercises())
    }

    @Test
    fun `a card knows how many of today's times are done`() = runTest(main.dispatcher.scheduler) {
        val row = squat()
        assertEquals(mapOf(row.id to 0), vm.state.first { !it.loading }.doneToday)

        database.sessionDao().insert(
            SessionEntity(
                planExerciseId = row.id, exerciseId = row.exerciseId, side = row.side, day = today,
                startedAtMillis = 1_000, durationMs = 60_000, targetReps = 20, reps = 20,
                repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = false, bestAngle = null,
            ),
        )

        assertEquals(1, vm.state.first { it.doneToday[row.id] != 0 }.doneToday[row.id])
    }
}
