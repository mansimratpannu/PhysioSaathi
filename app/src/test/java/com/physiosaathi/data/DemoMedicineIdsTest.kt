package com.physiosaathi.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.physiosaathi.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which medicines are samples, as remembered in settings. */
class DemoMedicineIdsTest {

    private val settings = SettingsRepository(MemoryPreferences())

    @Test
    fun `no sample medicines until some are loaded`() = runTest {
        assertEquals(emptySet<Long>(), settings.demoMedicineIds())
        assertEquals(emptySet<Long>(), settings.settings.first().demoMedicineIds)
    }

    @Test
    fun `the ids are kept and can be cleared again`() = runTest {
        settings.setDemoMedicineIds(setOf(4L, 5L, 6L))
        assertEquals(setOf(4L, 5L, 6L), settings.demoMedicineIds())

        settings.setDemoMedicineIds(emptySet())
        assertEquals(emptySet<Long>(), settings.demoMedicineIds())
    }

    @Test
    fun `an edited sample medicine stays a sample`() = runTest {
        settings.setDemoMedicineIds(setOf(4L, 5L))
        settings.carryDemoMedicine(oldId = 5L, newId = 9L)
        assertEquals(setOf(4L, 5L, 9L), settings.demoMedicineIds())
    }

    @Test
    fun `editing the patient's own medicine does not make it a sample`() = runTest {
        settings.setDemoMedicineIds(setOf(4L))
        settings.carryDemoMedicine(oldId = 1L, newId = 2L)
        assertEquals(setOf(4L), settings.demoMedicineIds())

        settings.setDemoMedicineIds(emptySet())
        settings.carryDemoMedicine(oldId = 1L, newId = 2L)
        assertEquals(emptySet<Long>(), settings.demoMedicineIds())
    }

    @Test
    fun `clearing all settings forgets the samples too`() = runTest {
        settings.setDemoMedicineIds(setOf(4L))
        settings.clear()
        assertEquals(emptySet<Long>(), settings.demoMedicineIds())
    }
}

private class MemoryPreferences : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> get() = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val next = transform(state.value)
        state.value = next
        return next
    }
}
