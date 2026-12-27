package com.heartrateanalytics.pro.data




import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HrDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: HeartRateRecord)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(records: List<HeartRateRecord>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SessionEntity): Long

    @Query("UPDATE sessions SET endedAt = :endedAt, avgHr = :avgHr, maxHr = :maxHr, sampleCount = :sampleCount, csvPath = :csvPath, stepsTotal = :stepsTotal WHERE id = :sessionId")
    suspend fun finishSession(
        sessionId: Long,
        endedAt: Long,
        avgHr: Int,
        maxHr: Int,
        sampleCount: Int,
        csvPath: String?,
        stepsTotal: Int = 0
    )

    @Query("UPDATE sessions SET syncedToHealth = :synced WHERE id = :sessionId")
    suspend fun markSynced(sessionId: Long, synced: Boolean)

    @Query("SELECT * FROM heart_rate_records WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getRecordsForSession(sessionId: Long): List<HeartRateRecord>

    @Query("SELECT * FROM heart_rate_records WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    fun observeRecordsForSession(sessionId: Long): Flow<List<HeartRateRecord>>

    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: Long): SessionEntity?

    @Query("SELECT COUNT(*) FROM sessions WHERE startedAt >= :from AND startedAt < :to")
    suspend fun countSessionsBetween(from: Long, to: Long): Int

    @Query("SELECT COUNT(*) FROM heart_rate_records WHERE sessionId = :sessionId")
    suspend fun countRecords(sessionId: Long): Int

    @Query("SELECT * FROM heart_rate_records WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getAllForExport(sessionId: Long): List<HeartRateRecord>

    @Query("DELETE FROM heart_rate_records WHERE sessionId = :sessionId")
    suspend fun deleteRecordsForSession(sessionId: Long)

    @Query("DELETE FROM sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    @Query("SELECT * FROM heart_rate_records WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getRecordsBlocking(sessionId: Long): List<HeartRateRecord>

    // ---- Laps ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLap(lap: LapEntity): Long

    @Query("SELECT * FROM laps WHERE sessionId = :sessionId ORDER BY number ASC")
    suspend fun getLaps(sessionId: Long): List<LapEntity>

    @Query("SELECT * FROM laps WHERE sessionId = :sessionId ORDER BY number ASC")
    fun observeLaps(sessionId: Long): Flow<List<LapEntity>>

    @Query("DELETE FROM laps WHERE sessionId = :sessionId")
    suspend fun deleteLaps(sessionId: Long)

    // ---- Step calibration ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCalibration(calibration: StepCalibration): Long

    @Query("SELECT * FROM step_calibrations ORDER BY createdAt DESC")
    suspend fun getCalibrations(): List<StepCalibration>

    @Query("SELECT * FROM step_calibrations ORDER BY createdAt DESC")
    fun observeCalibrations(): Flow<List<StepCalibration>>

    @Query("SELECT * FROM step_calibrations WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getCalibrationForSession(sessionId: Long): StepCalibration?

    @Query("DELETE FROM step_calibrations")
    suspend fun clearCalibrations()
}
