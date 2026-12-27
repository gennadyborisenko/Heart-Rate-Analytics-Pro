package com.heartrateanalytics.pro.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [HeartRateRecord::class, SessionEntity::class, LapEntity::class],
    version = 3,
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

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "heart_rate_pro.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
