@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.profile

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.BmiBand
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.settings.SettingsViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
import java.time.LocalDate

/**
 * The profile screen's logic: what the goal decides, the body-measurement rules,
 * and saving name/doctor/visit/measurements through the settings ViewModel the
 * profile screen edits with. (The screen itself is layout; HistoryViewModel's
 * awards, shown on it, are tested in HistoryViewModelTest.)
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ProfileLogicTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private val made = mutableListOf<SettingsViewModel>()

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private fun viewModel(): SettingsViewModel {
        val accounts = AccountRepository(dao, settings)
        val sync = SyncRepository(database.backupDao(), settings, apiFactory = { FakeBackupServer() })
        return SettingsViewModel(context, settings, database, accounts, sync, FakeGoogleAccounts(context))
            .also { made += it }
    }

    // ----- what the goal decides ----------------------------------------------------------------

    @Test
    fun `only recovering asks about the injury, standing is asked where balance matters`() {
        assertTrue(Goal.RECOVER.asksAboutInjury)
        for (goal in Goal.entries - Goal.RECOVER) assertFalse(goal.name, goal.asksAboutInjury)

        assertTrue(Goal.RECOVER.asksAboutStanding)
        assertTrue(Goal.MANAGE_CONDITION.asksAboutStanding)
        assertFalse(Goal.LOSE_WEIGHT.asksAboutStanding)
        assertFalse(Goal.GET_STRONGER.asksAboutStanding)
        assertFalse(Goal.STAY_HEALTHY.asksAboutStanding)
    }

    @Test
    fun `joint range and camera follow the goal, steps and reminders are for everyone`() {
        assertTrue(Goal.RECOVER.showsJointRange)
        assertTrue(Goal.MANAGE_CONDITION.showsJointRange)
        assertFalse(Goal.LOSE_WEIGHT.showsJointRange)
        assertFalse(Goal.STAY_HEALTHY.showsJointRange)

        assertTrue(Goal.RECOVER.needsCamera)
        assertTrue(Goal.GET_STRONGER.needsCamera)
        assertFalse(Goal.LOSE_WEIGHT.needsCamera)
        for (goal in Goal.entries) {
            assertTrue(goal.needsActivity)
            assertTrue(goal.needsNotifications)
        }
    }

    // ----- body measurements ----------------------------------------------------------------------

    @Test
    fun `bmi needs both numbers and believable ones`() {
        assertNull(PatientProfile(heightCm = 170).bmi)
        assertNull(PatientProfile(weightKg = 70f).bmi)
        assertNull("a height typed in metres is a slip", PatientProfile(heightCm = 2, weightKg = 70f).bmi)
        assertNull(PatientProfile(heightCm = 170, weightKg = 700f).bmi)
        val bmi = PatientProfile(heightCm = 170, weightKg = 72.25f).bmi!!
        assertEquals(25f, bmi, 0.01f)
    }

    @Test
    fun `bmi bands use the Asian cut-offs the app documents`() {
        fun band(weightKg: Float) = PatientProfile(heightCm = 100, weightKg = weightKg).bmiBand
        // At 100cm the BMI is the weight, so the boundaries are exact.
        assertEquals(BmiBand.UNDERWEIGHT, band(18.4f))
        assertEquals(BmiBand.HEALTHY, band(18.5f))
        assertEquals(BmiBand.HEALTHY, band(22.9f))
        assertEquals(BmiBand.OVERWEIGHT, band(23f))
        assertEquals(BmiBand.OVERWEIGHT, band(27.4f))
        assertEquals(BmiBand.HIGH, band(27.5f))
        assertNull(PatientProfile().bmiBand)
    }

    @Test
    fun `answered, extra weight, older adult and affected areas`() {
        assertFalse(PatientProfile().isAnswered)
        assertTrue(PatientProfile(goal = Goal.STAY_HEALTHY).isAnswered)
        assertTrue(PatientProfile(ageYears = 70).isAnswered)
        assertTrue(PatientProfile(affectedAreas = setOf(BodyPart.KNEE)).isAnswered)

        assertFalse(PatientProfile(heightCm = 170, weightKg = 60f).carriesExtraWeight)
        assertTrue(PatientProfile(heightCm = 170, weightKg = 80f).carriesExtraWeight)

        assertFalse(PatientProfile(ageYears = 64).olderAdult)
        assertTrue(PatientProfile(ageYears = 65).olderAdult)
        assertFalse(PatientProfile().olderAdult)

        val profile = PatientProfile(affectedAreas = setOf(BodyPart.KNEE, BodyPart.HIP))
        assertTrue(profile.affects(BodyPart.KNEE))
        assertFalse(profile.affects(BodyPart.NECK))
    }

    // ----- saving through the ViewModel the profile screen uses --------------------------------------

    @Test
    fun `name and doctor are trimmed and saved, the account is shown`() =
        runTest(main.dispatcher.scheduler) {
            dao.put(accountRow())
            val vm = viewModel()
            advanceUntilIdle()
            assertEquals("mansi@example.com", vm.account.first { it != null }?.email)

            vm.saveDetails("  Mansi Pannu ", " Dr Kaur ", LocalDate.now().plusDays(14))
            advanceUntilIdle()
            val saved = vm.settings.first { it?.patientName == "Mansi Pannu" }!!
            assertEquals("Dr Kaur", saved.doctorName)
            assertEquals(LocalDate.now().plusDays(14), saved.nextVisit)
        }

    @Test
    fun `moving a visit that has happened remembers it as the last visit`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            val pastVisit = LocalDate.now().minusDays(3)
            vm.saveDetails("Mansi", "Dr Kaur", pastVisit)
            advanceUntilIdle()
            vm.settings.first { it?.nextVisit == pastVisit }

            vm.saveDetails("Mansi", "Dr Kaur", LocalDate.now().plusDays(21))
            advanceUntilIdle()
            val saved = vm.settings.first { it?.lastVisit == pastVisit }!!
            assertEquals(LocalDate.now().plusDays(21), saved.nextVisit)
        }

    @Test
    fun `measurements and goal round-trip through settings`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        val profile = PatientProfile(
            goal = Goal.RECOVER, ageYears = 68, heightCm = 162, weightKg = 71.5f,
            affectedAreas = setOf(BodyPart.KNEE), unsteady = true,
        )
        vm.setProfile(profile)
        advanceUntilIdle()
        val saved = vm.settings.first { it?.profile?.goal == Goal.RECOVER }!!
        assertEquals(profile, saved.profile)
        assertTrue(saved.profile.olderAdult)
    }

    @Test
    fun `step goal and stride are saved as given`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.setStepGoal(5_000)
        vm.setStrideCm(68.5f)
        advanceUntilIdle()
        val saved = vm.settings.first { it?.stepGoal == 5_000 }!!
        assertEquals(68.5f, saved.strideCm)

        vm.setStrideCm(null)
        advanceUntilIdle()
        assertNull(vm.settings.first { it?.strideCm == null }!!.strideCm)
    }

    @Test
    fun `goal can be changed after onboarding and step goal is bounded`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            vm.setProfile(PatientProfile(goal = Goal.RECOVER))
            advanceUntilIdle()
            vm.settings.first { it?.profile?.goal == Goal.RECOVER }

            // The profile screen's goal picker writes exactly this.
            vm.setProfile(PatientProfile(goal = Goal.STAY_HEALTHY))
            advanceUntilIdle()
            assertEquals(
                Goal.STAY_HEALTHY,
                vm.settings.first { it?.profile?.goal == Goal.STAY_HEALTHY }!!.profile.goal,
            )

            vm.setStepGoal(1)
            advanceUntilIdle()
            assertEquals(100, vm.settings.first { it?.stepGoal == 100 }!!.stepGoal)
            vm.setStepGoal(999_999)
            advanceUntilIdle()
            assertEquals(30_000, vm.settings.first { it?.stepGoal == 30_000 }!!.stepGoal)
        }
}
