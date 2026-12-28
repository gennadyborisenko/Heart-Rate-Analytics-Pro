package com.heartrateanalytics.pro.util

/**
 * Whether any of our screens is in front. The accessibility key filter needs this: while the
 * app is visible its Activity decides what to do with a remote key (dialog and text-field
 * exceptions live there), and the service must not swallow the key first.
 */
object UiPresence {

    @Volatile
    var isVisible: Boolean = false
        private set

    fun onResume() {
        isVisible = true
    }

    fun onPause() {
        isVisible = false
    }
}
