package com.heartrateanalytics.pro.data



import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "heart_rate_records")
data class HeartRateRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val sessionId: Long,
    val timestamp: Long,
    val heartRate: Int,
    val zone: Int
)

@Entity(tableName = "laps", indices = [Index("sessionId")])
data class LapEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val sessionId: Long,
    val number: Int,
    val timestamp: Long,
    val elapsedMs: Long,
    val splitMs: Long,
    val distanceMeters: Int,
    val avgHr: Int = 0,
    /** Steps counted inside this lap; 0 when step tracking was unavailable. */
    val steps: Int = 0,
    /** Cadence for the lap, steps per minute; 0 when unknown. */
    val cadenceSpm: Int = 0
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long = 0,
    val avgHr: Int = 0,
    val maxHr: Int = 0,
    val sampleCount: Int = 0,
    val csvPath: String? = null,
    val syncedToHealth: Boolean = false,
    /** Steps counted during the whole session; 0 when step tracking was unavailable. */
    val stepsTotal: Int = 0
)

data class SessionSummary(
    val session: SessionEntity,
    val sampleCount: Int
)

/**
 * One calibration run: a distance that was known in advance (a stadium lap, a measured
 * loop) divided by the steps the pedometer counted on it. Several entries let the app
 * learn the user's step length instead of guessing it from height.
 */
@Entity(tableName = "step_calibrations")
data class StepCalibration(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val createdAt: Long,
    /** Session this calibration was taken from, or null when entered by hand. */
    val sessionId: Long? = null,
    val distanceMeters: Int,
    val steps: Int,
    val durationMs: Long = 0L,
    val cadenceSpm: Int = 0
)
