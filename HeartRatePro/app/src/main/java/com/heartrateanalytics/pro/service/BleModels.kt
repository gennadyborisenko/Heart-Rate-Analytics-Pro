package com.heartrateanalytics.pro.service

import android.bluetooth.BluetoothDevice

object HeartRateServiceUuids {
    val HEART_RATE_SERVICE = java.util.UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    val HEART_RATE_MEASUREMENT = java.util.UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    val CCCD_DESCRIPTOR = java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}

data class BleDeviceItem(
    val device: BluetoothDevice,
    val name: String,
    val address: String,
    val rssi: Int
) {
    override fun equals(other: Any?): Boolean = other is BleDeviceItem && other.address == address
    override fun hashCode(): Int = address.hashCode()
}

enum class ConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

data class BleState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val currentHr: Int? = null,
    val currentZone: Int = 0,
    val sessionId: Long? = null,
    val isRecording: Boolean = false,
    val sessionStartedAt: Long = 0L,
    val sampleCount: Int = 0,
    val lapCount: Int = 0,
    val lastLapSplitMs: Long = 0L,
    val steps: Int = 0,
    val lastLapSteps: Int = 0,
    val cadence: Int = 0
)
