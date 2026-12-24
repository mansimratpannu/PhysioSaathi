@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.history

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WeightRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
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

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class WeightViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val settings = SettingsRepository(MemoryPreferences())
    private val vm by lazy { WeightViewModel(settings, WeightRepository(database, settings), HistoryRepository(database)) }
    private val profile = PatientProfile(goal = Goal.LOSE_WEIGHT, heightCm = 165, weightKg = 74f)

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    @Test
    fun `a weighing is recorded and becomes the profile's weight`() = runTest(main.dispatcher.scheduler) {
        settings.setProfile(profile)
        vm.record(72.5f).join()
        assertEquals(72.5f, vm.state.first { it.review.latestKg != null }.review.latestKg!!, 0.001f)
        assertEquals(72.5f, settings.currentProfile().weightKg!!, 0.001f)
    }

    @Test
    fun `a weighing no person could weigh is ignored`() = runTest(main.dispatcher.scheduler) {
        settings.setProfile(profile)
        vm.record(7.25f).join()   // a slip of the decimal point
        assertTrue(database.weightDao().all().isEmpty())
        assertEquals(74f, settings.currentProfile().weightKg!!, 0.001f)
    }

    @Test
    fun `weight is left out for somebody who came for something else and gave no figures`() {
        assertFalse(WeightUiState(PatientProfile(goal = Goal.RECOVER)).isShown)
        assertTrue(WeightUiState(profile).isShown)
        assertFalse("no scales for them", WeightUiState(profile.copy(goal = Goal.RECOVER)).following)
    }
}
