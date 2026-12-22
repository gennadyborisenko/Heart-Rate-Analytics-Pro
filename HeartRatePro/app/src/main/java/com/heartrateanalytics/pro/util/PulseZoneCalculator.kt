package com.heartrateanalytics.pro.util

/**
 * Karvonen heart-rate zones: zone boundaries are computed from
 * Target = RHR + % * (MaxHR - RHR).
 *
 * Zones:
 *  0 - Rest / below the first threshold
 *  1 - 50-60% (medium training level baseline)
 *  2 - 60-70%
 *  3 - 70-80%
 *  4 - 80-90%
 *  5 - 90-100%
 *
 * The percentage steps shift with the training level: a beginner reaches the same
 * zone at a lower fraction of the reserve, a well-trained athlete at a higher one.
 */
class PulseZoneCalculator(
    private val maxHr: Int = HrSettings.DEFAULT_MAX_HR,
    private val rhr: Int = HrSettings.DEFAULT_RHR,
    private val activity: ActivityLevel = ActivityLevel.MEDIUM
) {

    private val reserve: Int = maxHr - rhr

    /** Fractions of the heart-rate reserve that start zones 1..5. */
    private val fractions: DoubleArray = when (activity) {
        ActivityLevel.LOW -> doubleArrayOf(0.45, 0.55, 0.65, 0.75, 0.85)
        ActivityLevel.MEDIUM -> doubleArrayOf(0.50, 0.60, 0.70, 0.80, 0.90)
        ActivityLevel.HIGH -> doubleArrayOf(0.55, 0.65, 0.75, 0.85, 0.93)
    }

    /** Returns zone index 0..5 for a given heart rate. */
    fun zoneFor(hr: Int): Int {
        for (zone in 1..5) {
            if (hr < threshold(zone)) return zone - 1
        }
        return 5
    }

    /** Karvonen target heart rate for a fraction of reserve (0..1). */
    fun threshold(fraction: Double): Int = (rhr + reserve * fraction).toInt()

    /** Karvonen target heart rate for the given zone start (1..5). */
    fun threshold(zone: Int): Int = threshold(fractions[(zone - 1).coerceIn(0, 4)])

    fun lowerBound(zone: Int): Int = when (zone) {
        0 -> 0
        in 1..5 -> threshold(zone)
        else -> 0
    }

    fun upperBound(zone: Int): Int = when (zone) {
        0 -> threshold(1) - 1
        in 1..4 -> threshold(zone + 1) - 1
        5 -> maxHr
        else -> maxHr
    }

    /** Zone 1 start — the "rest" ceiling. */
    fun restCeiling(): Int = threshold(1)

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
        if (zone == 0) return "< ${threshold(1)} уд/мин"
        val lo = lowerBound(zone)
        val hi = upperBound(zone)
        return "$lo–$hi уд/мин"
    }
}
