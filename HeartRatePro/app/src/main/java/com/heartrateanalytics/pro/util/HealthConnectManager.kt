package com.heartrateanalytics.pro.util

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord as HcHeartRateRecord
import androidx.health.connect.client.records.metadata.Metadata
import com.heartrateanalytics.pro.data.HeartRateRecord
import java.time.Instant
import java.time.ZoneOffset

/**
 * Google Health Connect integration: writes heart-rate samples recorded during
 * a workout after it finishes.
 */
object HealthConnectManager {

    fun isAvailable(context: Context): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    fun requiredPermissions(): Set<String> =
        setOf(HealthPermission.getWritePermission(HcHeartRateRecord::class))

    suspend fun hasPermission(context: Context): Boolean {
        if (!isAvailable(context)) return false
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            client.permissionController.getGrantedPermissions().containsAll(requiredPermissions())
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Writes all recorded samples of a session into Health Connect.
     * Returns true when insertion completed.
     */
    suspend fun syncSession(
        context: Context,
        sessionStart: Long,
        sessionEnd: Long,
        records: List<HeartRateRecord>
    ): Boolean {
        if (records.isEmpty() || !isAvailable(context)) return false
        if (!hasPermission(context)) return false

        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val zoneOffset = ZoneOffset.systemDefault().rules
                .getOffset(Instant.ofEpochMilli(sessionStart))
            val hcRecords = records.map { r ->
                val time = Instant.ofEpochMilli(r.timestamp)
                HcHeartRateRecord(
                    metadata = Metadata.unknownRecordingMethod(),
                    startTime = time,
                    startZoneOffset = zoneOffset,
                    endTime = time,
                    endZoneOffset = zoneOffset,
                    samples = listOf(
                        HcHeartRateRecord.Sample(
                            time = time,
                            beatsPerMinute = r.heartRate.toLong()
                        )
                    )
                )
            }
            client.insertRecords(hcRecords)
            true
        } catch (_: Exception) {
            false
        }
    }
}
