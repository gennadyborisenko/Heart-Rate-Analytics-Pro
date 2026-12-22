package com.heartrateanalytics.pro.util

import com.heartrateanalytics.pro.data.HrDao
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Builds workout file names that are meaningful outside the app:
 * `train_<user>_<yyyy-MM-dd>_<n>.csv`, where `n` is the ordinal of the workout
 * within that calendar day (1, 2, 3 …).
 *
 * Lap splits of the same workout are exported as `train_<user>_<date>_<n>_laps.csv`.
 */
object TrainingFiles {

    private const val DEFAULT_USER = "user"
    private const val MAX_NAME_LENGTH = 24

    fun baseName(userName: String, startedAt: Long, number: Int): String {
        val safeNumber = number.coerceAtLeast(1)
        return "train_${sanitize(userName)}_${datePart(startedAt)}_$safeNumber"
    }

    fun samplesFileName(baseName: String): String = "$baseName.csv"

    fun lapsFileName(baseName: String): String = "${baseName}_laps.csv"

    /** `2026-12-22`, independent of the device locale. */
    fun datePart(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestamp))

    /**
     * Keeps letters/digits (Cyrillic included), turns everything else into a single
     * underscore so the name stays valid on Android, Windows, mail clients and cloud
     * drives.
     */
    fun sanitize(userName: String): String {
        val cleaned = userName.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.', '-')
            .take(MAX_NAME_LENGTH)
            .trim('_')
        return cleaned.ifBlank { DEFAULT_USER }
    }

    /** Ordinal of the workout within its own day, counting this one inclusively. */
    suspend fun numberFor(dao: HrDao, startedAt: Long): Int {
        val dayStart = startOfDay(startedAt)
        val count = dao.countSessionsBetween(dayStart, startedAt + 1)
        return count.coerceAtLeast(1)
    }

    fun startOfDay(timestamp: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = timestamp
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return calendar.timeInMillis
    }
}
