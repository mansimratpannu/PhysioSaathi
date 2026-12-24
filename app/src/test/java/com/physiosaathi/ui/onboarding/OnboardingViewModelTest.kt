package com.physiosaathi.ui.onboarding

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Goal
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.caregiver.ScriptedCaregiverCache
import com.physiosaathi.ui.caregiver.ScriptedCaregiverServer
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

/** The name is the only answer setup insists on, and it is asked for once: at sign-up, or here. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class OnboardingViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private val vm by lazy {
        val server = FakeBackupServer()
        OnboardingViewModel(
            settings,
            AccountRepository(dao, settings, cloud = { server }),
            SyncRepository(database.backupDao(), settings, apiFactory = { server }),
            CaregiverRepository(
                settings, ScriptedCaregiverCache(), apiFactory = { ScriptedCaregiverServer() },
                encryptToken = { "enc:$it" }, decryptToken = { it.removePrefix("enc:") },
            ),
        )
    }

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    @Test
    fun `a name given at sign-up is not asked for again`() = runTest(main.dispatcher.scheduler) {
        dao.put(accountRow())
        vm.loginFinished()
        assertFalse(vm.state.first { it.signedIn }.askName)

        vm.setGoal(Goal.RECOVER)
        vm.next()
        vm.nextFromAboutYou()

        assertEquals(OnboardingStep.DOCTOR, vm.state.value.step)
    }

    @Test
    fun `an account without a name is asked for one, and cannot go on without it`() =
        runTest(main.dispatcher.scheduler) {
            dao.put(accountRow().copy(displayName = ""))
            vm.loginFinished()
            assertTrue(vm.state.first { it.signedIn }.askName)

            vm.next()
            vm.nextFromAboutYou()
            assertEquals(OnboardingStep.ABOUT_YOU, vm.state.value.step)
            assertTrue(vm.state.value.showNameError)

            vm.setPatientName("Mansi")
            assertTrue("the box stays while it is being typed in", vm.state.value.askName)
            vm.nextFromAboutYou()
            assertEquals(OnboardingStep.DOCTOR, vm.state.value.step)
        }

    @Test
    fun `finishing saves the name and the goal, and leaves the doctor and the visit empty`() =
        runTest(main.dispatcher.scheduler) {
            dao.put(accountRow())
            vm.loginFinished()
            vm.state.first { it.signedIn }
            vm.setGoal(Goal.RECOVER)
            vm.finish {}

            val saved = settings.settings.first { it.patientName.isNotEmpty() }
            assertEquals("Mansi", saved.patientName)
            assertEquals(Goal.RECOVER, saved.profile.goal)
            assertEquals("", saved.doctorName)
        }
}
