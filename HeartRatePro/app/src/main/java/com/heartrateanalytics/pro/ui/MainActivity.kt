package com.heartrateanalytics.pro.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.databinding.ActivityMainBinding
import com.heartrateanalytics.pro.databinding.DialogDevicesBinding
import com.heartrateanalytics.pro.service.BleService
import com.heartrateanalytics.pro.service.BleStateHolder
import com.heartrateanalytics.pro.service.ConnectionState
import com.heartrateanalytics.pro.service.HeartRateServiceUuids
import com.heartrateanalytics.pro.util.CsvExporter
import com.heartrateanalytics.pro.util.HealthConnectManager
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.LapKeyPolicy
import kotlinx.coroutines.launch

class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var viewModel: MainViewModel

    private var deviceDialog: AlertDialog? = null
    private var devicesBinding: DialogDevicesBinding? = null
    private var devicesAdapter: DeviceAdapter? = null

    private var pendingAfterPermission: (() -> Unit)? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // Only Bluetooth permissions are mandatory. Denying notifications must not
        // block scanning — the foreground notification just stays hidden.
        val bleGranted = requiredBlePermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        if (bleGranted) {
            pendingAfterPermission?.invoke()
        } else {
            Toast.makeText(this, R.string.scan_permission_denied, Toast.LENGTH_SHORT).show()
        }
        pendingAfterPermission = null
    }

    private val bluetoothEnableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            pendingAfterPermission?.invoke()
        }
        pendingAfterPermission = null
    }

    private val healthPermissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        // Start workout regardless of Health Connect permission.
        BleService.startSession(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)
        viewModel = androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]

        ChartHelper.setupChart(binding.chartRealtime)
        binding.toolbar.inflateMenu(R.menu.main_menu)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_history) {
                startActivity(Intent(this, HistoryActivity::class.java))
                true
            } else {
                false
            }
        }
        setupListeners()
        observeState()

        if (!HrSettings(this).profileCompleted) {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshProfile()
        renderState()
    }

    /**
     * Selfie remotes pair as HID keyboards and send VOLUME_UP/VOLUME_DOWN. The system changes
     * media volume on the key *down*, and the release still goes to the volume controller, so
     * consuming the event only in `onKeyDown` let the volume move anyway — and it moved the
     * music the user was listening to. Intercepting in `dispatchKeyEvent` and swallowing both
     * ACTION_DOWN (with repeats) and ACTION_UP keeps the volume slider untouched while the lap
     * is marked.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isLapRemoteKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun isLapRemoteKey(event: KeyEvent): Boolean {
        val decision = LapKeyPolicy.decide(
            action = event.action,
            keyCode = event.keyCode,
            repeatCount = event.repeatCount,
            modifiers = event.modifiers,
            lapKeyEnabled = HrSettings(this).lapKeyEnabled,
            recording = BleStateHolder.state.value.isRecording,
            editingText = currentFocus is android.widget.EditText,
            dialogOpen = deviceDialog?.isShowing == true
        )
        if (decision.markLap) BleService.markLap(this)
        return decision.consume
    }

    private fun setupListeners() {
        binding.btnScan.setOnClickListener {
            scanWithPermissions {
                BleService.startScan(this)
                showDeviceDialog()
            }
        }

        binding.btnDisconnect.setOnClickListener {
            BleService.disconnect(this)
        }

        binding.btnStart.setOnClickListener {
            if (BleStateHolder.state.value.connectionState != ConnectionState.CONNECTED) {
                Toast.makeText(this, R.string.not_connected, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startWorkoutWithHealthPermission()
        }

        binding.btnFinish.setOnClickListener {
            BleService.stopSession(this)
        }

        binding.btnLap.setOnClickListener {
            BleService.markLap(this)
        }

        binding.btnLapHelp.setOnClickListener {
            startActivity(Intent(this, RemoteHelpActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
    }

    /**
     * Step sensors need ACTIVITY_RECOGNITION on Android 10+. The permission is optional:
     * a refusal only means laps are recorded without steps and cadence.
     */
    private val activityRecognitionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { startWorkoutAfterHealth() }

    private fun startWorkoutWithHealthPermission() {
        val needsStepPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) != PackageManager.PERMISSION_GRANTED
        if (needsStepPermission) {
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            return
        }
        startWorkoutAfterHealth()
    }

    private fun startWorkoutAfterHealth() {
        if (!HealthConnectManager.isAvailable(this)) {
            BleService.startSession(this)
            return
        }
        lifecycleScope.launch {
            val granted = HealthConnectManager.hasPermission(this@MainActivity)
            if (granted) {
                BleService.startSession(this@MainActivity)
            } else {
                try {
                    healthPermissionLauncher.launch(HealthConnectManager.requiredPermissions())
                } catch (_: Exception) {
                    BleService.startSession(this@MainActivity)
                }
            }
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.bleState.collect { renderState() } }
                launch { viewModel.liveSamples.collect { samples ->
                    ChartHelper.renderLive(binding.chartRealtime, samples)
                } }
                launch { viewModel.tick.collect { renderState() } }
                launch { viewModel.profile.collect { renderState() } }
            }
        }
    }

    /**
     * Paints the zone chip with the zone colour and picks a readable label colour: the zone
     * palette contains both light (grey, yellow) and dark (blue, red) colours, so a fixed white
     * label was unreadable in half of the cases — and worse in the dark theme.
     */
    private fun applyZonePill(colorRes: Int) {
        val color = ContextCompat.getColor(this, colorRes)
        binding.tvZone.backgroundTintList = android.content.res.ColorStateList.valueOf(color)
        binding.tvZone.setTextColor(if (isLightColor(color)) DARK_TEXT else WHITE_TEXT)
    }

    /** Relative luminance per WCAG; the zone colours are flat, so a threshold is enough. */
    private fun isLightColor(color: Int): Boolean {
        fun channel(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val luminance = 0.2126 * channel(Color.red(color)) +
            0.7152 * channel(Color.green(color)) +
            0.0722 * channel(Color.blue(color))
        return luminance > 0.33
    }

    private fun renderState() {
        val state = BleStateHolder.state.value
        val samples = BleStateHolder.liveSamples.value
        val profile = viewModel.profile.value
        val zoneCalc = profile.zoneCalculator()

        binding.tvGreeting.text = if (profile.name.isBlank()) {
            getString(R.string.greeting_default)
        } else {
            getString(R.string.greeting_named, profile.name)
        }

        binding.tvDeviceName.text = state.deviceName ?: getString(R.string.no_device)
        binding.tvConnectionStatus.text = connectionLabel(state.connectionState)
        binding.tvConnectionDot.setTextColor(
            when (state.connectionState) {
                ConnectionState.CONNECTED -> ContextCompat.getColor(this, R.color.secondary)
                ConnectionState.CONNECTING, ConnectionState.RECONNECTING ->
                    ContextCompat.getColor(this, R.color.zone_3)
                else -> ContextCompat.getColor(this, R.color.text_secondary)
            }
        )
        binding.btnDisconnect.visibility =
            if (state.deviceAddress != null &&
                state.connectionState != ConnectionState.DISCONNECTED
            ) android.view.View.VISIBLE else android.view.View.GONE

        binding.btnScan.text = if (BleStateHolder.isScanning.value) {
            getString(R.string.scanning)
        } else {
            getString(R.string.scan)
        }
        binding.btnScan.isEnabled = !BleStateHolder.isScanning.value

        val hr = state.currentHr
        binding.tvHeartRate.text = hr?.toString() ?: getString(R.string.hr_placeholder)
        binding.tvHeartRate.alpha = if (hr == null) 0.22f else 1f
        if (hr != null) {
            val zone = state.currentZone
            binding.tvZone.text = UiText.zoneLabel(this, zone)
            applyZonePill(zoneColorRes(zone))
            binding.tvZoneRange.text = UiText.zoneRange(this, zoneCalc, zone)
        } else {
            binding.tvZone.text = getString(R.string.zone_none)
            applyZonePill(R.color.zone_0)
            binding.tvZoneRange.text = ""
        }

        val isRecording = state.isRecording
        binding.btnStart.visibility =
            if (isRecording) android.view.View.GONE else android.view.View.VISIBLE
        binding.btnFinish.visibility =
            if (isRecording) android.view.View.VISIBLE else android.view.View.GONE
        binding.btnStart.isEnabled =
            state.connectionState == ConnectionState.CONNECTED && !isRecording

        if (isRecording && state.sessionStartedAt > 0) {
            val elapsed = (System.currentTimeMillis() - state.sessionStartedAt).coerceAtLeast(0)
            binding.tvDuration.text = CsvExporter.formatDuration(elapsed)
        } else {
            binding.tvDuration.text = "00:00"
        }

        if (isRecording && samples.isNotEmpty()) {
            val avg = samples.map { it.hr }.average().toInt()
            binding.tvAverage.text = avg.toString()
        } else {
            binding.tvAverage.text = "—"
        }

        binding.tvSettingsSummary.text = if (profile.maxHrIsAuto) {
            getString(
                R.string.settings_summary_auto,
                profile.maxHr,
                profile.rhr,
                profile.lapLengthMeters
            )
        } else {
            getString(
                R.string.settings_summary_manual,
                profile.maxHr,
                profile.rhr,
                profile.lapLengthMeters
            )
        }

        binding.btnLap.isEnabled = isRecording
        binding.tvLapInfo.text = when {
            !isRecording -> getString(R.string.lap_info_idle, profile.lapLengthMeters)
            state.lapCount == 0 -> getString(R.string.lap_info_no_laps, profile.lapLengthMeters)
            else -> getString(
                R.string.lap_info_running,
                state.lapCount,
                UiText.distance(this, state.lapCount * profile.lapLengthMeters),
                CsvExporter.formatDuration(state.lastLapSplitMs)
            )
        }
    }

    private fun zoneColorRes(zone: Int): Int = when (zone) {
        0 -> R.color.zone_0
        1 -> R.color.zone_1
        2 -> R.color.zone_2
        3 -> R.color.zone_3
        4 -> R.color.zone_4
        5 -> R.color.zone_5
        else -> R.color.zone_0
    }

    private fun connectionLabel(state: ConnectionState): String = when (state) {
        ConnectionState.DISCONNECTED -> getString(R.string.not_connected)
        ConnectionState.SCANNING -> getString(R.string.scanning)
        ConnectionState.CONNECTING -> getString(R.string.connecting)
        ConnectionState.CONNECTED -> getString(R.string.connected)
        ConnectionState.RECONNECTING -> getString(R.string.reconnecting)
    }

    // ---------------------------------------------------------------------
    // Permissions
    // ---------------------------------------------------------------------

    private fun requiredBlePermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return list.toTypedArray()
    }

    /** Bluetooth permissions plus notifications, which are optional. */
    private fun permissionsToRequest(): Array<String> {
        val list = missingBlePermissions().toMutableList()
        if (needsNotificationPermission()) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED

    /** Asked separately from Bluetooth permissions so a refusal cannot block scanning. */
    private fun requestNotificationsIfNeeded() {
        if (needsNotificationPermission()) {
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    private fun missingBlePermissions(): Array<String> =
        requiredBlePermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()

    private fun scanWithPermissions(action: () -> Unit) {
        val missing = missingBlePermissions()
        if (missing.isNotEmpty()) {
            pendingAfterPermission = {
                ensureBluetoothEnabled(action)
            }
            permissionLauncher.launch(permissionsToRequest())
            return
        }
        requestNotificationsIfNeeded()
        ensureBluetoothEnabled(action)
    }

    private fun ensureBluetoothEnabled(action: () -> Unit) {
        val adapter = (getSystemService(android.content.Context.BLUETOOTH_SERVICE)
                as? android.bluetooth.BluetoothManager)?.adapter
        if (adapter == null) {
            Toast.makeText(this, R.string.scan_bluetooth_off, Toast.LENGTH_SHORT).show()
            return
        }
        if (!adapter.isEnabled) {
            pendingAfterPermission = action
            try {
                bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: SecurityException) {
                Toast.makeText(this, R.string.scan_bluetooth_off, Toast.LENGTH_SHORT).show()
            }
            return
        }
        action()
    }

    // ---------------------------------------------------------------------
    // Device selection dialog
    // ---------------------------------------------------------------------

    private fun showDeviceDialog() {
        val dialogBinding = DialogDevicesBinding.inflate(LayoutInflater.from(this))
        devicesBinding = dialogBinding
        val adapter = DeviceAdapter { item ->
            deviceDialog?.dismiss()
            connectWithPermissions(item.address, item.name)
        }
        devicesAdapter = adapter
        dialogBinding.rvDevices.layoutManager = LinearLayoutManager(this)
        dialogBinding.rvDevices.adapter = adapter
        dialogBinding.tvDevicesEmpty.visibility = android.view.View.GONE
        dialogBinding.progressScan.visibility = android.view.View.VISIBLE
        dialogBinding.tvScanStatus.text = getString(R.string.scanning)

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.close) { _, _ ->
                BleService.stopScan(this)
            }
            .setOnDismissListener {
                BleService.stopScan(this)
                devicesBinding = null
                devicesAdapter = null
                deviceDialog = null
            }
            .create()
        deviceDialog = dialog
        dialog.show()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.foundDevices.collect { list ->
                        adapter.submitList(list)
                        devicesBinding?.tvDevicesEmpty?.visibility =
                            if (!BleStateHolder.isScanning.value && list.isEmpty())
                                android.view.View.VISIBLE else android.view.View.GONE
                    }
                }
                launch {
                    viewModel.isScanning.collect { scanning ->
                        devicesBinding?.progressScan?.visibility =
                            if (scanning) android.view.View.VISIBLE else android.view.View.GONE
                        devicesBinding?.tvScanStatus?.text =
                            if (scanning) getString(R.string.scanning)
                            else getString(R.string.scan)
                        val list = BleStateHolder.foundDevices.value
                        devicesBinding?.tvDevicesEmpty?.visibility =
                            if (!scanning && list.isEmpty())
                                android.view.View.VISIBLE else android.view.View.GONE
                    }
                }
            }
        }
    }

    private fun connectWithPermissions(address: String, name: String?) {
        val missing = missingBlePermissions()
        if (missing.isNotEmpty()) {
            pendingAfterPermission = { BleService.connect(this, address, name) }
            permissionLauncher.launch(permissionsToRequest())
        } else {
            requestNotificationsIfNeeded()
            ensureBluetoothEnabled { BleService.connect(this, address, name) }
        }
    }

    companion object {
        private val WHITE_TEXT = 0xFFFFFFFF.toInt()
        private val DARK_TEXT = 0xFF202124.toInt()

    }
}
