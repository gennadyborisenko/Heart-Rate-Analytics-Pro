package com.heartrateanalytics.pro.util

import android.content.Context
import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.data.LapEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes raw heart-rate samples to a CSV file:
 * Timestamp, HeartRate, Zone
 *
 * Lap splits go to a separate file (Lap, Elapsed, Split, Distance, AvgHr) so the
 * heart-rate CSV keeps the documented column set.
 */
object CsvExporter {

    private const val EXPORT_DIR = "exports"

    fun export(context: Context, fileName: String, records: List<HeartRateRecord>): File {
        val dir = File(context.filesDir, EXPORT_DIR).apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(buildSamplesCsv(records), Charsets.UTF_8)
        return file
    }

    /** Pure CSV body, kept separate so it can be unit tested without Android. */
    fun buildSamplesCsv(records: List<HeartRateRecord>): String {
        val sb = StringBuilder("Timestamp,HeartRate,Zone\n")
        for (r in records) {
            sb.append(r.timestamp)
                .append(',')
                .append(r.heartRate)
                .append(',')
                .append(r.zone)
                .append('\n')
        }
        return sb.toString()
    }

    fun exportLaps(context: Context, fileName: String, laps: List<LapEntity>): File {
        val dir = File(context.filesDir, EXPORT_DIR).apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(buildLapsCsv(laps), Charsets.UTF_8)
        return file
    }

    /** Pure CSV body, kept separate so it can be unit tested without Android. */
    fun buildLapsCsv(laps: List<LapEntity>): String {
        val sb = StringBuilder("Lap,Elapsed,Split,DistanceMeters,AvgHr\n")
        for (lap in laps) {
            sb.append(lap.number)
                .append(',')
                .append(formatDuration(lap.elapsedMs))
                .append(',')
                .append(formatDuration(lap.splitMs))
                .append(',')
                .append(lap.distanceMeters)
                .append(',')
                .append(lap.avgHr)
                .append('\n')
        }
        return sb.toString()
    }

    /**
     * Rough energy estimate: each sample is charged at the MET value of its zone for the
     * time elapsed until the next sample (capped at 5 s to survive gaps).
     */
    fun estimatedKcal(records: List<HeartRateRecord>, weightKg: Int): Int {
        if (records.isEmpty() || weightKg <= 0) return 0
        var kcal = 0.0
        for (i in records.indices) {
            val dtMs = if (i + 1 < records.size) {
                (records[i + 1].timestamp - records[i].timestamp).coerceIn(0L, 5_000L)
            } else {
                1_000L
            }
            val met = metForZone(records[i].zone)
            kcal += met * weightKg * (dtMs / 3_600_000.0)
        }
        return kcal.toInt()
    }

    private fun metForZone(zone: Int): Double = when (zone) {
        0 -> 2.0
        1 -> 4.0
        2 -> 6.5
        3 -> 8.5
        4 -> 10.5
        else -> 12.0
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun formatDateTime(timestamp: Long): String =
        SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru")).format(Date(timestamp))
}
