package com.heartrateanalytics.pro.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.data.AppDatabase
import com.heartrateanalytics.pro.data.HeartRateRecord as DbHeartRateRecord
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.ui.MainActivity
import com.heartrateanalytics.pro.util.CsvExporter
import com.heartrateanalytics.pro.util.HealthConnectManager
import com.heartrateanalytics.pro.util.HrSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class BleService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: AppDatabase
    private lateinit var settings: HrSettings
    private lateinit var zoneCalculator: PulseZoneCalculator

    private val mainHandler = Handler(Looper.getMainLooper())
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bleScanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var currentDevice: BluetoothDevice? = null

    private var sessionId: Long? = null
    private var sessionStartedAt: Long = 0L
    private var isRecording = false
    private var sampleCount = 0

    private val _foundDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    val foundDevices: StateFlow<List<BleDeviceItem>> = _foundDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var isReconnectScheduled = false
    private val pendingReconnectRunnable = Runnable { reconnectNow() }

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_ON && currentDevice != null &&
                    BleStateHolder.state.value.connectionState != ConnectionState.CONNECTED
                ) {
                    reconnectNow()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = AppDatabase.getInstance(applicationContext)
        settings = HrSettings(applicationContext)
        zoneCalculator = PulseZoneCalculator(settings.maxHr, settings.rhr)
        bluetoothAdapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        createNotificationChannel()
        registerReceiver(bluetoothStateReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SCAN_START -> startScan()
            ACTION_SCAN_STOP -> stopScan()
            ACTION_CONNECT -> {
                val address = intent.getStringExtra(EXTRA_DEVICE_ADDRESS) ?: return START_STICKY
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME)
                val device = try {
                    bluetoothAdapter?.getRemoteDevice(address)
                } catch (_: IllegalArgumentException) {
                    null
                }
                if (device != null) connectToDevice(device, name)
            }
            ACTION_DISCONNECT -> disconnect(clearDevice = true)
            ACTION_START_SESSION -> startSession()
            ACTION_STOP_SESSION -> stopSessionAndSave()
            ACTION_STOP_SELF -> {
                disconnect(clearDevice = true)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopScan()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(bluetoothStateReceiver)
        } catch (_: IllegalArgumentException) {
        }
        disconnectInternal()
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------
    // Scanning
    // ---------------------------------------------------------------------

    private fun hasScanPermission(): Boolean {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return permissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        if (!hasScanPermission()) {
            _isScanning.value = false
            BleStateHolder.update { it.copy(connectionState = ConnectionState.DISCONNECTED) }
            return
        }
        if (bluetoothAdapter == null || !bluetoothAdapter!!.isEnabled) {
            _isScanning.value = false
            return
        }
        bleScanner = bluetoothAdapter?.bluetoothLeScanner
        if (bleScanner == null) {
            _isScanning.value = false
            return
        }

        _foundDevices.value = emptyList()
        _isScanning.value = true

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(HeartRateServiceUuids.HEART_RATE_SERVICE))
            .build()
        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            bleScanner?.startScan(listOf(filter), scanSettings, scanCallback)
        } catch (_: SecurityException) {
            _isScanning.value = false
            return
        }

        mainHandler.postDelayed({
            if (_isScanning.value) {
                stopScan()
            }
        }, SCAN_DURATION_MS)
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            result ?: return
            val device = result.device ?: return
            val name = try {
                device.name
            } catch (_: SecurityException) {
                null
            } ?: result.scanRecord?.deviceName ?: "HR Sensor"
            val item = BleDeviceItem(
                device = device,
                name = name,
                address = device.address,
                rssi = result.rssi
            )
            _foundDevices.update { list ->
                val existing = list.indexOfFirst { it.address == item.address }
                if (existing >= 0) {
                    list.toMutableList().also { it[existing] = item }
                } else {
                    list + item
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "BLE scan failed: $errorCode")
            _isScanning.value = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (_isScanning.value) {
            _isScanning.value = false
            try {
                bleScanner?.stopScan(scanCallback)
            } catch (_: SecurityException) {
            } catch (_: IllegalStateException) {
            }
        }
    }

    // ---------------------------------------------------------------------
    // Connection
    // ---------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice, name: String?) {
        if (!hasScanPermission()) return
        stopScan()
        cancelReconnect()
        disconnectInternal()

        currentDevice = device
        BleStateHolder.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                deviceName = name ?: safeDeviceName(device),
                deviceAddress = device.address
            )
        }
        try {
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(this, false, gattCallback)
            }
        } catch (_: SecurityException) {
            BleStateHolder.update { it.copy(connectionState = ConnectionState.DISCONNECTED) }
            return
        }
        ensureForegroundNotification()
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice): String? = try {
        device.name
    } catch (_: SecurityException) {
        null
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt?, status: Int, newState: Int) {
            if (gatt == null) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                cancelReconnect()
                BleStateHolder.update {
                    it.copy(connectionState = ConnectionState.CONNECTED)
                }
                ensureForegroundNotification()
                try {
                    gatt.discoverServices()
                } catch (_: SecurityException) {
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                BleStateHolder.update {
                    it.copy(connectionState = ConnectionState.RECONNECTING)
                }
                closeGatt()
                ensureForegroundNotification()
                scheduleReconnect()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt?, status: Int) {
            if (gatt == null || status != BluetoothGatt.GATT_SUCCESS) return
            val service = gatt.getService(HeartRateServiceUuids.HEART_RATE_SERVICE)
            if (service == null) {
                BleStateHolder.update { it.copy(connectionState = ConnectionState.DISCONNECTED) }
                return
            }
            val characteristic = service.getCharacteristic(HeartRateServiceUuids.HEART_RATE_MEASUREMENT)
            if (characteristic == null) {
                BleStateHolder.update { it.copy(connectionState = ConnectionState.DISCONNECTED) }
                return
            }
            try {
                gatt.setCharacteristicNotification(characteristic, true)
                val descriptor = characteristic.getDescriptor(HeartRateServiceUuids.CCCD_DESCRIPTOR)
                if (descriptor != null) {
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(descriptor)
                }
            } catch (_: SecurityException) {
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            characteristic?.value?.let { handleHrData(it) }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleHrData(value)
        }
    }

    private fun handleHrData(value: ByteArray) {
        val hr = parseHeartRate(value) ?: return
        val zone = zoneCalculator.zoneFor(hr)
        BleStateHolder.addHrSample(hr, zone)

        if (isRecording) {
            val sid = sessionId ?: return
            val ts = System.currentTimeMillis()
            sampleCount++
            scope.launch {
                db.hrDao().insertRecord(
                    DbHeartRateRecord(
                        sessionId = sid,
                        timestamp = ts,
                        heartRate = hr,
                        zone = zone
                    )
                )
            }
        }
        updateForegroundNotification(hr, zone)
    }

    private fun parseHeartRate(value: ByteArray): Int? {
        if (value.isEmpty()) return null
        val flags = value[0].toInt() and 0xFF
        val isUint16 = (flags and 0x01) != 0
        return if (isUint16) {
            if (value.size < 3) return null
            (value[1].toInt() and 0xFF) or ((value[2].toInt() and 0xFF) shl 8)
        } else {
            if (value.size < 2) return null
            value[1].toInt() and 0xFF
        }
    }

    @SuppressLint("MissingPermission")
    private fun scheduleReconnect() {
        if (currentDevice == null) return
        if (isReconnectScheduled) return
        isReconnectScheduled = true
        BleStateHolder.update { it.copy(connectionState = ConnectionState.RECONNECTING) }
        mainHandler.postDelayed(pendingReconnectRunnable, RECONNECT_DELAY_MS)
    }

    private fun cancelReconnect() {
        isReconnectScheduled = false
        mainHandler.removeCallbacks(pendingReconnectRunnable)
    }

    @SuppressLint("MissingPermission")
    private fun reconnectNow() {
        isReconnectScheduled = false
        val device = currentDevice ?: return
        if (!hasScanPermission()) return
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            scheduleReconnect()
            return
        }
        BleStateHolder.update { it.copy(connectionState = ConnectionState.RECONNECTING) }
        closeGatt()
        try {
            gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (_: SecurityException) {
            scheduleReconnect()
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        try {
            gatt?.disconnect()
        } catch (_: SecurityException) {
        }
        try {
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal() {
        closeGatt()
    }

    private fun disconnect(clearDevice: Boolean) {
        cancelReconnect()
        disconnectInternal()
        if (clearDevice) {
            currentDevice = null
            BleStateHolder.update {
                it.copy(
                    connectionState = ConnectionState.DISCONNECTED,
                    deviceName = null,
                    deviceAddress = null,
                    currentHr = null
                )
            }
        } else {
            BleStateHolder.update { it.copy(connectionState = ConnectionState.DISCONNECTED) }
        }
        if (!isRecording && clearDevice) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            ensureForegroundNotification()
        }
    }

    // ---------------------------------------------------------------------
    // Training session
    // ---------------------------------------------------------------------

    private fun startSession() {
        if (isRecording) return
        val start = System.currentTimeMillis()
        scope.launch {
            val id = db.hrDao().insertSession(
                SessionEntity(startedAt = start)
            )
            sessionId = id
            sessionStartedAt = start
            isRecording = true
            sampleCount = 0
            BleStateHolder.update {
                it.copy(
                    sessionId = id,
                    isRecording = true,
                    sessionStartedAt = start,
                    sampleCount = 0
                )
            }
            ensureForegroundNotification()
        }
    }

    private fun stopSessionAndSave() {
        if (!isRecording) return
        isRecording = false
        val sid = sessionId ?: return
        val endedAt = System.currentTimeMillis()
        val startedAt = sessionStartedAt
        BleStateHolder.update { it.copy(isRecording = false) }

        scope.launch {
            val records = db.hrDao().getRecordsForSession(sid)
            val avg = if (records.isEmpty()) 0 else records.map { it.heartRate }.average().toInt()
            val max = records.maxOfOrNull { it.heartRate } ?: 0
            val csvPath = try {
                CsvExporter.export(applicationContext, sid, records).absolutePath
            } catch (_: Exception) {
                null
            }
            db.hrDao().finishSession(
                sessionId = sid,
                endedAt = endedAt,
                avgHr = avg,
                maxHr = max,
                sampleCount = records.size,
                csvPath = csvPath
            )
            if (records.isNotEmpty() && HealthConnectManager.isAvailable(applicationContext)) {
                val ok = HealthConnectManager.syncSession(
                    context = applicationContext,
                    sessionStart = startedAt,
                    sessionEnd = endedAt,
                    records = records
                )
                if (ok) db.hrDao().markSynced(sid, true)
            }
            sessionId = null
            sessionStartedAt = 0L
            sampleCount = 0
            BleStateHolder.update {
                it.copy(sessionId = null, sessionStartedAt = 0L)
            }
            ensureForegroundNotification()
        }
    }

    // ---------------------------------------------------------------------
    // Foreground notifications (silent, IMPORTANCE_LOW)
    // ---------------------------------------------------------------------

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun ensureForegroundNotification() {
        val notification = buildNotification(
            hr = BleStateHolder.state.value.currentHr,
            zone = BleStateHolder.state.value.currentZone
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else {
                        0
                    }
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
        }
    }

    private fun updateForegroundNotification(hr: Int, zone: Int) {
        val notification = buildNotification(hr, zone)
        val manager = getSystemService(NotificationManager::class.java)
        if (isRecording || currentDevice != null) {
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(hr: Int?, zone: Int): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val state = BleStateHolder.state.value
        val title = getString(R.string.notification_title)
        val text = when {
            hr != null -> getString(R.string.notification_hr, hr)
            state.connectionState == ConnectionState.CONNECTED ->
                getString(R.string.notification_waiting)
            else -> getString(R.string.notification_text_connected)
        }
        val subtitle = if (state.isRecording) {
            getString(R.string.notification_text_running)
        } else {
            null
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        if (subtitle != null) {
            builder.setSubText(subtitle)
        }
        if (hr != null) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        return builder.build()
    }

    companion object {
        private const val TAG = "BleService"

        const val CHANNEL_ID = "hr_monitoring_channel"
        const val NOTIFICATION_ID = 1001
        private const val SCAN_DURATION_MS = 10_000L
        private const val RECONNECT_DELAY_MS = 5_000L

        const val ACTION_SCAN_START = "com.heartrateanalytics.pro.action.SCAN_START"
        const val ACTION_SCAN_STOP = "com.heartrateanalytics.pro.action.SCAN_STOP"
        const val ACTION_CONNECT = "com.heartrateanalytics.pro.action.CONNECT"
        const val ACTION_DISCONNECT = "com.heartrateanalytics.pro.action.DISCONNECT"
        const val ACTION_START_SESSION = "com.heartrateanalytics.pro.action.START_SESSION"
        const val ACTION_STOP_SESSION = "com.heartrateanalytics.pro.action.STOP_SESSION"
        const val ACTION_STOP_SELF = "com.heartrateanalytics.pro.action.STOP_SELF"

        const val EXTRA_DEVICE_ADDRESS = "extra_device_address"
        const val EXTRA_DEVICE_NAME = "extra_device_name"

        fun startScan(context: Context) {
            send(context, ACTION_SCAN_START)
        }

        fun stopScan(context: Context) {
            send(context, ACTION_SCAN_STOP)
        }

        fun connect(context: Context, address: String, name: String?) {
            val intent = Intent(context, BleService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_DEVICE_ADDRESS, address)
                putExtra(EXTRA_DEVICE_NAME, name)
            }
            start(context, intent)
        }

        fun disconnect(context: Context) {
            send(context, ACTION_DISCONNECT)
        }

        fun startSession(context: Context) {
            send(context, ACTION_START_SESSION)
        }

        fun stopSession(context: Context) {
            send(context, ACTION_STOP_SESSION)
        }

        fun stopSelf(context: Context) {
            send(context, ACTION_STOP_SELF)
        }

        private fun send(context: Context, action: String) {
            start(context, Intent(context, BleService::class.java).setAction(action))
        }

        private fun start(context: Context, intent: Intent) {
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                context.startService(intent)
            }
        }
    }
}
