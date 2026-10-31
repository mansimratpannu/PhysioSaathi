package com.physiosaathi.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * The app's local database file ("physio_saathi.db"), stored only on this phone.
 * If you change a table, increase [version] and add a migration.
 */
@Database(
    entities = [PlanExerciseEntity::class, MedicineEntity::class, SessionEntity::class, DoseLogEntity::class],
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class PhysioDatabase : RoomDatabase() {
    abstract fun planDao(): PlanDao
    abstract fun sessionDao(): SessionDao
    abstract fun doseDao(): DoseDao

    companion object {
        fun create(context: Context): PhysioDatabase =
            Room.databaseBuilder(context, PhysioDatabase::class.java, "physio_saathi.db").build()
    }
}
