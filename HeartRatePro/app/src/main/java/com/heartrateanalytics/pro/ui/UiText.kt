package com.heartrateanalytics.pro.ui

import android.content.Context
import androidx.annotation.StringRes
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.util.PulseZoneCalculator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Locale-aware text helpers. All user-visible strings live in resources, so switching
 * the app language (or the system one) changes them without code changes.
 */
object UiText {

    @StringRes
    fun zoneLabelRes(zone: Int): Int = when (zone) {
        0 -> R.string.zone_0
        1 -> R.string.zone_1
        2 -> R.string.zone_2
        3 -> R.string.zone_3
        4 -> R.string.zone_4
        5 -> R.string.zone_5
        else -> R.string.zone_none
    }

    @StringRes
    private fun zoneShortRes(zone: Int): Int = when (zone) {
        0 -> R.string.zone_short_0
        1 -> R.string.zone_short_1
        2 -> R.string.zone_short_2
        3 -> R.string.zone_short_3
        4 -> R.string.zone_short_4
        5 -> R.string.zone_short_5
        else -> R.string.zone_short_0
    }

    fun zoneLabel(context: Context, zone: Int): String =
        context.getString(zoneLabelRes(zone))

    fun zoneShortLabel(context: Context, zone: Int): String =
        context.getString(zoneShortRes(zone))

    fun zoneRange(context: Context, calc: PulseZoneCalculator, zone: Int): String =
        if (zone <= 0) {
            context.getString(R.string.zone_range_below, calc.lowerBound(1))
        } else {
            context.getString(R.string.zone_range, calc.lowerBound(zone), calc.upperBound(zone))
        }

    fun distance(context: Context, meters: Int): String {
        val locale = localeOf(context)
        return if (meters >= 1000) {
            String.format(locale, context.getString(R.string.distance_km), meters / 1000.0)
        } else {
            String.format(locale, context.getString(R.string.distance_m), meters)
        }
    }

    fun kcal(context: Context, kcal: Int): String =
        String.format(localeOf(context), context.getString(R.string.kcal_value), kcal)

    fun dateTime(context: Context, timestamp: Long): String {
        val locale = localeOf(context)
        val pattern = context.getString(R.string.date_pattern)
        return SimpleDateFormat(pattern, locale).format(Date(timestamp))
    }

    fun bmi(context: Context, bmi: Double, category: String): String =
        String.format(localeOf(context), context.getString(R.string.profile_bmi), bmi, category)

    /** Locale of the current app configuration (respects per-app language). */
    fun localeOf(context: Context): Locale =
        context.resources.configuration.locales[0] ?: Locale.getDefault()
}
