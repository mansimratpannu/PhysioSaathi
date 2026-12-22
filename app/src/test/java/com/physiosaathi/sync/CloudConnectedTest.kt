package com.physiosaathi.sync

import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.testing.MemoryPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression: backup ON but Family & doctor said "connect backup first"
 * because the settings flag was false while the Firebase session was live
 * (e.g. after restoring an encrypted copy). The session is the truth.
 */
class CloudConnectedTest {

    @Test
    fun `live session heals a false flag`() = runTest {
        val settings = SettingsRepository(MemoryPreferences())
        assertFalse(settings.cloudConnected())
        assertTrue(settings.cloudConnectedEffective(hasLiveSession = true))
        assertTrue("flag self-heals", settings.cloudConnected())
    }

    @Test
    fun `no session and no token stays disconnected`() = runTest {
        val settings = SettingsRepository(MemoryPreferences())
        assertFalse(settings.cloudConnectedEffective(hasLiveSession = false))
        assertFalse(settings.cloudConnected())
    }

    @Test
    fun `restore preserves cloud connection and backup consent`() = runTest {
        val settings = SettingsRepository(MemoryPreferences())
        settings.setCloudConnected(true)
        settings.setBackupAllowed(true)
        settings.restorePatientDetails(
            patientName = "Test",
            doctorName = "Dr",
            nextVisitEpochDay = null,
            lastVisitEpochDay = null,
            profile = PatientProfile(),
            stepGoal = 4000,
            strideCm = null,
        )
        assertTrue(settings.cloudConnected())
        assertTrue(settings.backupAllowed())
    }
}
