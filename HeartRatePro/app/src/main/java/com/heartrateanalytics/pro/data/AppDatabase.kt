package com.heartrateanalytics.pro.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [HeartRateRecord::class, SessionEntity::class, LapEntity::class, StepCalibration::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun hrDao(): HrDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** Adds the laps table for sessions recorded before lap support. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `laps` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` INTEGER NOT NULL, " +
                        "`number` INTEGER NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`elapsedMs` INTEGER NOT NULL, " +
                        "`splitMs` INTEGER NOT NULL, " +
                        "`distanceMeters` INTEGER NOT NULL, " +
                        "`avgHr` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_laps_sessionId` ON `laps` (`sessionId`)")
            }
        }

        /** Adds step/cadence columns for laps and the session step total. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `laps` ADD COLUMN `steps` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `laps` ADD COLUMN `cadenceSpm` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `sessions` ADD COLUMN `stepsTotal` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds the calibration table for learned step length. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `step_calibrations` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`sessionId` INTEGER, " +
                        "`distanceMeters` INTEGER NOT NULL, " +
                        "`steps` INTEGER NOT NULL, " +
                        "`durationMs` INTEGER NOT NULL, " +
                        "`cadenceSpm` INTEGER NOT NULL)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "heart_rate_pro.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
