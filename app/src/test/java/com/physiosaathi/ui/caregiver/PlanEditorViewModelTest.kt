@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.caregiver

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanExercise
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.domain.PlanProblem
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupJson
import com.physiosaathi.sync.BackupProfile
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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

/** A doctor writing a plan. It replaces everything the patient has, so it must start from that. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PlanEditorViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val server = ScriptedCaregiverServer()
    private val settings = SettingsRepository(MemoryPreferences())
    private val repo = CaregiverRepository(
        settings = settings,
        cache = ScriptedCaregiverCache(),
        apiFactory = { server },
        encryptToken = { "enc:$it" },
        decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
    )
    private val email = "mother@example.com"
    private val made = mutableListOf<PlanEditorViewModel>()
    private val today = todayEpochDay()
    private val sentBefore = DoctorPlan("Slowly", listOf(PlanExercise("mini_squat", Side.LEFT)), listOf(PlanMedicine("Calcium", "1 tablet", listOf(480))))

    @After
    fun tearDown() = made.forEach { it.viewModelScope.cancel() }

    private suspend fun TestScope.editor(): PlanEditorViewModel {
        settings.setCaregiverSession("rao@example.com", "enc:server-token")
        return PlanEditorViewModel(repo, LinkedPatient(email, 1, null, LinkRole.DOCTOR)).also { made += it; advanceUntilIdle() }
    }

    @Test
    fun `it starts from the plan sent last`() = runTest(main.dispatcher.scheduler) {
        server.plans[email] = StoredPlan(4, sentBefore)
        val s = editor().state.value
        assertTrue(s.loaded)
        assertEquals(sentBefore, s.plan)
        assertEquals(4, s.rev)
        assertFalse(s.hasUnsentChanges)
        assertFalse("nothing new to send", s.canSend)
    }

    @Test
    fun `with no plan yet it starts from what the patient's phone has`() = runTest(main.dispatcher.scheduler) {
        server.backupAnswers[email] = ApiResult.Ok(
            BackupJson.write(
                BackupSnapshot(
                    planExercises = listOf(PlanExerciseEntity(id = 1, exerciseId = "ankle_pump", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 3)),
                    medicines = listOf(MedicineEntity(id = 2, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today - 3)),
                ),
                BackupProfile(patientName = "Mother"),
                updatedAtMillis = 1,
            ),
        )
        val s = editor().state.value
        assertEquals(listOf("ankle_pump"), s.plan.exercises.map { it.exerciseId })
        assertEquals(listOf("Calcium"), s.plan.medicines.map { it.name })
        assertTrue("good as it is, so it can be sent as it is", s.canSend)
    }

    @Test
    fun `nothing can be written while what they have now is unknown`() = runTest(main.dispatcher.scheduler) {
        server.planError = SyncErrorKind.OFFLINE
        val vm = editor()
        vm.setNote("x"); vm.addExercise("mini_squat"); vm.review(); vm.send()
        advanceUntilIdle()
        assertFalse(vm.state.value.loaded)
        assertEquals(SyncErrorKind.OFFLINE, vm.state.value.error)
        assertEquals(DoctorPlan(), vm.state.value.plan)
        assertTrue(server.calls.none { it.startsWith("sendPlan") })
    }

    @Test
    fun `a one-sided exercise goes on the left, then the right, then no more`() = runTest(main.dispatcher.scheduler) {
        val vm = editor()
        repeat(3) { vm.addExercise("hip_abduction") }
        assertEquals(listOf(Side.LEFT, Side.RIGHT), vm.state.value.plan.exercises.map { it.side })
    }

    @Test
    fun `nothing is sent until the doctor has looked once more`() = runTest(main.dispatcher.scheduler) {
        server.plans[email] = StoredPlan(4, sentBefore)
        val vm = editor()
        vm.removeMedicine(0)
        vm.send()
        advanceUntilIdle()
        assertTrue(server.calls.none { it.startsWith("sendPlan") })
        assertEquals("what stops is named", listOf("Calcium"), vm.state.value.stoppedMedicines.map { it.name })

        vm.review()
        assertTrue(vm.state.value.confirming)
        vm.send()
        advanceUntilIdle()
        assertTrue("sendPlan:$email:4" in server.calls)
        assertEquals(5, vm.state.value.sent?.rev)
        assertFalse(vm.state.value.hasUnsentChanges)
    }

    @Test
    fun `an empty plan is refused with the reason, which goes when something is added`() = runTest(main.dispatcher.scheduler) {
        val vm = editor()
        vm.review()
        assertEquals(PlanProblem.EMPTY, vm.state.value.problem)
        assertFalse(vm.state.value.confirming)
        vm.addCustomExercise("Towel stretch")
        assertNull(vm.state.value.problem)
    }

    @Test
    fun `a plan changed elsewhere is not overwritten, and the draft is still there`() = runTest(main.dispatcher.scheduler) {
        server.plans[email] = StoredPlan(4, sentBefore)
        val vm = editor()
        vm.setNote("Faster")
        server.sendPlanError = SyncErrorKind.PLAN_CHANGED
        vm.review(); vm.send()
        advanceUntilIdle()
        assertEquals(SyncErrorKind.PLAN_CHANGED, vm.state.value.error)
        assertEquals("Faster", vm.state.value.plan.note)
        assertNull(vm.state.value.sent)
        assertFalse(vm.state.value.busy)
    }
}
