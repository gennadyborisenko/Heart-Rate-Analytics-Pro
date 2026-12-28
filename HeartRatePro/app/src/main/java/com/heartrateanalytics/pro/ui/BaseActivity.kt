package com.heartrateanalytics.pro.ui

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.heartrateanalytics.pro.util.ThemePrefs
import com.heartrateanalytics.pro.util.UiPresence
import androidx.core.view.WindowInsetsCompat

/**
 * Base for every screen.
 *
 * Apps targeting Android 15+ (API 35, and enforced for 36) draw edge-to-edge: the
 * window extends behind the status and navigation bars. Each screen therefore pads
 * its root view by the system-bar insets, and by the IME inset while the keyboard is
 * open, so nothing hides under the bars or the keyboard.
 */
abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Night mode has to be chosen before the window is decorated, otherwise the first
        // frame flashes the previous palette.
        ThemePrefs.apply(ThemePrefs.mode(this))
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        // The accessibility lap service steps aside while a screen of ours is in front.
        UiPresence.onResume()
    }

    override fun onPause() {
        UiPresence.onPause()
        super.onPause()
    }

    protected fun applySystemBarInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                maxOf(bars.bottom, ime.bottom)
            )
            windowInsets
        }
    }
}
