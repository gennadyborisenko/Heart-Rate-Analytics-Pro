package com.heartrateanalytics.pro.util

import android.content.Context
import android.content.SharedPreferences

/**
 * Stores user heart-rate profile: maximum heart rate and resting heart rate.
 * Defaults per specification: MaxHR = 188, RHR = 60.
 */
class HrSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var maxHr: Int
        get() = prefs.getInt(KEY_MAX_HR, DEFAULT_MAX_HR).coerceIn(100, 230)
        set(value) = prefs.edit().putInt(KEY_MAX_HR, value.coerceIn(100, 230)).apply()

    var rhr: Int
        get() = prefs.getInt(KEY_RHR, DEFAULT_RHR).coerceIn(30, 120)
        set(value) = prefs.edit().putInt(KEY_RHR, value.coerceIn(30, 120)).apply()

    companion object {
        const val DEFAULT_MAX_HR = 188
        const val DEFAULT_RHR = 60
        const val PREFS = "hr_settings"
        private const val KEY_MAX_HR = "max_hr"
        private const val KEY_RHR = "rhr"
    }
}
