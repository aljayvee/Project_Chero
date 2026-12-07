package com.chero.autoswipe.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.chero.autoswipe.data.WaveSensorMode
import com.chero.autoswipe.engine.CameraWaveDirection
import com.chero.autoswipe.engine.LightShadowWaveDetector
import com.chero.autoswipe.engine.ProximityThresholdPolicy
import com.chero.autoswipe.engine.ProximityWaveDetector
import com.chero.autoswipe.engine.WaveAction
import com.chero.autoswipe.engine.WaveDecision
import com.chero.autoswipe.engine.WaveRejectionReason
import kotlin.math.abs

enum class WaveInputSource(val label: String) {
    NONE("Idle"),
    PROXIMITY("Proximity"),
    LIGHT("Light shadow"),
    CAMERA("Front camera")
}

/**
 * Live hardware telemetry snapshot emitted for the Wave Sensor Test sheet.
 */
data class WaveSensorTelemetry(
    val isListening: Boolean = false,
    val mode: WaveSensorMode = WaveSensorMode.AUTO,
    val doubleWaveEnabled: Boolean = true,
    val hasProximitySensor: Boolean = false,
    val hasLightSensor: Boolean = false,
    val hasFrontCamera: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val proximitySensorName: String = "",
    val proximityMaxRangeCm: Float = 0f,
    val proximityDistanceCm: Float? = null,
    val proximityNear: Boolean = false,
    val proximityEverTriggered: Boolean = false,
    val lightLux: Float? = null,
    val lightBaselineLux: Float = 0f,
    val lightShadowActive: Boolean = false,
    val cameraActive: Boolean = false,
    val cameraDetail: String = "Off",
    val cameraMotionCoverage: Float = 0f,
    val cameraLastDirection: CameraWaveDirection = CameraWaveDirection.NONE,
    val cameraUnavailableReason: String? = null,
    val lastTriggeredSource: WaveInputSource = WaveInputSource.NONE,
    val lastAction: WaveAction = WaveAction.NONE,
    val lastHoldDurationMs: Long? = null,
    val lastRejectionReason: WaveRejectionReason? = null
)

/**
 * Coordinates Chero's hands-free wave inputs:
 * - `TYPE_PROXIMITY` + `TYPE_LIGHT` sensors (1 wave = Next, optional 2 quick waves = Previous, 1.2s hold = Pause/Resume).
 * - Optional Front Camera directional wave tracker (`WaveSensorMode.CAMERA_DIRECTIONAL`) for true physical
 *   Wave Up (Next) and Wave Down (Previous), automatically falling back to proximity/light if camera is busy or blocked.
 */
