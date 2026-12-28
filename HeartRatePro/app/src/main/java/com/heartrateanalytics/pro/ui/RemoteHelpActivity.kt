package com.heartrateanalytics.pro.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.databinding.ActivityRemoteHelpBinding
import com.heartrateanalytics.pro.service.LapAccessibilityService

/** In-app guide: how to pair a BLE camera remote and how lap marking works. */
class RemoteHelpActivity : BaseActivity() {

    private lateinit var binding: ActivityRemoteHelpBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemoteHelpBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)

        binding.toolbarRemoteHelp.setNavigationOnClickListener { finish() }
        binding.btnRemoteHelpDone.setOnClickListener { finish() }
        binding.btnOpenBluetoothSettings.setOnClickListener { openBluetoothSettings() }
        binding.btnOpenA11ySettings.setOnClickListener {
            LapAccessibilityService.openSettings(this)
        }
    }

    override fun onResume() {
        super.onResume()
        renderLockService()
    }

    /** The service can be toggled in system settings, so the state is re-read on every resume. */
    private fun renderLockService() {
        val enabled = LapAccessibilityService.isEnabled(this)
        binding.tvA11yStatus.setText(
            if (enabled) R.string.remote_help_lock_status_on else R.string.remote_help_lock_status_off
        )
        binding.tvA11yStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (enabled) R.color.primary else R.color.text_secondary
            )
        )
        binding.tvA11yHint.setText(
            if (enabled) R.string.remote_help_lock_hint_on else R.string.remote_help_lock_hint_off
        )
    }

    private fun openBluetoothSettings() {
        val bluetooth = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        try {
            startActivity(bluetooth)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
                // Nothing else to offer on this device.
            }
        }
    }
}
