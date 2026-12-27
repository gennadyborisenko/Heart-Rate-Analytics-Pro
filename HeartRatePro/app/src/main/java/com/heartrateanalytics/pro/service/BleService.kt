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
import com.heartrateanalytics.pro.data.LapEntity
import com.heartrateanalytics.pro.util.Cadence
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.ui.MainActivity
import com.heartrateanalytics.pro.util.CsvExporter
import com.heartrateanalytics.pro.util.HealthConnectManager
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.PulseZoneCalculator
import com.heartrateanalytics.pro.util.TrainingFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    private var lastLapAt = 0L
    private lateinit var stepTracker: StepTracker
    private var stepsAtLastLap = 0
    private var stepsTotal = 0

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
        stepTracker = StepTracker(applicationContext).apply {
            onSteps = { value -> BleStateHolder.onStepsChanged(value, isRecording) }
        }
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
            ACTION_MARK_LAP -> markLapInternal()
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
        // The service is started via startForegroundService(), so promote it to
        // foreground right away to avoid a RemoteServiceException.
        ensureForegroundNotification()

        if (!hasScanPermission()) {
            BleStateHolder.setScanning(false)
            return
        }
        if (bluetoothAdapter == null || !bluetoothAdapter!!.isEnabled) {
            BleStateHolder.setScanning(false)
            return
        }
        bleScanner = bluetoothAdapter?.bluetoothLeScanner
        if (bleScanner == null) {
            BleStateHolder.setScanning(false)
            return
        }

        BleStateHolder.clearDevices()
        BleStateHolder.setScanning(true)
        if (BleStateHolder.state.value.connectionState != ConnectionState.CONNECTED) {
            BleStateHolder.update { it.copy(connectionState = ConnectionState.SCANNING) }
        }

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(HeartRateServiceUuids.HEART_RATE_SERVICE))
            .build()
        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            bleScanner?.startScan(listOf(filter), scanSettings, scanCallback)
        } catch (_: SecurityException) {
            BleStateHolder.setScanning(false)
            return
        }

        mainHandler.postDelayed({
            if (BleStateHolder.isScanning.value) {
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
            BleStateHolder.upsertDevice(item)
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "BLE scan failed: $errorCode")
            BleStateHolder.setScanning(false)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (BleStateHolder.isScanning.value) {
            BleStateHolder.setScanning(false)
            try {
                bleScanner?.stopScan(scanCallback)
            } catch (_: SecurityException) {
            } catch (_: IllegalStateException) {
            }
            if (BleStateHolder.state.value.connectionState == ConnectionState.SCANNING) {
                BleStateHolder.update { it.copy(connectionState = ConnectionState.DISCONNECTED) }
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
        BleStateHolder.addHrSample(hr, zone, isRecording)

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
        ensureForegroundNotification()
        zoneCalculator = settings.zoneCalculator()
        val start = System.currentTimeMillis()
        scope.launch {
            val id = db.hrDao().insertSession(
                SessionEntity(startedAt = start)
            )
            sessionId = id
            sessionStartedAt = start
            lastLapAt = start
            isRecording = true
            sampleCount = 0
            stepsAtLastLap = 0
            stepsTotal = 0
            startStepTracking()
            BleStateHolder.startSession(id, start)
            ensureForegroundNotification()
        }
    }

    /**
     * Starts step counting only when the platform allows it: step sensors are silent on
     * Android 10+ without ACTIVITY_RECOGNITION. A refusal is not an error — laps are then
     * stored without steps and cadence.
     */
    private fun startStepTracking() {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        try {
            stepTracker.start()
        } catch (_: Exception) {
        }
    }

    /**
     * Marks a lap at the current moment: stores the split, cumulative distance and the
     * average heart rate since the previous lap. Triggered by the on-screen button or by
     * a BLE camera-remote key (volume/enter) forwarded from [MainActivity].
     */
    private fun markLapInternal() {
        if (!isRecording) return
        val sid = sessionId ?: return
        val now = System.currentTimeMillis()
        // Shutter remotes can emit key down/up pairs or repeats; one press is one lap.
        if (BleStateHolder.state.value.lapCount > 0 && now - lastLapAt < MIN_LAP_INTERVAL_MS) {
            return
        }
        val lapNumber = BleStateHolder.state.value.lapCount + 1
        val from = if (lastLapAt > 0L) lastLapAt else sessionStartedAt
        val split = (now - from).coerceAtLeast(0L)
        lastLapAt = now
        // Steps are read before the state update so the notification shows this lap's cadence.
        val lapSteps = (stepTracker.steps - stepsAtLastLap).coerceAtLeast(0)
        stepsAtLastLap = stepTracker.steps
        val cadence = Cadence.spm(lapSteps, split)
        BleStateHolder.onLapMarked(lapNumber, split, lapSteps, cadence)
        updateForegroundNotification(
            BleStateHolder.state.value.currentHr ?: 0,
            BleStateHolder.state.value.currentZone
        )

        val distance = lapNumber * settings.lapLengthMeters
        val elapsed = (now - sessionStartedAt).coerceAtLeast(0L)
        scope.launch {
            val samples = try {
                db.hrDao().getRecordsForSession(sid).filter { it.timestamp in from..now }
            } catch (_: Exception) {
                emptyList()
            }
            val avg = if (samples.isEmpty()) 0 else samples.map { it.heartRate }.average().toInt()
            try {
                db.hrDao().insertLap(
                    LapEntity(
                        sessionId = sid,
                        number = lapNumber,
                        timestamp = now,
                        elapsedMs = elapsed,
                        splitMs = split,
                        distanceMeters = distance,
                        avgHr = avg,
                        steps = lapSteps,
                        cadenceSpm = cadence
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun stopSessionAndSave() {
        if (!isRecording) return
        isRecording = false
        val sid = sessionId ?: return
        val endedAt = System.currentTimeMillis()
        val startedAt = sessionStartedAt
        stepsTotal = stepTracker.steps
        stepTracker.stop()
        BleStateHolder.update { it.copy(isRecording = false) }

        scope.launch {
            val records = db.hrDao().getRecordsForSession(sid)
            val avg = if (records.isEmpty()) 0 else records.map { it.heartRate }.average().toInt()
            val max = records.maxOfOrNull { it.heartRate } ?: 0
            val baseName = TrainingFiles.baseName(
                userName = settings.userName,
                startedAt = startedAt,
                number = TrainingFiles.numberFor(db.hrDao(), startedAt)
            )
            val csvPath = try {
                CsvExporter.export(
                    applicationContext,
                    TrainingFiles.samplesFileName(baseName),
                    records
                ).absolutePath
            } catch (_: Exception) {
                null
            }
            db.hrDao().finishSession(
                sessionId = sid,
                endedAt = endedAt,
                avgHr = avg,
                maxHr = max,
                sampleCount = records.size,
                csvPath = csvPath,
                stepsTotal = stepsTotal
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
            lastLapAt = 0L
            BleStateHolder.stopSession()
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
            if (state.lapCount > 0) {
                getString(
                    R.string.notification_lap,
                    state.lapCount,
                    CsvExporter.formatDuration(state.lastLapSplitMs)
                )
            } else {
                getString(R.string.notification_text_running)
            }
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
        private const val MIN_LAP_INTERVAL_MS = 1_200L

        const val ACTION_SCAN_START = "com.heartrateanalytics.pro.action.SCAN_START"
        const val ACTION_SCAN_STOP = "com.heartrateanalytics.pro.action.SCAN_STOP"
        const val ACTION_CONNECT = "com.heartrateanalytics.pro.action.CONNECT"
        const val ACTION_DISCONNECT = "com.heartrateanalytics.pro.action.DISCONNECT"
        const val ACTION_START_SESSION = "com.heartrateanalytics.pro.action.START_SESSION"
        const val ACTION_STOP_SESSION = "com.heartrateanalytics.pro.action.STOP_SESSION"
        const val ACTION_MARK_LAP = "com.heartrateanalytics.pro.action.MARK_LAP"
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

        /** Marks a lap during an active session (button in the UI or a BLE remote key). */
        fun markLap(context: Context) {
            send(context, ACTION_MARK_LAP)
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