class ProximityWaveController(
    private val context: Context,
    private val onWaveSwipe: () -> Unit,
    private val onWaveSwipeDown: () -> Unit = {},
    private val onHoldReady: () -> Unit = {},
    private val onHoldTogglePause: () -> Unit,
    private val onHoldCancelled: () -> Unit = {},
    private val onTelemetry: ((WaveSensorTelemetry) -> Unit)? = null
) : SensorEventListener {

    companion object {
        private const val TAG = "CheroWave"
        private const val PROXIMITY_PRIORITY_SUPPRESS_LIGHT_MS = 1_500L
        private const val MAX_HAL_TIMESTAMP_DRIFT_MS = 5_000L

        fun isSensorAvailable(context: Context): Boolean {
            return hasProximitySensor(context) || hasLightSensor(context) || hasFrontCamera(context)
        }

        fun hasProximitySensor(context: Context): Boolean {
            return try {
                val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                selectBestProximitySensor(sm) != null
            } catch (_: Throwable) {
                false
            }
        }

        fun hasLightSensor(context: Context): Boolean {
            return try {
                val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                sm?.getDefaultSensor(Sensor.TYPE_LIGHT) != null
            } catch (_: Throwable) {
                false
            }
        }

        fun hasFrontCamera(context: Context): Boolean {
            return FrontCameraWaveTracker.hasFrontCamera(context)
        }

        fun hasCameraPermission(context: Context): Boolean {
            return FrontCameraWaveTracker.hasCameraPermission(context)
        }

        private fun selectBestProximitySensor(sm: SensorManager?): Sensor? {
            if (sm == null) return null
            val all = try {
                sm.getSensorList(Sensor.TYPE_PROXIMITY).orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
            if (all.size > 1) {
                val physical = all.firstOrNull { sensor ->
                    val n = sensor.name.orEmpty().lowercase()
                    !n.contains("virtual") && !n.contains("ear hover") && !n.contains("palm") && !n.contains("ultrasound")
                }
                if (physical != null) return physical
            }
            return sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) ?: all.firstOrNull()
        }
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor: Sensor? = selectBestProximitySensor(sensorManager)
    private val lightSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val hasFrontCam: Boolean = FrontCameraWaveTracker.hasFrontCamera(context)
    private val detector = ProximityWaveDetector()
    private val lightDetector = LightShadowWaveDetector()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cameraStatus = CameraWaveStatus(
        hasPermission = FrontCameraWaveTracker.hasCameraPermission(context)
    )

    private val cameraTracker = FrontCameraWaveTracker(
        context = context,
        onWaveUp = {
            if (isListening && currentMode == WaveSensorMode.CAMERA_DIRECTIONAL) {
                activeSource = WaveInputSource.CAMERA
                lastAction = WaveAction.WAVE_SWIPE
                lastHoldDurationMs = null
                lastRejectionReason = null
                onWaveSwipe()
                emitTelemetry()
            }
        },
        onWaveDown = {
            if (isListening && currentMode == WaveSensorMode.CAMERA_DIRECTIONAL) {
                activeSource = WaveInputSource.CAMERA
                lastAction = WaveAction.WAVE_SWIPE_DOWN
                lastHoldDurationMs = null
                lastRejectionReason = null
                onWaveSwipeDown()
                emitTelemetry()
            }
        },
        onStatusChanged = { status ->
            cameraStatus = status
            // If front camera failed mid-session, fall back to proximity/light sensors cleanly
            if (isListening && currentMode == WaveSensorMode.CAMERA_DIRECTIONAL &&
                !status.active && status.unavailableReason != null &&
                !proximityRegistered && !lightRegistered
            ) {
                registerScalarSensors(wantProximity = proximitySensor != null, wantLight = lightSensor != null)
            }
            emitTelemetry()
        }
    )

    private var isListening = false
    private var currentMode = WaveSensorMode.AUTO
    private var doubleWaveEnabled = true
    private var tremorSafeEnabled = false
    private var proximityRegistered = false
    private var lightRegistered = false
    private var proximityNear = false
    private var proximityDistanceCm: Float? = null
    private var lastLightLux: Float? = null
    private var proximityEverTriggered = false
    private var activeSource = WaveInputSource.NONE
    private var suppressLightUntilMs = 0L
    private var lastAction = WaveAction.NONE
    private var lastHoldDurationMs: Long? = null
    private var lastRejectionReason: WaveRejectionReason? = null

    private val timeoutRunnable = Runnable {
        if (!isListening) return@Runnable
        val nowMs = SystemClock.elapsedRealtime()
        val decision = detector.onTimeoutCheck(nowMs)
        if (decision.rejectionReason == WaveRejectionReason.HELD_TOO_LONG) {
            lightDetector.onCoverTimedOut()
            if (activeSource == WaveInputSource.LIGHT) {
                activeSource = WaveInputSource.NONE
            }
        }
        handleDecision(decision)
        emitTelemetry()
    }

    fun isAvailable(): Boolean = proximitySensor != null || lightSensor != null || hasFrontCam

    fun setActive(
        active: Boolean,
        mode: WaveSensorMode = currentMode,
        doubleWaveSwipeBack: Boolean = doubleWaveEnabled,
        tremorSafe: Boolean = tremorSafeEnabled
    ) {
        if (tremorSafeEnabled != tremorSafe) {
            tremorSafeEnabled = tremorSafe
            detector.setTremorSafe(tremorSafe)
            cameraTracker.setTremorSafe(tremorSafe)
        }
        if (active && isListening && mode == currentMode) {
            if (doubleWaveEnabled != doubleWaveSwipeBack) {
                doubleWaveEnabled = doubleWaveSwipeBack
                detector.setDoubleWaveEnabled(doubleWaveSwipeBack)
                emitTelemetry()
            }
            // Retry camera if permission was just granted while in camera mode
            if (mode == WaveSensorMode.CAMERA_DIRECTIONAL &&
                !cameraStatus.active &&
                FrontCameraWaveTracker.hasCameraPermission(context)
            ) {
                stop()
            } else {
                return
            }
        }
        if (!active) {
            currentMode = mode
            doubleWaveEnabled = doubleWaveSwipeBack
            detector.setDoubleWaveEnabled(doubleWaveSwipeBack)
            stop()
            return
        }

        if (isListening) {
            stop()
        }

        currentMode = mode
        doubleWaveEnabled = doubleWaveSwipeBack
        detector.setDoubleWaveEnabled(doubleWaveSwipeBack)
        detector.setTremorSafe(tremorSafe)
        cameraTracker.setTremorSafe(tremorSafe)
        resetRuntimeState()

        if (mode == WaveSensorMode.CAMERA_DIRECTIONAL) {
            isListening = true
            val startedCam = cameraTracker.start()
            if (!startedCam) {
                // Camera permission missing or unavailable: fall back to scalar sensors if present
                val anyFallback = registerScalarSensors(
                    wantProximity = proximitySensor != null,
                    wantLight = lightSensor != null
                )
                isListening = anyFallback || hasFrontCam
            }
            emitTelemetry()
            return
        }

        val wantProximity = (mode == WaveSensorMode.AUTO || mode == WaveSensorMode.PROXIMITY_ONLY) && proximitySensor != null
        val wantLight = (mode == WaveSensorMode.LIGHT_ONLY || (mode == WaveSensorMode.AUTO && !proximityEverTriggered)) && lightSensor != null
        if (!wantProximity && !wantLight) {
            emitTelemetry()
            return
        }

        isListening = registerScalarSensors(wantProximity = wantProximity, wantLight = wantLight)
        emitTelemetry()
    }

    private fun registerScalarSensors(wantProximity: Boolean, wantLight: Boolean): Boolean {
        val sm = sensorManager ?: return false
        var anyRegistered = false
        val prox = if (wantProximity) proximitySensor else null
        if (prox != null && !proximityRegistered) {
            proximityRegistered = try {
                sm.registerListener(
                    this,
                    prox,
                    SensorManager.SENSOR_DELAY_GAME,
                    0,
                    mainHandler
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register proximity sensor", t)
                false
            }
            if (proximityRegistered) {
                anyRegistered = true
                Log.d(
                    TAG,
                    "Registered proximity: name=${prox.name}, maxRange=${prox.maximumRange}, res=${prox.resolution}"
                )
            }
        }

        val light = if (wantLight) lightSensor else null
        if (light != null && !lightRegistered) {
            lightRegistered = try {
                sm.registerListener(
                    this,
                    light,
                    SensorManager.SENSOR_DELAY_GAME,
                    0,
                    mainHandler
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register light sensor", t)
                false
            }
            if (lightRegistered) {
                anyRegistered = true
                Log.d(TAG, "Registered light fallback: name=${light.name}, maxRange=${light.maximumRange}")
            }
        }
        return anyRegistered || proximityRegistered || lightRegistered
    }

    fun stop() {
        mainHandler.removeCallbacks(timeoutRunnable)
        cameraTracker.stop()
        if (isListening || proximityRegistered || lightRegistered) {
            try {
                sensorManager?.unregisterListener(this)
            } catch (_: Throwable) {
            }
            isListening = false
            proximityRegistered = false
            lightRegistered = false
        }
        resetRuntimeState()
        emitTelemetry()
    }

    private fun resetRuntimeState() {
        detector.reset()
        lightDetector.reset()
        proximityNear = false
        proximityDistanceCm = null
        lastLightLux = null
        activeSource = WaveInputSource.NONE
        suppressLightUntilMs = 0L
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isListening || event == null) return
        val timestampMs = resolveEventTimestampMs(event.timestamp)

        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> handleProximityEvent(event, timestampMs)
            Sensor.TYPE_LIGHT -> handleLightEvent(event, timestampMs)
        }
    }

    private fun handleProximityEvent(event: SensorEvent, timestampMs: Long) {
        val sensor = proximitySensor ?: return
        val distance = event.values.firstOrNull() ?: return
        val wasNear = proximityNear
        val isNear = ProximityThresholdPolicy.isNear(
            distance = distance,
            maximumRange = sensor.maximumRange,
            resolution = sensor.resolution,
            currentlyNear = wasNear
        )
        proximityDistanceCm = distance
        proximityNear = isNear

        if (isNear || wasNear) {
            proximityEverTriggered = true
            suppressLightUntilMs = timestampMs + PROXIMITY_PRIORITY_SUPPRESS_LIGHT_MS
            // Once a hardware proximity sensor proves it works in AUTO mode, retire the light
            // shadow fallback so dim-room head/body shadows cannot trigger phantom waves.
            if (currentMode == WaveSensorMode.AUTO && lightRegistered) {
                unregisterLightFallback()
            } else if (activeSource == WaveInputSource.LIGHT && isNear) {
                lightDetector.onCoverTimedOut()
            }
            activeSource = WaveInputSource.PROXIMITY
            val decision = detector.onProximityChanged(isNear, timestampMs)
            handleDecision(decision)
            if (!isNear) {
                activeSource = WaveInputSource.NONE
            }
        }
        emitTelemetry()
    }

    private fun unregisterLightFallback() {
        val light = lightSensor ?: return
        try {
            sensorManager?.unregisterListener(this, light)
        } catch (_: Throwable) {
        }
        lightRegistered = false
        lightDetector.reset()
        Log.d(TAG, "Hardware proximity confirmed; retired ambient light fallback")
    }

    private fun handleLightEvent(event: SensorEvent, timestampMs: Long) {
        val lux = event.values.firstOrNull() ?: return
        lastLightLux = lux

        if ((currentMode == WaveSensorMode.AUTO && proximityEverTriggered) ||
            timestampMs < suppressLightUntilMs ||
            proximityNear ||
            activeSource == WaveInputSource.PROXIMITY
        ) {
            emitTelemetry()
            return
        }

        val transition = lightDetector.onLightChanged(lux, timestampMs)
        if (transition != null) {
            activeSource = if (transition) WaveInputSource.LIGHT else WaveInputSource.NONE
            val decision = detector.onProximityChanged(isNear = transition, timestampMs = timestampMs)
            handleDecision(decision)
        }
        emitTelemetry()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun resolveEventTimestampMs(eventTimestampNs: Long): Long {
        val nowMs = SystemClock.elapsedRealtime()
        if (eventTimestampNs <= 0L) return nowMs
        val eventMs = eventTimestampNs / 1_000_000L
        return if (abs(nowMs - eventMs) <= MAX_HAL_TIMESTAMP_DRIFT_MS) {
            eventMs
        } else {
            nowMs
        }
    }

    private fun handleDecision(decision: WaveDecision) {
        mainHandler.removeCallbacks(timeoutRunnable)

        if (decision.action != WaveAction.NONE || decision.rejectionReason != null) {
            lastAction = decision.action
            lastHoldDurationMs = decision.holdDurationMs
            lastRejectionReason = decision.rejectionReason
        }

        val nextDelay = decision.nextCheckDelayMs
        if (nextDelay != null && nextDelay > 0L) {
            mainHandler.postDelayed(timeoutRunnable, nextDelay)
        }

        when (decision.action) {
            WaveAction.WAVE_SWIPE -> onWaveSwipe()
            WaveAction.WAVE_SWIPE_DOWN -> onWaveSwipeDown()
            WaveAction.HOLD_READY -> onHoldReady()
            WaveAction.HOLD_TOGGLE_PAUSE -> onHoldTogglePause()
            WaveAction.HOLD_CANCELLED -> onHoldCancelled()
            WaveAction.NONE -> Unit
        }
    }

    private fun emitTelemetry() {
        val cb = onTelemetry ?: return
        val reportedSource = when {
            activeSource != WaveInputSource.NONE -> activeSource
            cameraStatus.active -> WaveInputSource.CAMERA
            proximityEverTriggered -> WaveInputSource.PROXIMITY
            lightDetector.inShadow || lightRegistered -> WaveInputSource.LIGHT
            else -> WaveInputSource.NONE
        }
        cb(
            WaveSensorTelemetry(
                isListening = isListening,
                mode = currentMode,
                doubleWaveEnabled = doubleWaveEnabled,
                hasProximitySensor = proximitySensor != null,
                hasLightSensor = lightSensor != null,
                hasFrontCamera = hasFrontCam,
                hasCameraPermission = FrontCameraWaveTracker.hasCameraPermission(context),
                proximitySensorName = proximitySensor?.name.orEmpty(),
                proximityMaxRangeCm = proximitySensor?.maximumRange ?: 0f,
                proximityDistanceCm = proximityDistanceCm,
                proximityNear = proximityNear,
                proximityEverTriggered = proximityEverTriggered,
                lightLux = if (lightRegistered) lastLightLux else null,
                lightBaselineLux = lightDetector.baselineLux,
                lightShadowActive = lightDetector.inShadow,
                cameraActive = cameraStatus.active,
                cameraDetail = cameraStatus.detail,
                cameraMotionCoverage = cameraStatus.motionCoverage,
                cameraLastDirection = cameraStatus.lastDirection,
                cameraUnavailableReason = cameraStatus.unavailableReason,
                lastTriggeredSource = reportedSource,
                lastAction = lastAction,
                lastHoldDurationMs = lastHoldDurationMs,
                lastRejectionReason = lastRejectionReason
            )
        )
    }
}
