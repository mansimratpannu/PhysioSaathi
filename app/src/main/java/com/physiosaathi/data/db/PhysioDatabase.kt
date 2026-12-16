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
    ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PhysioDatabase : RoomDatabase() {
    abstract fun planDao(): PlanDao
    abstract fun sessionDao(): SessionDao
    abstract fun doseDao(): DoseDao
    abstract fun walkDao(): WalkDao

    abstract fun dayStepsDao(): DayStepsDao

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

        fun create(context: Context): PhysioDatabase =
            Room.databaseBuilder(context, PhysioDatabase::class.java, "physio_saathi.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
