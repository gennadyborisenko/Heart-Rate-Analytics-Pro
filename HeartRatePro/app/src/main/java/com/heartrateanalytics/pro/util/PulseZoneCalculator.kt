package com.heartrateanalytics.pro.util

/**
 * Karvonen heart-rate zones: zone boundaries are computed from
 * Target = RHR + % * (MaxHR - RHR).
 *
 * Zones:
 *  0 - Rest / below 50%
 *  1 - 50-60%
 *  2 - 60-70%
 *  3 - 70-80%
 *  4 - 80-90%
 *  5 - 90-100%
 */
class PulseZoneCalculator(
    private val maxHr: Int = HrSettings.DEFAULT_MAX_HR,
    private val rhr: Int = HrSettings.DEFAULT_RHR
) {

    private val reserve: Int = maxHr - rhr

    /** Returns zone index 0..5 for a given heart rate. */
    fun zoneFor(hr: Int): Int {
        if (hr < threshold(0.50)) return 0
        if (hr < threshold(0.60)) return 1
        if (hr < threshold(0.70)) return 2
        if (hr < threshold(0.80)) return 3
        if (hr < threshold(0.90)) return 4
        return 5
    }

    /** Karvonen target heart rate for a fraction of reserve (0..1). */
    fun threshold(fraction: Double): Int = (rhr + reserve * fraction).toInt()

    fun lowerBound(zone: Int): Int = when (zone) {
        0 -> 0
        1 -> threshold(0.50)
        2 -> threshold(0.60)
        3 -> threshold(0.70)
        4 -> threshold(0.80)
        5 -> threshold(0.90)
        else -> 0
    }

    fun upperBound(zone: Int): Int = when (zone) {
        0 -> threshold(0.50) - 1
        1 -> threshold(0.60) - 1
        2 -> threshold(0.70) - 1
        3 -> threshold(0.80) - 1
        4 -> threshold(0.90) - 1
        5 -> maxHr
        else -> maxHr
    }

    /** Human-readable zone label (Russian). */
    fun zoneLabel(zone: Int): String = when (zone) {
        0 -> "Покой"
        1 -> "Зона 1 · Разминка"
        2 -> "Зона 2 · Лёгкая"
        3 -> "Зона 3 · Темп"
        4 -> "Зона 4 · Порог"
        5 -> "Зона 5 · Максимум"
        else -> "Зона —"
    }

    /** Short zone label for notification. */
    fun zoneShortLabel(zone: Int): String = when (zone) {
        0 -> "Покой"
        1 -> "Зона 1"
        2 -> "Зона 2"
        3 -> "Зона 3"
        4 -> "Зона 4"
        5 -> "Зона 5"
        else -> "—"
    }

    fun zoneRangeText(zone: Int): String {
        if (zone == 0) return "< ${threshold(0.50)} уд/мин"
        val lo = lowerBound(zone)
        val hi = upperBound(zone)
        return "$lo–$hi уд/мин"
    }
}
