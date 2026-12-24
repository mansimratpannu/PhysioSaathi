package com.physiosaathi.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The app's local database file ("physio_saathi.db"), stored only on this phone.
 *
 * If you change a table: increase [version], add a Migration, and commit the new JSON file the
 * build writes to app/schemas. That file is what the next migration is written against, and what
 * Room compares the migrated database with.
 */
@Database(
    entities = [
        PlanExerciseEntity::class, MedicineEntity::class, SessionEntity::class,
        DoseLogEntity::class, WalkEntity::class, DayStepsEntity::class,
        AccountEntity::class, WeightEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PhysioDatabase : RoomDatabase() {
    abstract fun planDao(): PlanDao
    abstract fun sessionDao(): SessionDao
    abstract fun doseDao(): DoseDao
    abstract fun walkDao(): WalkDao

    abstract fun dayStepsDao(): DayStepsDao

    abstract fun accountDao(): AccountDao

    abstract fun weightDao(): WeightDao

    abstract fun backupDao(): BackupDao


    companion object {
        /**
         * Version 2 added two things to a session: how far the patient actually moved
         * (bestAngle) and how much pain they reported afterwards (painLevel). Both are null
         * on sessions that were recorded before, which the report and history allow for.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN bestAngle REAL")
                db.execSQL("ALTER TABLE sessions ADD COLUMN painLevel INTEGER")
            }
        }

        /**
         * Version 3 added the walks table. Nothing existing changed, so a patient upgrading
         * keeps every exercise session, dose and plan row they had.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `walks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `startedAtMillis` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `steps` INTEGER NOT NULL,
                        `metres` INTEGER NOT NULL,
                        `kilocalories` INTEGER,
                        `gait` TEXT NOT NULL,
                        `strideCm` REAL NOT NULL,
                        `strideSource` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_walks_day` ON `walks` (`day`)")
            }
        }

        /**
         * Adds the activity label to each walk and the table of daily step totals.
         *
         * Existing rows become WALK, which is what they were: before this version the only
         * thing a person could record was a walk or a run, and the run was worked out from the
         * cadence rather than chosen.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `walks` ADD COLUMN `activity` TEXT NOT NULL DEFAULT 'WALK'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `day_steps` (
                        `day` INTEGER PRIMARY KEY NOT NULL,
                        `steps` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * Adds the account table.
         *
         * Nothing is put in it: an app that is already in use carries on exactly as before,
         * with no account, and is never locked out by an upgrade. The account screens only
         * appear for someone who has not finished onboarding.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `account` (
                        `id` INTEGER PRIMARY KEY NOT NULL,
                        `email` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `passwordHash` TEXT NOT NULL,
                        `passwordSalt` TEXT NOT NULL,
                        `passwordIterations` INTEGER NOT NULL,
                        `securityQuestion` TEXT NOT NULL,
                        `securityAnswerHash` TEXT NOT NULL,
                        `securityAnswerSalt` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `lastSyncedAtMillis` INTEGER
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * Every migration, in one place.
         *
         * The app and the migration tests both take the list from here. They used to keep their
         * own copies, and the test's copy fell two versions behind without anybody noticing -- it
         * only came to light the first time the tests were run on a phone, by which point it had
         * been wrong across two releases. A list that exists twice is a list that will disagree
         * with itself.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weights` (
                        `day` INTEGER NOT NULL,
                        `kilograms` REAL NOT NULL,
                        `recordedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`day`)
                    )
                    """.trimIndent(),
                )
                // Nothing is seeded from the profile's current weight. It has no date attached,
                // so inventing one would put a made-up point at the start of every patient's
                // trend and the first comparison would be against a guess.
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Nullable, so every account that already exists stays exactly what it is: an
                // email and a password, with null meaning "not a Google account".
                db.execSQL("ALTER TABLE `account` ADD COLUMN `googleSubject` TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Nullable: null means "not counting tablets", which is every
                // medicine that already exists.
                db.execSQL("ALTER TABLE `medicines` ADD COLUMN `tabletsLeft` INTEGER")
                // 0-10 pain score after a session, beside the older none/some/bad level
                // which stays for the charts and reports built on it.
                db.execSQL("ALTER TABLE `sessions` ADD COLUMN `painScore` INTEGER")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Nullable: null means "the app's own hold time", which is what every plan
                // that already exists was following.
                db.execSQL("ALTER TABLE `plan_exercises` ADD COLUMN `holdSeconds` INTEGER")
            }
        }

        val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
            MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
        )

        fun create(context: Context): PhysioDatabase =
            Room.databaseBuilder(context, PhysioDatabase::class.java, "physio_saathi.db")
                .addMigrations(*ALL_MIGRATIONS)
                .build()
    }
}
