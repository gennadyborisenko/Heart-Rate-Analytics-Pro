package com.heartrateanalytics.pro.service

import com.heartrateanalytics.pro.util.Cadence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SamplePoint(
    val timestamp: Long,
    val hr: Int,
    val zone: Int
)

/**
 * Process-wide holder for BLE/training state so that UI survives
 * Activity recreation and stays in sync with [BleService].
 */
object BleStateHolder {

    private val _state = MutableStateFlow(BleState())
    val state: StateFlow<BleState> = _state.asStateFlow()

    private val _liveSamples = MutableStateFlow<List<SamplePoint>>(emptyList())
    val liveSamples: StateFlow<List<SamplePoint>> = _liveSamples.asStateFlow()

    private val _foundDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    val foundDevices: StateFlow<List<BleDeviceItem>> = _foundDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun update(transform: (BleState) -> BleState) {
        _state.value = transform(_state.value)
    }

    fun addHrSample(hr: Int, zone: Int, isRecording: Boolean, timestamp: Long = System.currentTimeMillis()) {
        _state.value = _state.value.copy(
            currentHr = hr,
            currentZone = zone,
            sampleCount = if (isRecording) _state.value.sampleCount + 1 else _state.value.sampleCount
        )
        if (isRecording) {
            val point = SamplePoint(timestamp, hr, zone)
            _liveSamples.value = (_liveSamples.value + point).takeLast(MAX_LIVE_SAMPLES)
        }
    }

    fun startSession(sessionId: Long, startedAt: Long) {
        _liveSamples.value = emptyList()
        _state.value = _state.value.copy(
            sessionId = sessionId,
            isRecording = true,
            sessionStartedAt = startedAt,
            sampleCount = 0,
            lapCount = 0,
            lastLapSplitMs = 0L,
            steps = 0,
            cadence = 0
        )
    }

    fun stopSession() {
        _state.value = _state.value.copy(
            isRecording = false,
            sessionId = null,
            sessionStartedAt = 0L,
            lapCount = 0,
            lastLapSplitMs = 0L,
            steps = 0,
            cadence = 0
        )
    }

    fun onLapMarked(lapCount: Int, splitMs: Long, steps: Int = 0, cadenceSpm: Int = 0) {
        _state.value = _state.value.copy(
            lapCount = lapCount,
            lastLapSplitMs = splitMs,
            lastLapSteps = steps,
            cadence = cadenceSpm
        )
    }

    /** Live step count from [StepTracker]; ignored when no workout is running. */
    fun onStepsChanged(steps: Int, isRecording: Boolean) {
        if (!isRecording) return
        if (_state.value.steps == steps) return
        val startedAt = _state.value.sessionStartedAt
        val cadence = if (startedAt > 0L) {
            Cadence.spm(steps, System.currentTimeMillis() - startedAt)
        } else {
            0
        }
        _state.value = _state.value.copy(steps = steps, cadence = cadence)
    }

    fun setFoundDevices(devices: List<BleDeviceItem>) {
        _foundDevices.value = devices
    }

    fun upsertDevice(item: BleDeviceItem) {
        _foundDevices.update { list ->
            val index = list.indexOfFirst { it.address == item.address }
            if (index >= 0) {
                list.toMutableList().also { it[index] = item }
            } else {
                list + item
            }
        }
    }

    fun clearDevices() {
        _foundDevices.value = emptyList()
    }

    fun setScanning(scanning: Boolean) {
        _isScanning.value = scanning
    }

    private const val MAX_LIVE_SAMPLES = 3000
}

