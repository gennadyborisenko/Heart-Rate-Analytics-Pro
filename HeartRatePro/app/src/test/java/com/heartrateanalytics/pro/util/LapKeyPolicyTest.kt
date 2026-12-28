package com.heartrateanalytics.pro.util

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LapKeyPolicyTest {

    private fun decide(
        action: Int = KeyEvent.ACTION_DOWN,
        key: Int = KeyEvent.KEYCODE_VOLUME_UP,
        repeat: Int = 0,
        modifiers: Int = 0,
        enabled: Boolean = true,
        recording: Boolean = true,
        editing: Boolean = false,
        dialog: Boolean = false
    ) = LapKeyPolicy.decide(action, key, repeat, modifiers, enabled, recording, editing, dialog)

    @Test
    fun `volume down marks a lap and is swallowed`() {
        val d = decide()
        assertTrue(d.consume)
        assertTrue(d.markLap)
    }

    @Test
    fun `key release is swallowed so the volume does not move`() {
        val d = decide(action = KeyEvent.ACTION_UP)
        assertTrue(d.consume)
        assertFalse(d.markLap)
    }

    @Test
    fun `held key repeats are swallowed without extra laps`() {
        val d = decide(repeat = 3)
        assertTrue(d.consume)
        assertFalse("a long press must not mark several laps", d.markLap)
    }

    @Test
    fun `nothing happens outside a workout`() {
        val d = decide(recording = false)
        assertFalse(d.consume)
        assertFalse(d.markLap)
    }

    @Test
    fun `the switch in the profile disables interception`() {
        val d = decide(enabled = false)
        assertFalse(d.consume)
    }

    @Test
    fun `typing in a field keeps its enter key`() {
        val d = decide(key = KeyEvent.KEYCODE_ENTER, editing = true)
        assertFalse(d.consume)
        assertFalse(d.markLap)
    }

    @Test
    fun `open dialog keeps its keys`() {
        val d = decide(dialog = true)
        assertFalse(d.consume)
    }

    @Test
    fun `modified keys are left to the system`() {
        val d = decide(modifiers = KeyEvent.META_CTRL_ON)
        assertFalse(d.consume)
    }

    @Test
    fun `other keys are untouched`() {
        val d = decide(key = KeyEvent.KEYCODE_A)
        assertFalse(d.consume)
    }

    @Test
    fun `every supported remote key is recognised`() {
        listOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        ).forEach { key ->
            assertTrue("key $key", decide(key = key).consume)
        }
    }
}
