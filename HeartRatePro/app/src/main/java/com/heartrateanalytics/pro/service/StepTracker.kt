package com.heartrateanalytics.pro.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * Counts steps for the running workout.
 *
 * Order of preference:
 *  1. `TYPE_STEP_COUNTER` — a hardware pedometer that reports a cumulative value since boot,
 *     the most accurate source (it already filters arm swing and false steps).
 *  2. `TYPE_STEP_DETECTOR` — fires one event per detected step, also hardware.
 *  3. `TYPE_ACCELEROMETER` — fallback for devices without a pedometer: a light low-pass
 *     filter plus a hysteresis peak detector. Noisier, but keeps cadence available.
 *
 * Step sensors return nothing without `ACTIVITY_RECOGNITION` on Android 10+, so the service
 * only starts the tracker when the permission was granted; otherwise [isAvailable] stays false
 * and laps are stored without cadence.
 */
class StepTracker(context: Context) : SensorEventListener {

    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private var mode = Mode.NONE
    private var baseline = 0f
    private var detectorSteps = 0
    private var accelSteps = 0

    // accelerometer fallback state
    private val gravity = FloatArray(3)
    private var smooth = 0f
    private var armed = true
    private var lastStepAt = 0L

    /** Steps counted since [start]; monotonic, never negative. */
    var steps: Int = 0
        private set

    /** Called on the sensor thread whenever [steps] grows. */
    var onSteps: ((Int) -> Unit)? = null

    val isAvailable: Boolean get() = mode != Mode.NONE

    /** True when the count comes from a hardware pedometer rather than the accelerometer. */
    val usesPedometer: Boolean
        get() = mode == Mode.STEP_COUNTER || mode == Mode.STEP_DETECTOR

    fun start() {
        val manager = sensors ?: return
        stop()
        steps = 0
        detectorSteps = 0
        accelSteps = 0
        baseline = 0f
        smooth = 0f
        armed = true
        lastStepAt = 0L
        val counter = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val detector = manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        mode = when {
            counter != null -> Mode.STEP_COUNTER
            detector != null -> Mode.STEP_DETECTOR
            accelerometer != null -> Mode.ACCELEROMETER
            else -> Mode.NONE
        }
        val sensor = when (mode) {
            Mode.STEP_COUNTER -> counter
            Mode.STEP_DETECTOR -> detector
            Mode.ACCELEROMETER -> accelerometer
            Mode.NONE -> null
        } ?: return
        val delay = if (mode == Mode.ACCELEROMETER) SensorManager.SENSOR_DELAY_GAME
        else SensorManager.SENSOR_DELAY_UI
        try {
            if (!manager.registerListener(this, sensor, delay)) mode = Mode.NONE
        } catch (_: Exception) {
            mode = Mode.NONE
        }
    }

    fun stop() {
        try {
            sensors?.unregisterListener(this)
        } catch (_: Exception) {
        }
        mode = Mode.NONE
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (mode) {
            Mode.STEP_COUNTER -> {
                val value = event.values.firstOrNull() ?: return
                // The counter is cumulative since boot and resets on reboot, so the first
                // reading of the session becomes the baseline.
                if (baseline <= 0f) baseline = value
                val counted = (value - baseline).toInt().coerceAtLeast(0)
                publish(counted)
            }
            Mode.STEP_DETECTOR -> {
                detectorSteps++
                publish(detectorSteps)
            }
            Mode.ACCELEROMETER -> countFromAccelerometer(event)
            Mode.NONE -> Unit
        }
    }

    private fun publish(value: Int) {
        if (value <= steps) return
        steps = value
        onSteps?.invoke(value)
    }

    private fun countFromAccelerometer(event: SensorEvent) {
        val alpha = 0.8f
        for (i in 0..2) gravity[i] = alpha * gravity[i] + (1 - alpha) * event.values[i]
        val x = event.values[0] - gravity[0]
        val y = event.values[1] - gravity[1]
        val z = event.values[2] - gravity[2]
        val magnitude = sqrt(x * x + y * y + z * z)
        smooth = 0.7f * smooth + 0.3f * magnitude

        val now = SystemClock.elapsedRealtime()
        if (smooth > STEP_PEAK) {
            if (armed && now - lastStepAt >= MIN_STEP_INTERVAL_MS) {
                accelSteps++
                lastStepAt = now
                publish(accelSteps)
            }
            armed = false
        } else if (smooth < STEP_VALLEY) {
            armed = true
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private enum class Mode { NONE, STEP_COUNTER, STEP_DETECTOR, ACCELEROMETER }

    private companion object {
        /** Peak threshold on the gravity-free magnitude, in m/s². */
        const val STEP_PEAK = 1.6f
        const val STEP_VALLEY = 0.6f

        /** 240 steps/min is the fastest realistic cadence; guards against double counts. */
        const val MIN_STEP_INTERVAL_MS = 250L
    }
}
