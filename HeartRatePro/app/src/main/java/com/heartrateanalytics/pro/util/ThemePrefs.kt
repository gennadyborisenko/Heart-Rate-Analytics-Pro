package com.heartrateanalytics.pro.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/**
 * Light / dark / follow-system choice, stored next to the other app settings.
 *
 * Applied once per Activity in `BaseActivity.onCreate` through [AppCompatDelegate], so a change
 * recreates the visible screens with the new configuration without a process restart.
 */
object ThemePrefs {

    private const val PREFS = "theme_prefs"
    private const val KEY_MODE = "mode"

    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    fun mode(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_MODE, SYSTEM)

    fun setMode(context: Context, mode: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_MODE, mode)
            .apply()
        apply(mode)
    }

    fun apply(mode: Int) {
        val nightMode = when (mode) {
            LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }
}
