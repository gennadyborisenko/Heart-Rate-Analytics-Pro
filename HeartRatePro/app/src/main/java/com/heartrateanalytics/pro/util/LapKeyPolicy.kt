package com.heartrateanalytics.pro.util

import android.view.KeyEvent

/**
 * Decides what to do with a hardware key event coming from a selfie-remote.
 *
 * Remotes that pair as HID keyboards usually send VOLUME_UP / VOLUME_DOWN, and those keys are
 * handled by the system audio service: if the event is not swallowed on **both** the down and the
 * up, the media volume moves and the music the user is listening to gets louder or quieter.
 *
 * Pure so the decision table can be unit-tested: the Activity only feeds it the event.
 */
object LapKeyPolicy {

    val LAP_KEYS = setOf(
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_CAMERA,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
    )

    /** What the caller should do with the event. */
    data class Decision(
        val consume: Boolean,
        val markLap: Boolean
    )

    fun decide(
        action: Int,
        keyCode: Int,
        repeatCount: Int,
        modifiers: Int,
        lapKeyEnabled: Boolean,
        recording: Boolean,
        editingText: Boolean = false,
        dialogOpen: Boolean = false
    ): Decision {
        if (keyCode !in LAP_KEYS) return Decision(false, false)
        if (modifiers and (KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON or KeyEvent.META_META_ON) != 0) {
            return Decision(false, false)
        }
        if (!lapKeyEnabled || !recording) return Decision(false, false)
        // Never eat Enter while the user types in a field, and never eat keys while a dialog
        // (device picker) is open — the remote would otherwise "press" its buttons.
        if (editingText || dialogOpen) return Decision(false, false)
        return when (action) {
            KeyEvent.ACTION_DOWN -> Decision(consume = true, markLap = repeatCount == 0)
            KeyEvent.ACTION_UP -> Decision(consume = true, markLap = false)
            else -> Decision(false, false)
        }
    }
}
