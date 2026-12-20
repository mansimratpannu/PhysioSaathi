package com.physiosaathi.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * The database migrations, run for real.
 *
 * These are the only tests in this project that need a device or an emulator, because SQLite is
 * part of Android and not something a plain JUnit test can open. Run them with
 * `.\gradlew.bat connectedDebugAndroidTest`.
 *
 * What is at stake: a patient who has been using the app for months upgrades it, and their
 * sessions, doses and plan must still be there afterwards. A migration that drops a table or
 * misspells a column would lose a patient's whole history, and nothing in the unit tests can
 * catch that. [MigrationTestHelper] builds a database at the old version from the committed
 * schema JSON, runs the real migration, and then makes Room check the result against the new
 * schema column by column.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PhysioDatabase::class.java,
    )

    /** Version 2 added the angle and the pain level to a session. Old sessions keep their data. */
    @Test
    @Throws(IOException::class)
    fun migration1To2_keepsTheSessionsAlready() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO sessions
                    (id, planExerciseId, exerciseId, side, day, startedAtMillis, durationMs,
                     targetReps, reps, repsWithWarning, warningCounts, stoppedForPain)
                VALUES (1, NULL, 'mini_squat', 'LEFT', 20000, 1700000000000, 60000, 10, 8, 2, '', 0)
                """.trimIndent(),
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, PhysioDatabase.MIGRATION_1_2)

        db.query("SELECT exerciseId, reps, bestAngle, painLevel FROM sessions WHERE id = 1").use { c ->
            assertTrue("the session from version 1 should still be there", c.moveToFirst())
            assertEquals("mini_squat", c.getString(0))
            assertEquals(8, c.getInt(1))
            assertTrue("a session recorded before version 2 has no angle", c.isNull(2))
            assertTrue("and no pain level", c.isNull(3))
        }
    }

    /** Version 3 added the walks table. It must add that and touch nothing else. */
    @Test
    @Throws(IOException::class)
    fun migration2To3_addsWalksAndKeepsEverythingElse() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.execSQL(
                """
                INSERT INTO sessions
                    (id, planExerciseId, exerciseId, side, day, startedAtMillis, durationMs,
                     targetReps, reps, repsWithWarning, warningCounts, stoppedForPain,
                     bestAngle, painLevel)
                VALUES (1, NULL, 'heel_slide', 'RIGHT', 20100, 1700000000000, 90000, 10, 10, 0, '', 0, 128.5, 1)
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO medicines (id, name, dose, timesOfDay, startDay, endDay) " +
                    "VALUES (1, 'Paracetamol', '500 mg', '480,1200', 20000, NULL)",
            )
            db.execSQL("INSERT INTO dose_logs (id, medicineId, day, timeOfDay, takenAtMillis) VALUES (1, 1, 20100, 480, 1700000000000)")
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, PhysioDatabase.MIGRATION_2_3)

        // Nothing the patient had was lost.
        db.query("SELECT exerciseId, bestAngle, painLevel FROM sessions WHERE id = 1").use { c ->
            assertTrue("the session should have survived the upgrade", c.moveToFirst())
            assertEquals("heel_slide", c.getString(0))
            assertEquals(128.5, c.getDouble(1), 0.01)
            assertEquals(1, c.getInt(2))
        }
        db.query("SELECT name FROM medicines WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Paracetamol", c.getString(0))
        }
        db.query("SELECT COUNT(*) FROM dose_logs").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }

        // The new table exists, is empty, and takes a row of the shape the app writes.
        db.query("SELECT COUNT(*) FROM walks").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("a fresh walks table should start empty", 0, c.getInt(0))
        }
        db.execSQL(
            "INSERT INTO walks (day, startedAtMillis, durationMs, steps, metres, kilocalories, gait, strideCm, strideSource) " +
                "VALUES (20100, 1700000000000, 600000, 1200, 840, 55, 'WALK', 70.0, 'HEIGHT')",
        )
        db.query("SELECT steps, metres, kilocalories, gait, strideSource FROM walks").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1200, c.getInt(0))
            assertEquals(840, c.getInt(1))
            assertEquals(55, c.getInt(2))
            assertEquals("WALK", c.getString(3))
            assertEquals("HEIGHT", c.getString(4))
        }
    }

    /** A walk with no calorie estimate must be storable: that column is deliberately nullable. */
    @Test
    @Throws(IOException::class)
    fun migration2To3_allowsAWalkWithNoCalorieEstimate() {
        helper.createDatabase(TEST_DB, 2).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, PhysioDatabase.MIGRATION_2_3)

        db.execSQL(
            "INSERT INTO walks (day, startedAtMillis, durationMs, steps, metres, kilocalories, gait, strideCm, strideSource) " +
                "VALUES (20100, 1700000000000, 600000, 900, 630, NULL, 'RUN', 85.0, 'AVERAGE')",
        )
        db.query("SELECT kilocalories FROM walks").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue("no weight means no calorie figure, and the column must accept that", c.isNull(0))
        }
    }

    /**
     * Version 6 adds the weights table.
     *
     * The thing worth checking is that it arrives EMPTY. The migration could have seeded it from
     * the profile's current weight, which has no date on it; every patient would then have a
     * made-up first point and their first "are you losing weight?" answer would be measured
     * against a guess.
     */
    @Test
    @Throws(IOException::class)
    fun migration5To6_addsAnEmptyWeightsTable() {
        helper.createDatabase(TEST_DB, 5).use { db ->
            db.execSQL(
                "INSERT INTO plan_exercises (id, exerciseId, side, sets, repsPerSet, timesPerDay, startDay, endDay) " +
                    "VALUES (1, 'ankle_pump', 'BOTH', 2, 10, 3, 20000, NULL)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 6, true, PhysioDatabase.MIGRATION_5_6)

        assertTrue("weights should exist after the upgrade", hasTable(db, "weights"))
        db.query("SELECT COUNT(*) FROM weights").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("a new weights table must start empty", 0, c.getInt(0))
        }
        db.query("SELECT exerciseId, repsPerSet FROM plan_exercises WHERE id = 1").use { c ->
            assertTrue("the plan should survive the upgrade", c.moveToFirst())
            assertEquals("ankle_pump", c.getString(0))
            assertEquals(10, c.getInt(1))
        }
    }

    /** The whole way up, as a patient who has not updated in a long time would travel it. */
    @Test
    @Throws(IOException::class)
    fun migration1To3_runsEveryStepInOrder() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO plan_exercises (id, exerciseId, side, sets, repsPerSet, timesPerDay, startDay, endDay) " +
                    "VALUES (1, 'mini_squat', 'LEFT', 2, 5, 2, 20000, NULL)",
            )
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB, 3, true,
            PhysioDatabase.MIGRATION_1_2, PhysioDatabase.MIGRATION_2_3,
        )

        db.query("SELECT exerciseId, sets, repsPerSet FROM plan_exercises WHERE id = 1").use { c ->
            assertTrue("the plan should survive both upgrades", c.moveToFirst())
            assertEquals("mini_squat", c.getString(0))
            assertEquals(2, c.getInt(1))
            assertEquals(5, c.getInt(2))
        }
        assertTrue("walks should exist after the full run", hasTable(db, "walks"))
    }

    /**
     * Room opens the migrated database without complaint.
     *
     * [MigrationTestHelper] validates the schema, but this is the thing that actually happens on
     * a patient's phone: the app starts, Room opens the old file, runs the migrations and hands
     * back a working database. If an index or a default were subtly wrong, this is where Room
     * would throw.
     */
    @Test
    @Throws(IOException::class)
    fun theAppCanOpenAnUpgradedDatabase() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO sessions
                    (id, planExerciseId, exerciseId, side, day, startedAtMillis, durationMs,
                     targetReps, reps, repsWithWarning, warningCounts, stoppedForPain)
                VALUES (1, NULL, 'ankle_pump', 'LEFT', 20000, 1700000000000, 30000, 10, 10, 0, '', 0)
                """.trimIndent(),
            )
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.databaseBuilder(context, PhysioDatabase::class.java, TEST_DB)
            // The app's own list, not a copy. This test used to name two migrations by hand and
            // fell two versions behind, which no PC test could catch because none of them ran.
            .addMigrations(*PhysioDatabase.ALL_MIGRATIONS)
            .build()
        try {
            // Reading through the real DAO proves the generated code and the migrated tables
            // agree. The DAO reads are suspend functions, so the test blocks on them.
            runBlocking {
                val sessions = database.sessionDao().getBetween(19_000, 21_000)
                assertEquals(1, sessions.size)
                assertEquals("ankle_pump", sessions.first().exerciseId)
                assertNull("the old session still has no angle", sessions.first().bestAngle)

                val walks = database.walkDao().getBetween(19_000, 21_000)
                assertTrue("a patient upgrading has no walks yet", walks.isEmpty())
            }
        } finally {
            database.close()
        }
    }

    /** The index the walks table is declared with is really created, not just the table. */
    @Test
    @Throws(IOException::class)
    fun migration2To3_createsTheDayIndex() {
        helper.createDatabase(TEST_DB, 2).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, PhysioDatabase.MIGRATION_2_3)

        db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'walks'").use { c ->
            val names = buildList { while (c.moveToNext()) add(c.getString(0)) }
            assertTrue(
                "History reads walks by day, so that index must exist: found $names",
                names.contains("index_walks_day"),
            )
        }
    }

    /** Version 3 adds a table and nothing more: no earlier table may quietly disappear. */
    @Test
    @Throws(IOException::class)
    fun migration2To3_leavesTheOtherTablesAlone() {
        helper.createDatabase(TEST_DB, 2).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, PhysioDatabase.MIGRATION_2_3)

        for (table in listOf("plan_exercises", "medicines", "sessions", "dose_logs", "walks")) {
            assertTrue("$table should exist after migrating to version 3", hasTable(db, table))
        }
        assertFalse("nothing should have invented a table", hasTable(db, "walks_old"))
    }

    private fun hasTable(db: SupportSQLiteDatabase, name: String): Boolean =
        db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name))
            .use { it.moveToFirst() }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }

    @Test
    fun migration3To4_addsTheActivityAndKeepsTheWalksAlready() {
        helper.createDatabase(TEST_DB, 3).use { db ->
            db.execSQL(
                """
                INSERT INTO walks (day, startedAtMillis, durationMs, steps, metres, kilocalories,
                                   gait, strideCm, strideSource)
                VALUES (20000, 1700000000000, 600000, 850, 600, 40, 'WALK', 71.0, 'HEIGHT')
                """.trimIndent(),
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 4, true, PhysioDatabase.MIGRATION_3_4)
        db.query("SELECT steps, activity FROM walks").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(850, c.getInt(0))
            // A walk recorded before activities existed was a walk, and says so afterwards.
            assertEquals("WALK", c.getString(1))
        }
    }

    @Test
    fun migration3To4_createsTheDayStepsTable() {
        helper.createDatabase(TEST_DB, 3).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 4, true, PhysioDatabase.MIGRATION_3_4)
        db.execSQL("INSERT INTO day_steps (day, steps) VALUES (20000, 4321)")
        db.query("SELECT steps FROM day_steps WHERE day = 20000").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(4321, c.getInt(0))
        }
    }

    @Test
    fun migration1To4_runsEveryStepInOrder() {
        helper.createDatabase(TEST_DB, 1).close()
        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            4,
            true,
            PhysioDatabase.MIGRATION_1_2,
            PhysioDatabase.MIGRATION_2_3,
            PhysioDatabase.MIGRATION_3_4,
        )
        // Every version's tables are present at the end.
        listOf("sessions", "walks", "day_steps").forEach { table ->
            db.query("SELECT COUNT(*) FROM $table").use { c ->
                assertTrue("$table is missing", c.moveToFirst())
            }
        }
    }


    @Test
    fun migration4To5_addsTheAccountTableAndLeavesItEmpty() {
        helper.createDatabase(TEST_DB, 4).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 5, true, PhysioDatabase.MIGRATION_4_5)
        db.query("SELECT COUNT(*) FROM account").use { c ->
            assertTrue(c.moveToFirst())
            // Nobody is signed up by an upgrade. A patient halfway through a course of
            // treatment must not be locked out of their own plan by a new feature.
            assertEquals(0, c.getInt(0))
        }
    }

    @Test
    fun migration4To5_keepsTheDataThatWasAlreadyThere() {
        helper.createDatabase(TEST_DB, 4).use { db ->
            db.execSQL("INSERT INTO day_steps (day, steps) VALUES (20100, 6200)")
            db.execSQL(
                """
                INSERT INTO walks (day, startedAtMillis, durationMs, steps, metres, kilocalories,
                                   activity, gait, strideCm, strideSource)
                VALUES (20100, 1700000000000, 900000, 1200, 850, 55, 'CYCLE', 'WALK', 71.0, 'HEIGHT')
                """.trimIndent(),
            )
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 5, true, PhysioDatabase.MIGRATION_4_5)
        db.query("SELECT steps FROM day_steps WHERE day = 20100").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(6200, c.getInt(0))
        }
        db.query("SELECT activity FROM walks").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("CYCLE", c.getString(0))
        }
    }

    /**
     * Version 7 adds the Google subject to the account. An account made before it is a password
     * account, and must come through exactly as it was, with no subject.
     */
    @Test
    fun migration6To7_keepsThePasswordAccountAsItWas() {
        helper.createDatabase(TEST_DB, 6).use { db ->
            db.execSQL(
                """
                INSERT INTO account (id, email, displayName, passwordHash, passwordSalt, passwordIterations,
                                     securityQuestion, securityAnswerHash, securityAnswerSalt, createdAtMillis,
                                     lastSyncedAtMillis)
                VALUES (1, 'mansi@example.com', 'Mansi', 'hash', 'salt', 120000,
                        'first_school', 'answer-hash', 'answer-salt', 1700000000000, NULL)
                """.trimIndent(),
            )
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 7, true, PhysioDatabase.MIGRATION_6_7)
        db.query("SELECT email, passwordHash, passwordIterations, googleSubject FROM account WHERE id = 1").use { c ->
            assertTrue("the account should survive the upgrade", c.moveToFirst())
            assertEquals("mansi@example.com", c.getString(0))
            assertEquals("hash", c.getString(1))
            assertEquals(120000, c.getInt(2))
            assertTrue("no Google subject on an account made with a password", c.isNull(3))
        }
    }

    /** The whole way up, with the app's own list. */
    @Test
    fun migration1To7_runsEveryStepInOrder() {
        helper.createDatabase(TEST_DB, 1).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 7, true, *PhysioDatabase.ALL_MIGRATIONS)
        listOf("sessions", "walks", "day_steps", "account", "weights").forEach { table ->
            db.query("SELECT COUNT(*) FROM $table").use { c ->
                assertTrue("$table is missing", c.moveToFirst())
            }
        }
    }

    @Test
    fun migration1To5_runsEveryStepInOrder() {
        helper.createDatabase(TEST_DB, 1).close()
        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            5,
            true,
            PhysioDatabase.MIGRATION_1_2,
            PhysioDatabase.MIGRATION_2_3,
            PhysioDatabase.MIGRATION_3_4,
            PhysioDatabase.MIGRATION_4_5,
        )
        listOf("sessions", "walks", "day_steps", "account").forEach { table ->
            db.query("SELECT COUNT(*) FROM $table").use { c ->
                assertTrue("$table is missing", c.moveToFirst())
            }
        }
    }

}
