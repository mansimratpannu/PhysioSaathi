package com.physiosaathi.data.db

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.engine.Side
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Every database upgrade, run on every push, on the PC.
 *
 * [MigrationTest] in src/androidTest does this on a phone, which is the final word, but it only
 * runs when somebody plugs one in -- and it had fallen two versions behind before anybody did.
 * These run in CI with Robolectric's SQLite, against the same committed schema files:
 *
 *  1. Each step on its own: build the database exactly as version N was (from N.json), run the
 *     app's migration, and compare every table, column, type, NOT NULL, key, default and index
 *     with what N+1.json says Room expects.
 *  2. The whole way up with a patient's data in it, opened by Room itself with the app's own
 *     migration list -- which is what happens on a phone the day the app updates. Room checks
 *     the result against the current schema and refuses to open the file if anything differs.
 *
 * Version 7 (the Google subject on the account) had no test at all before these.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MigrationJvmTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    @After
    fun deleteTheFile() {
        context.deleteDatabase(DB)
    }

    // ----- The committed schema files ------------------------------------------------------

    private val schemaDir: File = listOf(
        File("schemas/$SCHEMA_FOLDER"),          // Gradle runs unit tests from the module folder
        File("app/schemas/$SCHEMA_FOLDER"),
    ).firstOrNull { it.isDirectory } ?: error("Cannot find app/schemas/$SCHEMA_FOLDER from ${File(".").absolutePath}")

    private fun schema(version: Int): JSONObject =
        JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database")

    private val latest: Int =
        schemaDir.listFiles()!!.mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }.max()

    /** A column as SQLite reports it: declared type, NOT NULL, part of the key, default. */
    private data class Column(val type: String, val notNull: Boolean, val primaryKey: Boolean, val default: String?)

    private data class Table(val columns: Map<String, Column>, val indices: List<String>)

    private fun expected(version: Int): Map<String, Table> {
        val entities = schema(version).getJSONArray("entities")
        return (0 until entities.length()).associate { i ->
            val e = entities.getJSONObject(i)
            val keys = e.getJSONObject("primaryKey").getJSONArray("columnNames").let { a -> (0 until a.length()).map(a::getString).toSet() }
            val fields = e.getJSONArray("fields")
            val columns = (0 until fields.length()).associate { j ->
                val f = fields.getJSONObject(j)
                val name = f.getString("columnName")
                name to Column(
                    type = f.getString("affinity"),
                    notNull = f.optBoolean("notNull", false),
                    primaryKey = name in keys,
                    default = if (f.has("defaultValue")) f.getString("defaultValue") else null,
                )
            }
            val indices = e.optJSONArray("indices")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("name") } }.orEmpty()
            e.getString("tableName") to Table(columns, indices.sorted())
        }
    }

    private fun actual(db: SupportSQLiteDatabase): Map<String, Table> {
        val tables = mutableListOf<String>()
        db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
            while (c.moveToNext()) tables += c.getString(0)
        }
        return tables
            .filterNot { it in setOf("sqlite_sequence", "android_metadata", "room_master_table") }
            .associateWith { table ->
                val columns = mutableMapOf<String, Column>()
                db.query("PRAGMA table_info(`$table`)").use { c ->
                    while (c.moveToNext()) {
                        columns[c.getString(1)] = Column(
                            type = c.getString(2).uppercase(),
                            notNull = c.getInt(3) != 0,
                            primaryKey = c.getInt(5) > 0,
                            default = if (c.isNull(4)) null else c.getString(4),
                        )
                    }
                }
                val indices = mutableListOf<String>()
                db.query("PRAGMA index_list(`$table`)").use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1)
                        if (!name.startsWith("sqlite_autoindex")) indices += name
                    }
                }
                Table(columns, indices.sorted())
            }
    }

    // ----- Building an old database and upgrading it ---------------------------------------

    /** The tables exactly as [version] made them, the way Room would have on that day. */
    private fun createTables(db: SupportSQLiteDatabase, version: Int) {
        val s = schema(version)
        val entities = s.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val name = e.getString("tableName")
            db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", name))
            e.optJSONArray("indices")?.let { indices ->
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", name))
                }
            }
        }
        val setup = s.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
    }

    private fun open(
        version: Int,
        create: (SupportSQLiteDatabase) -> Unit = {},
        upgrade: (SupportSQLiteDatabase, Int, Int) -> Unit = { _, _, _ -> error("not expected to upgrade") },
    ): SupportSQLiteOpenHelper = FrameworkSQLiteOpenHelperFactory().create(
        SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(DB)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = create(db)
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    upgrade(db, oldVersion, newVersion)
            })
            .build(),
    )

    /** A database file at [version], with [rows] written into it, closed again. */
    private fun oldDatabase(version: Int, rows: (SupportSQLiteDatabase) -> Unit = {}) {
        open(version, create = { db -> createTables(db, version); rows(db) }).apply {
            writableDatabase
            close()
        }
    }

    /** The app opening an old file: Room, the app's own migration list, and Room's own checks. */
    private fun <T> openWithRoom(read: suspend (PhysioDatabase) -> T): T {
        val database = Room.databaseBuilder(context, PhysioDatabase::class.java, DB)
            .addMigrations(*PhysioDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        return try {
            runBlocking { read(database) }
        } finally {
            database.close()
        }
    }

    // ----- The tests ----------------------------------------------------------------------

    @Test
    fun `the migration list covers every step up to the version the app is at`() {
        val steps = PhysioDatabase.ALL_MIGRATIONS.map { it.startVersion to it.endVersion }
        assertEquals((1 until latest).map { it to it + 1 }, steps)
        // A schema file newer than the database class, or the other way round, means somebody
        // changed a table without exporting the schema (or without a migration).
        assertEquals(latest, schema(latest).getInt("version"))
    }

    @Test
    fun `each upgrade on its own turns version N into exactly version N+1`() {
        for (from in 1 until latest) {
            context.deleteDatabase(DB)
            oldDatabase(from)
            val step = PhysioDatabase.ALL_MIGRATIONS.single { it.startVersion == from }
            val helper = open(from + 1, upgrade = { db, _, _ -> step.migrate(db) })
            try {
                assertEquals("upgrading $from -> ${from + 1}", expected(from + 1), actual(helper.writableDatabase))
            } finally {
                helper.close()
            }
        }
    }

    @Test
    fun `a password account from version 6 comes through version 7 untouched, as a non-Google account`() {
        oldDatabase(6) { db ->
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

        openWithRoom { database ->
            val account = database.accountDao().get()
            assertNotNull("the account must survive the upgrade", account)
            account!!
            assertEquals("mansi@example.com", account.email)
            assertEquals("Mansi", account.displayName)
            assertEquals("hash", account.passwordHash)
            assertEquals("salt", account.passwordSalt)
            assertEquals(120_000, account.passwordIterations)
            assertEquals("answer-hash", account.securityAnswerHash)
            assertNull("null means: not a Google account", account.googleSubject)

            // And the new column works: the account can later be joined to Google.
            database.accountDao().put(account.copy(googleSubject = "g-1"))
            assertEquals("g-1", database.accountDao().get()!!.googleSubject)
        }
    }

    @Test
    fun `a patient who never updated, from version 1 all the way up, keeps everything`() {
        oldDatabase(1) { db ->
            db.execSQL(
                "INSERT INTO plan_exercises (id, exerciseId, side, sets, repsPerSet, timesPerDay, startDay, endDay) " +
                    "VALUES (1, 'mini_squat', 'LEFT', 2, 10, 2, 20000, NULL), (2, 'ankle_pump', 'EITHER', 3, 15, 3, 19900, 19990)",
            )
            db.execSQL(
                "INSERT INTO medicines (id, name, dose, timesOfDay, startDay, endDay) " +
                    "VALUES (1, 'Paracetamol', '500 mg', '480,1200', 20000, NULL)",
            )
            db.execSQL(
                """
                INSERT INTO sessions (id, planExerciseId, exerciseId, side, day, startedAtMillis, durationMs,
                                      targetReps, reps, repsWithWarning, warningCounts, stoppedForPain)
                VALUES (1, 1, 'mini_squat', 'LEFT', 20001, 1728000000000, 90000, 20, 18, 3, 'lean_forward=3', 0)
                """.trimIndent(),
            )
            db.execSQL("INSERT INTO dose_logs (id, medicineId, day, timeOfDay, takenAtMillis) VALUES (1, 1, 20001, 480, 1728000100000)")
        }

        openWithRoom { database ->
            val plan = database.planDao().getExercises()
            assertEquals(2, plan.size)
            assertEquals(Side.LEFT, plan[0].side)
            assertEquals(19990L, plan[1].endDay)

            val medicine = database.planDao().getMedicines().single()
            assertEquals(listOf(480, 1200), medicine.timesOfDay)

            val session = database.sessionDao().getBetween(20000, 20002).single()
            assertEquals(18, session.reps)
            assertEquals(mapOf("lean_forward" to 3), session.warningCounts)
            assertNull("measured only from version 2 on", session.bestAngle)
            assertNull(session.painLevel)

            assertEquals(1, database.doseDao().getBetween(20000, 20002).size)

            // The tables the later versions added are there, and empty: an upgrade invents nothing.
            assertTrue(database.walkDao().getBetween(0, 100_000).isEmpty())
            assertNull(database.dayStepsDao().get(20001))
            assertNull("an upgrade signs nobody up", database.accountDao().get())
            assertTrue(database.weightDao().all().isEmpty())
        }
    }

    @Test
    fun `a plan from version 8 has no hold time of its own, and can be given one`() {
        oldDatabase(8) { db ->
            db.execSQL(
                "INSERT INTO plan_exercises (id, exerciseId, side, sets, repsPerSet, timesPerDay, startDay, endDay) " +
                    "VALUES (1, 'plank_hold', 'EITHER', 2, 3, 1, 20000, NULL)",
            )
        }
        openWithRoom { database ->
            val plank = database.planDao().getExercises().single()
            assertNull("null means: the app's own time", plank.holdSeconds)
            assertEquals(3, plank.repsPerSet)
            database.planDao().updateExercise(plank.copy(holdSeconds = 45))
            assertEquals(45, database.planDao().getExercises().single().holdSeconds)
        }
    }

    @Test
    fun `from every older version, the app opens the file and can read and write it`() {
        for (from in 1 until latest) {
            context.deleteDatabase(DB)
            oldDatabase(from) { db ->
                db.execSQL(
                    "INSERT INTO plan_exercises (id, exerciseId, side, sets, repsPerSet, timesPerDay, startDay, endDay) " +
                        "VALUES (1, 'mini_squat', 'RIGHT', 2, 10, 2, 20000, NULL)",
                )
            }
            openWithRoom { database ->
                assertEquals("from version $from", "mini_squat", database.planDao().getExercises().single().exerciseId)
                database.sessionDao().insert(
                    SessionEntity(
                        planExerciseId = 1, exerciseId = "mini_squat", side = Side.RIGHT, day = 20010,
                        startedAtMillis = 1_728_000_000_000, durationMs = 60_000, targetReps = 10, reps = 10,
                        repsWithWarning = 0, warningCounts = emptyMap(), stoppedForPain = false,
                        bestAngle = 128f, painLevel = 0,
                    ),
                )
                assertEquals(128f, database.sessionDao().getBetween(20010, 20010).single().bestAngle!!, 0.01f)
            }
        }
    }

    private companion object {
        const val DB = "migration-jvm-test.db"
        const val SCHEMA_FOLDER = "com.physiosaathi.data.db.PhysioDatabase"
    }
}
