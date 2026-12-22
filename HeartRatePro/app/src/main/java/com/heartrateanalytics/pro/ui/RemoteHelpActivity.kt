package com.heartrateanalytics.pro.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import com.heartrateanalytics.pro.databinding.ActivityRemoteHelpBinding

/** In-app guide: how to pair a BLE camera remote and how lap marking works. */
class RemoteHelpActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemoteHelpBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemoteHelpBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarRemoteHelp.setNavigationOnClickListener { finish() }
        binding.btnRemoteHelpDone.setOnClickListener { finish() }
        binding.btnOpenBluetoothSettings.setOnClickListener { openBluetoothSettings() }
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
