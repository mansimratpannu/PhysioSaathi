package com.physiosaathi.sync

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.db.WeightEntity
import com.physiosaathi.engine.Side
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The layout of a patient's records in Firestore. Robolectric for a real org.json. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CloudRecordsTest {

    private val day = LocalDate.of(2026, 12, 22).toEpochDay()

    private fun session(id: Long, onDay: Long, angle: Float? = null) = SessionEntity(
        id = id, planExerciseId = 1, exerciseId = "mini_squat", side = Side.LEFT, day = onDay,
        startedAtMillis = 1_800_000_000_000 + id, durationMs = 60_000, targetReps = 10, reps = 9,
        repsWithWarning = 1, warningCounts = mapOf("lean_forward" to 1), stoppedForPain = false,
        bestAngle = angle,
    )

    private val snapshot = BackupSnapshot(
        planExercises = listOf(
            PlanExerciseEntity(id = 1, exerciseId = "mini_squat", side = Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2, startDay = day - 10),
            PlanExerciseEntity(id = 9, exerciseId = "plank_hold", side = Side.EITHER, sets = 2, repsPerSet = 3, timesPerDay = 1, startDay = day - 10, holdSeconds = 45),
        ),
        medicines = listOf(
            MedicineEntity(id = 3, name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = day - 10),
        ),
        sessions = listOf(session(1, day - 1, 95.5f), session(2, day), session(3, day)),
        daySteps = listOf(DayStepsEntity(day = day, steps = 1200)),
        weights = listOf(WeightEntity(day = day - 1, kilograms = 62.5f, recordedAtMillis = 1_800_000_000_000)),
    )

    private fun json(from: BackupSnapshot = snapshot) =
        BackupJson.write(from, BackupProfile(patientName = "Mansi"), updatedAtMillis = 5_000)

    @Test
    fun `records are kept one document to a day`() {
        val documents = CloudRecords.split(json())

        assertEquals(setOf("profile", "plan", "day_2026-12-21", "day_2026-12-22"), documents.keys)
        assertEquals(2, documents.getValue("day_2026-12-22").getJSONArray(Backup.Keys.SESSIONS).length())
        // The names the security rules accept, and no others.
        val allowed = Regex("^(profile|plan|day_[0-9]{4}-[0-9]{2}-[0-9]{2})$")
        assertTrue(documents.keys.all(allowed::matches))
    }

    @Test
    fun `what comes back from Firestore is what was sent`() {
        val stored = CloudRecords.split(json()).mapValues { (_, document) -> CloudRecords.toFirestore(document) }
        val back = CloudRecords.join(
            stored.mapValues { (_, data) -> CloudRecords.fromFirestore(data) },
            formatVersion = json().getInt(Backup.Keys.FORMAT_VERSION),
            updatedAtMillis = 5_000,
        )

        assertEquals(snapshot, BackupJson.read(back))
        assertEquals("Mansi", BackupJson.readProfile(back)?.patientName)
    }

    @Test
    fun `finishing one session changes one document`() {
        val before = CloudRecords.hashes(CloudRecords.split(json()))
        val after = CloudRecords.hashes(CloudRecords.split(json(snapshot.copy(sessions = snapshot.sessions + session(4, day)))))

        assertEquals(setOf("day_2026-12-22"), after.filter { before[it.key] != it.value }.keys)
    }

    @Test
    fun `an account with nothing in it still reads as an empty history`() {
        val empty = CloudRecords.join(emptyMap<String, JSONObject>(), json().getInt(Backup.Keys.FORMAT_VERSION), 1)
        assertEquals(BackupSnapshot(), BackupJson.read(empty))
    }
}
