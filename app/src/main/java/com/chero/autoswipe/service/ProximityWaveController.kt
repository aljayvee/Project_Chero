package com.chero.autoswipe.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.chero.autoswipe.engine.ProximityWaveDetector
import com.chero.autoswipe.engine.WaveAction
import com.chero.autoswipe.engine.WaveDecision

/**
 * Wraps Android's TYPE_PROXIMITY sensor so hands-free hand waves only run when explicitly enabled,
 * screen is interactive, and the user is inside a targeted app (zero idle battery drain).
 */
class ProximityWaveController(
    context: Context,
    private val onSingleWave: () -> Unit,
    private val onDoubleWave: () -> Unit
) : SensorEventListener {

    companion object {
        fun isSensorAvailable(context: Context): Boolean {
            return try {
                val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null
            } catch (_: Throwable) {
                false
            }
        }
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val detector = ProximityWaveDetector()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isListening = false
    private val timeoutRunnable = Runnable {
        if (!isListening) return@Runnable
        val decision = detector.onTimeoutCheck(SystemClock.uptimeMillis())
        handleDecision(decision)
    }

    fun isAvailable(): Boolean = proximitySensor != null

    fun setActive(active: Boolean) {
        if (active == isListening) return
        if (active) {
            val sm = sensorManager ?: return
            val sensor = proximitySensor ?: return
            detector.reset()
            try {
                val registered = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
                isListening = registered
            } catch (_: Throwable) {
                isListening = false
            }
        } else {
            stop()
        }
    }

    fun stop() {
        mainHandler.removeCallbacks(timeoutRunnable)
        if (isListening) {
            try {
                sensorManager?.unregisterListener(this)
            } catch (_: Throwable) {
            }
            isListening = false
        }
        detector.reset()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isListening || event == null || event.sensor.type != Sensor.TYPE_PROXIMITY) return
        val sensor = proximitySensor ?: return
        val distance = event.values.firstOrNull() ?: return
        // Standard Android proximity threshold: < maxRange (capped at 5cm) counts as NEAR
        val nearThreshold = minOf(sensor.maximumRange, 5.0f)
        val isNear = distance < nearThreshold
        val decision = detector.onProximityChanged(isNear, SystemClock.uptimeMillis())
        handleDecision(decision)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun handleDecision(decision: WaveDecision) {
        mainHandler.removeCallbacks(timeoutRunnable)
        when (decision.action) {
            WaveAction.SINGLE_WAVE -> onSingleWave()
            WaveAction.DOUBLE_WAVE -> onDoubleWave()
            WaveAction.NONE -> {
                val delay = decision.confirmDelayMs
                if (delay != null && delay > 0L) {
                    mainHandler.postDelayed(timeoutRunnable, delay)
                }
            }
        }
    }
}
