package com.physiosaathi.sync

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.db.WeightEntity
import com.physiosaathi.testing.inMemoryDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The backup format, above all that weighings now travel with it.
 *
 * Robolectric, because building and reading the snapshot needs a real org.json, which
 * plain JVM tests do not have (the same reason [SyncRepositoryTest] avoids it).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class BackupJsonTest {

    private val weights = listOf(
        WeightEntity(day = 20_000, kilograms = 82.5f, recordedAtMillis = 1_700_000_000_000),
        WeightEntity(day = 20_014, kilograms = 81.25f, recordedAtMillis = 1_701_200_000_000),
    )

    @Test
    fun `weighings survive a write and a read`() {
        val snapshot = BackupSnapshot(
            daySteps = listOf(DayStepsEntity(day = 20_014, steps = 4_321)),
            weights = weights,
        )
        val json = BackupJson.write(snapshot, BackupProfile(), updatedAtMillis = 1_701_300_000_000)

        assertTrue(json.has(Backup.Keys.WEIGHTS))
        val read = BackupJson.read(JSONObject(json.toString()))
        assertNotNull(read)
        assertEquals(weights, read!!.weights)
        assertEquals(snapshot.daySteps, read.daySteps)
    }

    @Test
    fun `a backup from before weighings were carried still restores`() {
        // Exactly what an older version wrote: no "weights" key at all.
        val old = JSONObject(
            """
            {
              "formatVersion": 1,
              "updatedAt": 1700000000000,
              "plan": [],
              "medicines": [],
              "sessions": [],
              "doses": [],
              "walks": [],
              "daySteps": [{"day": 20000, "steps": 1234}]
            }
            """.trimIndent(),
        )

        val read = BackupJson.read(old)
        assertNotNull(read)
        assertEquals(emptyList<WeightEntity>(), read!!.weights)
        assertEquals(listOf(DayStepsEntity(day = 20_000, steps = 1_234)), read.daySteps)
    }

    @Test
    fun `restoring replaces the weighings on the phone, it does not add to them`() = runBlocking {
        val db = inMemoryDatabase(ApplicationProvider.getApplicationContext())
        try {
            val dao = db.backupDao()
            dao.putWeights(listOf(WeightEntity(day = 19_000, kilograms = 90f, recordedAtMillis = 1)))
            assertEquals(1, dao.weights().size)

            dao.replaceAll(BackupSnapshot(weights = weights))
            assertEquals(weights, dao.weights())

            // An old backup carries no weighings, and a restore is whole: they go too,
            // rather than a restored history keeping this phone's trail mixed into it.
            dao.replaceAll(BackupSnapshot())
            assertTrue(dao.weights().isEmpty())
        } finally {
            db.close()
        }
    }
}
