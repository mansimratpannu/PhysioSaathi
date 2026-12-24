package com.physiosaathi.report

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DayTally
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.BackupJson
import com.physiosaathi.sync.BackupProfile
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.caregiver.ScriptedCaregiverCache
import com.physiosaathi.ui.caregiver.ScriptedCaregiverServer
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** The report a doctor makes about a patient, from the records the patient's phone saved. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PatientReportSourceTest {

    private val today = todayEpochDay()
    private val cache = ScriptedCaregiverCache()
    private val source = PatientReportSource(
        CaregiverRepository(SettingsRepository(MemoryPreferences()), cache, { ScriptedCaregiverServer() }),
        "asha@example.com",
    )

    private val squats = PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 30)
    private val calcium = MedicineEntity(id = 5, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today - 30)
    private fun session(day: Long) = SessionEntity(
        id = day, planExerciseId = 1, exerciseId = "mini_squat", side = Side.EITHER, day = day, startedAtMillis = day * 86_400_000L,
        durationMs = 60_000, targetReps = 10, reps = 10, repsWithWarning = 2, warningCounts = mapOf("lean_forward" to 2),
        stoppedForPain = false, bestAngle = 100f + (today - day), painLevel = 1, painScore = 4,
    )

    private fun noon(day: Long) = LocalDate.ofEpochDay(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun saved(records: BackupSnapshot, onDay: Long, lastVisit: Long? = null) {
        cache.savePatients(listOf(LinkedPatient("asha@example.com", 1, noon(onDay), LinkRole.DOCTOR, name = "asha")))
        val profile = BackupProfile(patientName = "Asha Rani", doctorName = "Dr Kaur", lastVisitEpochDay = lastVisit)
        cache.saveBackup("asha@example.com", BackupJson.write(records, profile, updatedAtMillis = noon(onDay)).toString())
    }

    @Test
    fun `days after the patient's phone last saved are not called missed`() = runTest {
        // Everything done every day, and then no word from the phone for ten days.
        saved(BackupSnapshot(planExercises = listOf(squats), sessions = (today - 30..today - 10).map(::session)), onDay = today - 10)
        assertEquals(today - 10, source.basis().lastDay)

        val report = source.report(today - 16, today - 10)
        assertEquals(DayTally(complete = 7, partial = 0, missed = 0), report.days)
        assertEquals(21, report.currentStreak)

        // Nor when somebody asks for the days since.
        val longer = source.report(today - 16, today)
        assertEquals(0, longer.days.missed)
        assertEquals(7, longer.sessions?.planned)
    }

    @Test
    fun `the doctor gets the same report as the patient`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val database = inMemoryDatabase(context)
        val settings = SettingsRepository(MemoryPreferences())
        settings.restorePatientDetails("Asha Rani", "Dr Kaur", null, today - 14, PatientProfile())
        database.planDao().insertExercise(squats)
        database.planDao().insertMedicine(calcium)
        (today - 12..today - 1).forEach { database.sessionDao().insert(session(it)) }
        val dose = DoseLogEntity(medicineId = 5, day = today - 3, timeOfDay = 480, takenAtMillis = 0)
        database.doseDao().insert(dose)
        val own = OwnReportSource(settings, HistoryRepository(database))
        val snapshot = BackupSnapshot(
            planExercises = database.planDao().getExercises(),
            medicines = database.planDao().getMedicines(),
            sessions = database.sessionDao().getBetween(0, today),
            doseLogs = database.doseDao().getBetween(0, today),
        )
        saved(snapshot, onDay = today, lastVisit = today - 14)

        assertEquals(own.basis(), source.basis())
        val mine = own.report(today - 14, today)
        assertEquals(12, mine.sessions?.done)
        assertEquals(mine, source.report(today - 14, today).copy(savedAtMillis = null))
        assertEquals(noon(today), source.report(today - 14, today).savedAtMillis)
        database.close()
    }

    @Test
    fun `steps travel too`() = runTest {
        saved(BackupSnapshot(daySteps = listOf(DayStepsEntity(day = today - 1, steps = 4_200))), onDay = today)
        assertEquals(4_200, source.report(today - 6, today).steps?.total)
    }

    @Test
    fun `without saved records there is no report, and not an empty one`() = runTest {
        assertTrue(runCatching { source.basis() }.isFailure)
        cache.savePatients(listOf(LinkedPatient("asha@example.com", 1, null, LinkRole.DOCTOR)))
        assertTrue(runCatching { source.basis() }.isFailure)
    }
}
