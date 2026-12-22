package com.heartrateanalytics.pro.util

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.pow
import kotlin.math.roundToInt

/** Training background, used to shift Karvonen zone boundaries. */
enum class ActivityLevel(val id: Int, val label: String) {
    LOW(0, "Низкий"),
    MEDIUM(1, "Средний"),
    HIGH(2, "Высокий");

    companion object {
        fun fromId(id: Int): ActivityLevel = entries.firstOrNull { it.id == id } ?: MEDIUM
    }
}

/**
 * Stores the user profile (name, age, height, weight, training level, resting HR),
 * derived maximum heart rate, zone settings and lap configuration.
 *
 * Max HR is estimated from age with the Tanaka formula (208 − 0.7 · age) unless the
 * user overrides it manually.
 */
class HrSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var userName: String
        get() = prefs.getString(KEY_NAME, "").orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_NAME, value.trim()).apply()

    var age: Int
        get() = prefs.getInt(KEY_AGE, DEFAULT_AGE).coerceIn(10, 100)
        set(value) = prefs.edit().putInt(KEY_AGE, value.coerceIn(10, 100)).apply()

    var heightCm: Int
        get() = prefs.getInt(KEY_HEIGHT, DEFAULT_HEIGHT_CM).coerceIn(100, 230)
        set(value) = prefs.edit().putInt(KEY_HEIGHT, value.coerceIn(100, 230)).apply()

    var weightKg: Int
        get() = prefs.getInt(KEY_WEIGHT, DEFAULT_WEIGHT_KG).coerceIn(30, 250)
        set(value) = prefs.edit().putInt(KEY_WEIGHT, value.coerceIn(30, 250)).apply()

    var activityLevel: ActivityLevel
        get() = ActivityLevel.fromId(prefs.getInt(KEY_ACTIVITY, ActivityLevel.MEDIUM.id))
        set(value) = prefs.edit().putInt(KEY_ACTIVITY, value.id).apply()

    var rhr: Int
        get() = prefs.getInt(KEY_RHR, DEFAULT_RHR).coerceIn(30, 120)
        set(value) = prefs.edit().putInt(KEY_RHR, value.coerceIn(30, 120)).apply()

    /** 0 means "derive from age". */
    var maxHrOverride: Int
        get() = prefs.getInt(KEY_MAX_HR_OVERRIDE, 0).coerceIn(0, 230)
        set(value) = prefs.edit().putInt(KEY_MAX_HR_OVERRIDE, value.coerceIn(0, 230)).apply()

    val maxHrIsAuto: Boolean
        get() = maxHrOverride == 0

    /** Effective max HR: manual override or the age-based estimate. */
    var maxHr: Int
        get() = if (maxHrOverride > 0) maxHrOverride else estimateMaxHr(age)
        set(value) = run { maxHrOverride = value.coerceIn(100, 230) }

    var lapLengthMeters: Int
        get() = prefs.getInt(KEY_LAP_LENGTH, DEFAULT_LAP_LENGTH_M).coerceIn(20, 5000)
        set(value) = prefs.edit().putInt(KEY_LAP_LENGTH, value.coerceIn(20, 5000)).apply()

    /** Use volume/enter keys of a BLE camera remote to mark a lap. */
    var lapKeyEnabled: Boolean
        get() = prefs.getBoolean(KEY_LAP_KEY, true)
        set(value) = prefs.edit().putBoolean(KEY_LAP_KEY, value).apply()

    var profileCompleted: Boolean
        get() = prefs.getBoolean(KEY_PROFILE_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_PROFILE_DONE, value).apply()

    val bmi: Double
        get() {
            val m = heightCm / 100.0
            return if (m > 0) weightKg / m.pow(2) else 0.0
        }

    fun zoneCalculator(): PulseZoneCalculator =
        PulseZoneCalculator(maxHr = maxHr, rhr = rhr, activity = activityLevel)

    fun saveProfile(
        name: String,
        ageValue: Int,
        height: Int,
        weight: Int,
        restingHr: Int,
        activity: ActivityLevel,
        maxHrValue: Int?,
        lapLength: Int,
        lapKeys: Boolean
    ) {
        userName = name
        age = ageValue
        heightCm = height
        weightKg = weight
        rhr = restingHr
        activityLevel = activity
        maxHrOverride = maxHrValue ?: 0
        lapLengthMeters = lapLength
        lapKeyEnabled = lapKeys
        profileCompleted = true
    }

    companion object {
        const val DEFAULT_MAX_HR = 188
        const val DEFAULT_RHR = 60
        const val DEFAULT_AGE = 30
        const val DEFAULT_HEIGHT_CM = 175
        const val DEFAULT_WEIGHT_KG = 70
        const val DEFAULT_LAP_LENGTH_M = 400
        const val PREFS = "hr_settings"

        private const val KEY_NAME = "user_name"
        private const val KEY_AGE = "age"
        private const val KEY_HEIGHT = "height_cm"
        private const val KEY_WEIGHT = "weight_kg"
        private const val KEY_ACTIVITY = "activity_level"
        private const val KEY_RHR = "rhr"
        private const val KEY_MAX_HR_OVERRIDE = "max_hr_override"
        private const val KEY_LAP_LENGTH = "lap_length_m"
        private const val KEY_LAP_KEY = "lap_key_enabled"
        private const val KEY_PROFILE_DONE = "profile_completed"

        /** Tanaka et al.: a better age-based estimate than 220 − age. */
        fun estimateMaxHr(age: Int): Int =
            (208 - 0.7 * age.coerceIn(10, 100)).roundToInt().coerceIn(120, 220)
    }
}
