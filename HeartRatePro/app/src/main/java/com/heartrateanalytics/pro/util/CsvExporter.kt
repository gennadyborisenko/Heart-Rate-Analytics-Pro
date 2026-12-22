package com.heartrateanalytics.pro.util

import android.content.Context
import com.heartrateanalytics.pro.data.HeartRateRecord
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes raw heart-rate samples to a CSV file:
 * Timestamp, HeartRate, Zone
 */
object CsvExporter {

    private const val EXPORT_DIR = "exports"

    fun export(context: Context, sessionId: Long, records: List<HeartRateRecord>): File {
        val dir = File(context.filesDir, EXPORT_DIR).apply { mkdirs() }
        val file = File(dir, "hr_session_$sessionId.csv")
        val sb = StringBuilder("Timestamp,HeartRate,Zone\n")
        for (r in records) {
            sb.append(r.timestamp)
                .append(',')
                .append(r.heartRate)
                .append(',')
                .append(r.zone)
                .append('\n')
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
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
