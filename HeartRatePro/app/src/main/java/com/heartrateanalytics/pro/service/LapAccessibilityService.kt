package com.heartrateanalytics.pro.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.LapKeyPolicy
import com.heartrateanalytics.pro.util.UiPresence

/**
 * Optional, off by default: lets the Bluetooth remote mark laps while the phone is locked.
 *
 * Android gives key events to the keyguard, not to background apps, so without this service a
 * remote press on a locked phone only changed the media volume. An accessibility service with
 * `flagRequestFilterKeyEvents` sees the keys at the input dispatcher — before the system audio
 * handler — so the same press becomes a lap and the volume stays where it was.
 *
 * Scope is deliberately tiny: no window content is read (`canRetrieveWindowContent=false`), no
 * events are observed (the XML subscribes to a single event type and the callback is empty),
 * and the key handling only runs while a workout is recording and the app itself is in the
 * background. Everything else falls straight through to the system.
 */
class LapAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "connected: key filtering ready")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Log.i(TAG, "unbound")
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // On screen the Activity handles the keys (it also keeps dialogs and text fields safe).
        if (UiPresence.isVisible) return false

        val decision = LapKeyPolicy.decide(
            action = event.action,
            keyCode = event.keyCode,
            repeatCount = event.repeatCount,
            modifiers = event.modifiers,
            lapKeyEnabled = HrSettings(this).lapKeyEnabled,
            recording = BleStateHolder.state.value.isRecording
        )
        if (decision.markLap) BleService.markLap(this)
        Log.d(
            TAG,
            "key=${event.keyCode} action=${event.action} visible=${UiPresence.isVisible} " +
                "recording=${BleStateHolder.state.value.isRecording} " +
                "consume=${decision.consume} lap=${decision.markLap}"
        )
        return decision.consume
    }

    companion object {

        private const val TAG = "LapA11y"

        /**
         * Reads the secure setting first: it is exactly what the user sees in the accessibility
         * screen, and some builds do not report the service in the manager list until it is bound.
         * The manager list stays as a fallback.
         */
        fun isEnabled(context: Context): Boolean {
            val component = ComponentName(context, LapAccessibilityService::class.java)
            val raw = try {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            } catch (_: Exception) {
                null
            }
            val full = component.flattenToString()
            val short = component.flattenToShortString()
            val listed = raw
                ?.split(':')
                ?.any { it.equals(full, true) || it.equals(short, true) }
                ?: false
            if (listed) return true

            val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
            return manager
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { info ->
                    val service = info.resolveInfo?.serviceInfo ?: return@any false
                    service.packageName == context.packageName &&
                        service.name == LapAccessibilityService::class.java.name
                }
        }

        fun openSettings(context: Context) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Exception) {
                    // Nothing else to offer on this device.
                }
            }
        }
    }
}
