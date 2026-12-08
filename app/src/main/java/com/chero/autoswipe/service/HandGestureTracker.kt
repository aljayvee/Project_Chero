package com.chero.autoswipe.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CustomHandPose
import com.chero.autoswipe.data.HandGesture
import com.chero.autoswipe.data.HandGestureSensitivity
import com.chero.autoswipe.data.SwitchAction
import com.chero.autoswipe.engine.BlackFrameDetector
import com.chero.autoswipe.engine.HandGestureDetector
import com.chero.autoswipe.engine.HandGestureRejectionLog
import com.chero.autoswipe.engine.HandGestureTrigger
import com.chero.autoswipe.engine.HandLandmarkPoint
import com.chero.autoswipe.engine.HandLandmarksSample
import com.chero.autoswipe.engine.HandMotionGatePolicy
import com.chero.autoswipe.engine.HandThermalTier
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.util.ArrayDeque
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class CapturedCustomPose(
    val signature: List<Float>,
    val orientationDx: Float?,
    val orientationDy: Float?
)

sealed class CustomPoseCaptureResult {
    data class Success(val pose: CapturedCustomPose) : CustomPoseCaptureResult()
    data object NotEnoughFrames : CustomPoseCaptureResult()
    data object UnsteadyHand : CustomPoseCaptureResult()
    data class TooSimilarToExisting(val existingName: String) : CustomPoseCaptureResult()
}

data class HandGestureStatus(
    val active: Boolean = false,
    val hasPermission: Boolean = false,
    val handDetected: Boolean = false,
    val detail: String = "Off",
    val activeCandidate: HandGestureTrigger? = null,
    val lastTriggered: HandGestureTrigger? = null,
    val holdProgress: Float = 0f,
    val pinchRatio: Float = 0f,
    val neuralLabel: String? = null,
    val neuralConfidence: Float = 0f,
    val landmarks: List<HandLandmarkPoint> = emptyList(),
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val canCaptureCustomPose: Boolean = false,
    val unavailableReason: String? = null
)

/**
 * Dual-pipeline Google MediaPipe GestureRecognizer tracker optimized for both 4 GB budget phones
 * and flagship devices:
 *
 * - **Calibration Preview Mode (`startWithPreview`)**: Uses certified AndroidX Jetpack CameraX
 *   (`PreviewView` + `ImageAnalysis`) for distortion-free mirrored front-camera preview and
 *   real-time 21-point hand skeleton overlay.
 * - **Headless Background Mode (`startHeadless`)**: Uses a zero-CameraX direct Camera2 + tiny
 *   `ImageReader` (`>= 240x180`, hardware-matched `[15, 15]` fps) with pre-allocated buffers so
 *   on-demand 8-second gesture bursts open fast and release 100% of camera/ML memory immediately.
 * - Uses MediaPipe `RunningMode.VIDEO` (`recognizeForVideo`) at `Process.THREAD_PRIORITY_BACKGROUND`
 *   with adaptive two-gear frame pacing so UI and video playback stay smooth.
 */
class HandGestureTracker(
    private val context: Context,
    private val onGestureTriggered: (HandGestureTrigger) -> Unit,
    private val onStatusChanged: (HandGestureStatus) -> Unit = {},
    private val onContinuousGestureStep: ((HandGestureTrigger) -> Unit)? = null
) {

    companion object {
        private const val TAG = "CheroHandGesture"
        private const val MODEL_ASSET_PATH = "gesture_recognizer.task"
        private const val ACTIVE_INTERVAL_MS = 125L
        private const val ACTIVE_INTERVAL_BUDGET_MS = 150L
        private const val IDLE_INTERVAL_MS = 320L
        private const val IDLE_INTERVAL_BUDGET_MS = 400L
        private const val ACTIVE_HOLD_AFTER_HAND_LOST_MS = 1_400L
        private const val SIGNATURE_BUFFER_SIZE = 6
        private const val MIN_CAPTURE_FRAMES = 4
        private const val CAPTURE_FRESHNESS_MS = 1_500L
        private const val MAX_CAPTURE_FRAME_MAE = 0.06f
        private const val MIN_CAPTURE_ORIENTATION_COS = 0.90f
        private const val DUPLICATE_POSE_MAE = 0.085f

        fun hasFrontCamera(context: Context): Boolean = FrontCameraWaveTracker.hasFrontCamera(context)

        fun hasCameraPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED

        private fun findFrontCameraId(context: Context): String? {
            return try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
                cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                        CameraCharacteristics.LENS_FACING_FRONT
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val detector = HandGestureDetector()
    private val rejectionLog = HandGestureRejectionLog()
    private val motionGatePolicy = HandMotionGatePolicy()

    private data class PoseSample(
        val signature: List<Float>,
        val orientation: Pair<Float, Float>?,
        val timestampMs: Long
    )

    /** Headless mode only; touched on the session's camera thread after [startHeadless] resets it. */
    private val blackFrameDetector = BlackFrameDetector()
    private val signatureLock = Any()
    private val recentPoseSamples = ArrayDeque<PoseSample>(SIGNATURE_BUFFER_SIZE)

    // CameraX preview-mode resources
    private var analyzerExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null

    // Direct Camera2 headless-mode resources (zero CameraX/SurfaceView overhead)
    private var headlessThread: HandlerThread? = null
    private var headlessHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var sensorOrientation: Int = 270
    private var lastGateEvalMs: Long = 0L
    private var nextGateDelayMs: Long = HandMotionGatePolicy.AE_WARMUP_DELAY_MS
    private var lastThermalCheckMs: Long = 0L
    private var cachedThermalTier: HandThermalTier = HandThermalTier.NORMAL

    @Volatile
    private var recognizer: GestureRecognizer? = null

    /**
     * Per-session reusable frame buffers owned strictly by that session's single worker thread.
     * Isolating buffers per session prevents main-thread or cross-session Bitmap.recycle() races
     * that would otherwise SIGSEGV inside libhwui.
     */
    private class FrameBuffers {
        var pixels: IntArray? = null
        var srcBitmap: Bitmap? = null
        var workBitmap: Bitmap? = null
        var workCanvas: Canvas? = null
        val matrix: Matrix = Matrix()
        val lumaGrid: IntArray = IntArray(HandMotionGatePolicy.GRID_CELLS)

        fun recycleOnOwnerThread() {
            pixels = null
            val src = srcBitmap
            srcBitmap = null
            if (src != null && !src.isRecycled) {
                try {
                    src.recycle()
                } catch (_: Throwable) {
                }
            }
            val work = workBitmap
            workBitmap = null
            workCanvas = null
            if (work != null && !work.isRecycled) {
                try {
                    work.recycle()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private var activeSessionBuffers: FrameBuffers? = null

    @Volatile
    private var sessionSeq: Long = 0L
    private var lastVideoTimestampMs = 0L

    @Volatile
    private var isStarted = false

    @Volatile
    private var lowMemoryMode = false

    @Volatile
    private var lastFrameProcessedMs = 0L

    @Volatile
    private var lastHandSeenMs = 0L

    @Volatile
    private var lastStatusEmitMs = 0L

    @Volatile
    private var lastTriggered: HandGestureTrigger? = null

    @Volatile
    private var currentSensitivity: HandGestureSensitivity = HandGestureSensitivity.BALANCED

    @Volatile
    private var currentEnabledBuiltIns: Set<HandGesture> = HandGesture.entries.toSet()

    @Volatile
    private var currentCustomPoses: List<CustomHandPose> = emptyList()

    @Volatile
    private var calibrationMode: Boolean = false

    @Volatile
    private var currentContinuousVolumeHold: Boolean = false

    @Volatile
    private var currentContinuousVolumeBuiltIns: Set<HandGesture> = emptySet()

    fun setLowMemoryMode(enabled: Boolean) {
        lowMemoryMode = enabled
    }

    fun isRunning(): Boolean = isStarted

    fun updateConfig(
        sensitivity: HandGestureSensitivity,
        enabledBuiltIns: Set<HandGesture>,
        customPoses: List<CustomHandPose>,
        allowDisabledInCalibration: Boolean = calibrationMode,
        continuousVolumeHold: Boolean = currentContinuousVolumeHold,
        continuousVolumeBuiltIns: Set<HandGesture> = currentContinuousVolumeBuiltIns
    ) {
        currentSensitivity = sensitivity
        currentEnabledBuiltIns = enabledBuiltIns
        currentCustomPoses = customPoses
        calibrationMode = allowDisabledInCalibration
        currentContinuousVolumeHold = continuousVolumeHold
        currentContinuousVolumeBuiltIns = continuousVolumeBuiltIns
    }

    private fun isContinuousVolumeTrigger(trigger: HandGestureTrigger): Boolean {
        if (calibrationMode || !currentContinuousVolumeHold) return false
        return when (trigger) {
            is HandGestureTrigger.Custom ->
                trigger.pose.action == SwitchAction.VOLUME_UP || trigger.pose.action == SwitchAction.VOLUME_DOWN
            is HandGestureTrigger.BuiltIn ->
                trigger.gesture in currentContinuousVolumeBuiltIns
        }
    }

    /** Clears buffered calibration samples so a fresh countdown captures only post-tap frames. */
    fun clearPoseCaptureBuffer() {
        synchronized(signatureLock) {
            recentPoseSamples.clear()
        }
    }

    /**
     * Validates and averages recent 3D hand samples (signature + orientation) for saving as a
     * [CustomHandPose], rejecting moving hands or poses too similar to an existing saved pose.
     */
    fun captureCurrentPose(existingPoses: List<CustomHandPose> = emptyList()): CustomPoseCaptureResult {
        val nowMs = SystemClock.elapsedRealtime()
        val fresh = synchronized(signatureLock) {
            recentPoseSamples.filter { (nowMs - it.timestampMs) in 0L..CAPTURE_FRESHNESS_MS }
        }
        if (fresh.size < MIN_CAPTURE_FRAMES) {
            return CustomPoseCaptureResult.NotEnoughFrames
        }
        val avgSig = HandGestureDetector.averageSignatures(fresh.map { it.signature })
            ?: return CustomPoseCaptureResult.NotEnoughFrames
        val avgOrient = HandGestureDetector.averageOrientations(fresh.mapNotNull { it.orientation })

        val sigSteady = fresh.all {
            HandGestureDetector.signatureMae(it.signature, avgSig) <= MAX_CAPTURE_FRAME_MAE
        }
        val orientSteady = avgOrient == null || fresh.mapNotNull { it.orientation }.all {
            HandGestureDetector.orientationCosine(it, avgOrient) >= MIN_CAPTURE_ORIENTATION_COS
        }
        if (!sigSteady || !orientSteady) {
            return CustomPoseCaptureResult.UnsteadyHand
        }

        for (existing in existingPoses) {
            val mae = HandGestureDetector.signatureMae(avgSig, existing.signature)
            val maxDiff = HandGestureDetector.signatureMaxDiff(avgSig, existing.signature)
            val orientationOverlaps = if (existing.orientationDx != null && existing.orientationDy != null && avgOrient != null) {
                HandGestureDetector.orientationCosine(
                    avgOrient,
                    existing.orientationDx to existing.orientationDy
                ) >= HandGestureDetector.CUSTOM_POSE_MIN_ORIENTATION_COS
            } else {
                true
            }
            if (mae <= DUPLICATE_POSE_MAE &&
                maxDiff <= HandGestureDetector.CUSTOM_POSE_MAX_FEATURE_DIFF &&
                orientationOverlaps
            ) {
                return CustomPoseCaptureResult.TooSimilarToExisting(existing.name)
            }
        }

        return CustomPoseCaptureResult.Success(
            CapturedCustomPose(
                signature = avgSig,
                orientationDx = avgOrient?.first,
                orientationDy = avgOrient?.second
            )
        )
    }

    /** Returns a recent averaged 3D hand signature if a steady hand is currently visible. */
    fun captureCurrentPoseSignature(): List<Float>? =
        (captureCurrentPose() as? CustomPoseCaptureResult.Success)?.pose?.signature

    /**
     * Starts ultra-lightweight direct Camera2 headless tracking (no CameraX overhead) for
     * background or on-demand 8-second hand gesture bursts.
     */
    @SuppressLint("MissingPermission")
    fun startHeadless(
        sensitivity: HandGestureSensitivity = currentSensitivity,
        enabledBuiltIns: Set<HandGesture> = currentEnabledBuiltIns,
        customPoses: List<CustomHandPose> = currentCustomPoses,
        continuousVolumeHold: Boolean = currentContinuousVolumeHold,
        continuousVolumeBuiltIns: Set<HandGesture> = currentContinuousVolumeBuiltIns
    ): Boolean {
        currentSensitivity = sensitivity
        currentEnabledBuiltIns = enabledBuiltIns
        currentCustomPoses = customPoses
        currentContinuousVolumeHold = continuousVolumeHold
        currentContinuousVolumeBuiltIns = continuousVolumeBuiltIns
        calibrationMode = false
        if (isStarted) return true

        if (!hasCameraPermission(context)) {
            emitStatus(
                HandGestureStatus(
                    active = false,
                    hasPermission = false,
                    detail = "Camera permission required",
                    unavailableReason = "Grant Camera permission to use Hand-Gesture Control"
                )
            )
            return false
        }

        val cameraId = findFrontCameraId(context)
        if (cameraId == null) {
            emitStatus(
                HandGestureStatus(
                    active = false,
                    hasPermission = true,
                    detail = "No front camera found",
                    unavailableReason = "Front camera is not available on this phone"
                )
            )
            return false
        }

        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val chars = try {
            cm?.getCameraCharacteristics(cameraId)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed inspecting front camera characteristics", t)
            null
        }
        if (cm == null || chars == null) {
            emitStatus(
                HandGestureStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = "Could not open front camera"
                )
            )
            return false
        }

        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        val chosenSize = selectHeadlessYuvSize(chars)
        val fpsRange = selectLowPowerFpsRangeFromChars(chars)

        isStarted = true
        val mySessionId = ++sessionSeq
        val sessionBuffers = FrameBuffers()
        activeSessionBuffers = sessionBuffers
        detector.reset()
        motionGatePolicy.reset()
        blackFrameDetector.reset()
        synchronized(signatureLock) { recentPoseSamples.clear() }
        lastFrameProcessedMs = 0L
        lastHandSeenMs = 0L
        lastGateEvalMs = 0L
        nextGateDelayMs = HandMotionGatePolicy.AE_WARMUP_DELAY_MS
        lastStatusEmitMs = 0L
        lastVideoTimestampMs = 0L
        lastThermalCheckMs = 0L
        cachedThermalTier = HandThermalTier.NORMAL
        lastTriggered = null

        val thread = HandlerThread("CheroHandHeadless", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        val handler = Handler(thread.looper)
        headlessThread = thread
        headlessHandler = handler

        handler.post {
            if (!isStarted || sessionSeq != mySessionId) return@post
            val created = createRecognizer()
            if (created == null) {
                mainHandler.post {
                    if (sessionSeq == mySessionId) {
                        stopInternal(
                            HandGestureStatus(
                                active = false,
                                hasPermission = true,
                                detail = "Hand model unavailable",
                                unavailableReason = "Could not load offline MediaPipe gesture model"
                            )
                        )
                    }
                }
                return@post
            }
            if (!isStarted || sessionSeq != mySessionId) {
                closeRecognizerQuietly(created)
                return@post
            }
            recognizer = created

            val reader = ImageReader.newInstance(
                chosenSize.width,
                chosenSize.height,
                ImageFormat.YUV_420_888,
                2
            )
            reader.setOnImageAvailableListener({ r ->
                val img = try {
                    r.acquireLatestImage()
                } catch (_: Throwable) {
                    null
                } ?: return@setOnImageAvailableListener
                try {
                    if (isStarted && sessionSeq == mySessionId) {
                        val nowMs = SystemClock.elapsedRealtime()
                        if (lastGateEvalMs == 0L || (nowMs - lastGateEvalMs) >= nextGateDelayMs) {
                            lastGateEvalMs = nowMs
                            nextGateDelayMs = analyzeHeadlessYuvImage(img, sessionBuffers, nowMs)
                        }
                    }
                } finally {
                    try {
                        img.close()
                    } catch (_: Throwable) {
                    }
                }
            }, handler)
            imageReader = reader

            try {
                cm.openCamera(
                    cameraId,
                    object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            if (!isStarted || sessionSeq != mySessionId) {
                                camera.close()
                                return
                            }
                            cameraDevice = camera
                            createHeadlessSession(camera, reader, fpsRange, handler, mySessionId)
                        }

                        override fun onDisconnected(camera: CameraDevice) {
                            if (sessionSeq != mySessionId) return
                            mainHandler.post {
                                if (sessionSeq == mySessionId) {
                                    stopInternal(
                                        HandGestureStatus(
                                            active = false,
                                            hasPermission = true,
                                            detail = "Camera disconnected",
                                            unavailableReason = "Another app took the front camera"
                                        )
                                    )
                                }
                            }
                        }

                        override fun onError(camera: CameraDevice, error: Int) {
                            if (sessionSeq != mySessionId) return
                            mainHandler.post {
                                if (sessionSeq == mySessionId) {
                                    stopInternal(
                                        HandGestureStatus(
                                            active = false,
                                            hasPermission = true,
                                            detail = "Camera unavailable",
                                            unavailableReason = "Front camera busy or unavailable"
                                        )
                                    )
                                }
                            }
                        }
                    },
                    handler
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed opening direct Camera2 for headless hand gestures", t)
                mainHandler.post {
                    if (sessionSeq == mySessionId) {
                        stopInternal(
                            HandGestureStatus(
                                active = false,
                                hasPermission = hasCameraPermission(context),
                                detail = "Camera unavailable",
                                unavailableReason = "Could not open front camera"
                            )
                        )
                    }
                }
            }
        }
        return true
    }

    private fun createHeadlessSession(
        camera: CameraDevice,
        reader: ImageReader,
        fpsRange: Range<Int>?,
        handler: Handler,
        mySessionId: Long
    ) {
        try {
            val surface = reader.surface
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!isStarted || sessionSeq != mySessionId || cameraDevice !== camera) {
                            try {
                                session.close()
                            } catch (_: Throwable) {
                            }
                            return
                        }
                        captureSession = session
                        try {
                            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surface)
                                // Disable heavy preview ISP pipelines (MediaTek fdNodeImp face detection,
                                // denoise, sharpening, stabilization) to cut camerahalserver CPU & heat
                                setSafe(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                                setSafe(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF)
                                setSafe(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_OFF)
                                setSafe(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
                                setSafe(CaptureRequest.HOT_PIXEL_MODE, CaptureRequest.HOT_PIXEL_MODE_OFF)
                                setSafe(
                                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_OFF
                                )
                                setSafe(
                                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                                )
                                setSafe(
                                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
                                )
                                if (fpsRange != null) {
                                    setSafe(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                                }
                            }
                            // Keep a steady lowest-FPS repeating request so Android/MIUI's camera
                            // privacy indicator stays solid instead of blinking on single-shot gaps;
                            // CPU & heat are saved by disabled ISP stages + zero-ML luma motion gate.
                            session.setRepeatingRequest(req.build(), null, handler)
                            emitStatus(
                                HandGestureStatus(
                                    active = true,
                                    hasPermission = true,
                                    detail = "Hand gestures ready"
                                )
                            )
                        } catch (t: Throwable) {
                            Log.w(TAG, "Failed starting headless hand camera stream", t)
                            mainHandler.post {
                                if (sessionSeq == mySessionId) {
                                    stopInternal(
                                        HandGestureStatus(
                                            active = false,
                                            hasPermission = true,
                                            detail = "Camera unavailable",
                                            unavailableReason = "Front camera could not start"
                                        )
                                    )
                                }
                            }
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        mainHandler.post {
                            if (sessionSeq == mySessionId) {
                                stopInternal(
                                    HandGestureStatus(
                                        active = false,
                                        hasPermission = true,
                                        detail = "Camera session failed",
                                        unavailableReason = "Front camera could not start"
                                    )
                                )
                            }
                        }
                    }
                },
                handler
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed creating headless capture session", t)
            mainHandler.post {
                if (sessionSeq == mySessionId) {
                    stopInternal(
                        HandGestureStatus(
                            active = false,
                            hasPermission = true,
                            detail = "Camera unavailable",
                            unavailableReason = "Front camera could not start"
                        )
                    )
                }
            }
        }
    }

    /** Starts live mirrored CameraX preview + skeleton analysis for the Calibration sheet. */
    fun startWithPreview(
        lifecycleOwner: LifecycleOwner,
        previewSurfaceProvider: Preview.SurfaceProvider,
        sensitivity: HandGestureSensitivity = currentSensitivity,
        enabledBuiltIns: Set<HandGesture> = currentEnabledBuiltIns,
        customPoses: List<CustomHandPose> = currentCustomPoses
    ): Boolean {
        currentSensitivity = sensitivity
        currentEnabledBuiltIns = enabledBuiltIns
        currentCustomPoses = customPoses
        calibrationMode = true
        if (isStarted) return true

        if (!hasCameraPermission(context)) {
            emitStatus(
                HandGestureStatus(
                    active = false,
                    hasPermission = false,
                    detail = "Camera permission required",
                    unavailableReason = "Grant Camera permission to use Hand-Gesture Control"
                )
            )
            return false
        }

        if (!hasFrontCamera(context)) {
            emitStatus(
                HandGestureStatus(
                    active = false,
                    hasPermission = true,
                    detail = "No front camera found",
                    unavailableReason = "Front camera is not available on this phone"
                )
            )
            return false
        }

        isStarted = true
        val mySessionId = ++sessionSeq
        val sessionBuffers = FrameBuffers()
        activeSessionBuffers = sessionBuffers
        detector.reset()
        motionGatePolicy.reset()
        synchronized(signatureLock) { recentPoseSamples.clear() }
        lastFrameProcessedMs = 0L
        lastHandSeenMs = 0L
        lastGateEvalMs = 0L
        nextGateDelayMs = HandMotionGatePolicy.AE_WARMUP_DELAY_MS
        lastStatusEmitMs = 0L
        lastVideoTimestampMs = 0L
        lastThermalCheckMs = 0L
        cachedThermalTier = HandThermalTier.NORMAL
        lastTriggered = null

        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(
                {
                    try {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    } catch (_: Throwable) {
                    }
                    r.run()
                },
                "CheroHandPreview"
            ).apply { isDaemon = true }
        }
        analyzerExecutor = executor

        emitStatus(
            HandGestureStatus(
                active = false,
                hasPermission = true,
                detail = "Starting hand-gesture camera..."
            )
        )

        executor.execute {
            if (!isStarted || sessionSeq != mySessionId) return@execute
            val created = createRecognizer()
            if (created == null) {
                mainHandler.post {
                    if (sessionSeq == mySessionId) {
                        stopInternal(
                            HandGestureStatus(
                                active = false,
                                hasPermission = true,
                                detail = "Hand model unavailable",
                                unavailableReason = "Could not load offline MediaPipe gesture model"
                            )
                        )
                    }
                }
                return@execute
            }
            if (!isStarted || sessionSeq != mySessionId) {
                closeRecognizerQuietly(created)
                return@execute
            }
            recognizer = created

            mainHandler.post {
                if (!isStarted || sessionSeq != mySessionId) {
                    // Close on the owning worker executor if still open
                    if (!executor.isShutdown) {
                        try {
                            executor.execute { closeRecognizerQuietly(created) }
                        } catch (_: Throwable) {
                            closeRecognizerQuietly(created)
                        }
                    } else {
                        closeRecognizerQuietly(created)
                    }
                    return@post
                }
                bindCameraXPreview(lifecycleOwner, previewSurfaceProvider, executor, sessionBuffers, mySessionId)
            }
        }
        return true
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindCameraXPreview(
        lifecycleOwner: LifecycleOwner,
        previewSurfaceProvider: Preview.SurfaceProvider,
        executor: ExecutorService,
        sessionBuffers: FrameBuffers,
        mySessionId: Long
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                if (!isStarted || sessionSeq != mySessionId) return@addListener
                val provider = try {
                    future.get()
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed obtaining CameraX ProcessCameraProvider", t)
                    stopInternal(
                        HandGestureStatus(
                            active = false,
                            hasPermission = true,
                            detail = "Camera unavailable",
                            unavailableReason = "Could not open front camera"
                        )
                    )
                    return@addListener
                }
                cameraProvider = provider

                try {
                    provider.unbindAll()

                    val analysisRes = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(256, 192),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val analysisBuilder = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisRes)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)

                    val fpsRange = selectLowPowerFpsRange()
                    val analysisInterop = Camera2Interop.Extender(analysisBuilder)
                        .setCaptureRequestOption(
                            CaptureRequest.CONTROL_AF_MODE,
                            CaptureRequest.CONTROL_AF_MODE_OFF
                        )
                    if (fpsRange != null) {
                        analysisInterop.setCaptureRequestOption(
                            CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                            fpsRange
                        )
                    }

                    val analysis = analysisBuilder.build()
                    analysis.setAnalyzer(executor) { imageProxy ->
                        if (isStarted && sessionSeq == mySessionId) {
                            analyzePreviewFrame(imageProxy, sessionBuffers)
                        } else {
                            imageProxy.close()
                        }
                    }

                    val previewRes = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(480, 360),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                    val previewBuilder = Preview.Builder()
                        .setResolutionSelector(previewRes)
                    if (fpsRange != null) {
                        Camera2Interop.Extender(previewBuilder)
                            .setCaptureRequestOption(
                                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                fpsRange
                            )
                    }
                    val preview = previewBuilder.build().also {
                        it.setSurfaceProvider(previewSurfaceProvider)
                    }

                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        preview,
                        analysis
                    )

                    emitStatus(
                        HandGestureStatus(
                            active = true,
                            hasPermission = true,
                            detail = "Position hand in view"
                        )
                    )
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed binding CameraX preview for HandGestureTracker", t)
                    stopInternal(
                        HandGestureStatus(
                            active = false,
                            hasPermission = true,
                            detail = "Camera unavailable",
                            unavailableReason = "Front camera is busy or blocked by system policy"
                        )
                    )
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun selectHeadlessYuvSize(chars: CameraCharacteristics): Size {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        val preferred = sizes
            .filter { it.width >= 240 && it.height >= 180 }
            .minByOrNull { it.width * it.height }
        return preferred ?: sizes.minByOrNull { it.width * it.height } ?: Size(320, 240)
    }

    private fun selectLowPowerFpsRange(): Range<Int>? {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
            val frontId = findFrontCameraId(context) ?: return null
            selectLowPowerFpsRangeFromChars(cm.getCameraCharacteristics(frontId))
        } catch (_: Throwable) {
            null
        }
    }

    private fun selectLowPowerFpsRangeFromChars(chars: CameraCharacteristics): Range<Int>? {
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        return ranges.filter { it.upper in 10..20 }.minByOrNull { it.upper }
            ?: ranges.minByOrNull { it.upper }
    }

    private fun createRecognizer(): GestureRecognizer? {
        return try {
            val base = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET_PATH)
                .setDelegate(Delegate.CPU)
                .build()
            val options = GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.74f)
                .setMinHandPresenceConfidence(0.74f)
                .setMinTrackingConfidence(0.68f)
                .build()
            GestureRecognizer.createFromOptions(context, options)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed creating MediaPipe GestureRecognizer", t)
            null
        }
    }

    private fun currentFrameIntervalMs(nowMs: Long): Long {
        val inActiveGear = calibrationMode ||
            (lastHandSeenMs > 0L && (nowMs - lastHandSeenMs) <= ACTIVE_HOLD_AFTER_HAND_LOST_MS)
        return if (inActiveGear) {
            if (lowMemoryMode) ACTIVE_INTERVAL_BUDGET_MS else ACTIVE_INTERVAL_MS
        } else {
            if (lowMemoryMode) IDLE_INTERVAL_BUDGET_MS else IDLE_INTERVAL_MS
        }
    }

    private fun <T> CaptureRequest.Builder.setSafe(key: CaptureRequest.Key<T>, value: T) {
        try {
            set(key, value)
        } catch (_: Throwable) {
        }
    }

    private fun currentThermalTier(nowMs: Long): HandThermalTier {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return HandThermalTier.NORMAL
        if (nowMs - lastThermalCheckMs < 5_000L) return cachedThermalTier
        lastThermalCheckMs = nowMs
        cachedThermalTier = try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            when (pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) {
                PowerManager.THERMAL_STATUS_NONE -> HandThermalTier.NORMAL
                PowerManager.THERMAL_STATUS_LIGHT -> HandThermalTier.LIGHT
                PowerManager.THERMAL_STATUS_MODERATE -> HandThermalTier.MODERATE
                else -> HandThermalTier.SEVERE
            }
        } catch (_: Throwable) {
            HandThermalTier.NORMAL
        }
        return cachedThermalTier
    }

    private fun extractLumaGrid(image: Image, outGrid: IntArray): Boolean {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0 || image.planes.isEmpty() || outGrid.size < HandMotionGatePolicy.GRID_CELLS) {
            return false
        }
        val yPlane = image.planes[0]
        val yBuf = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val cap = yBuf.capacity()
        val gw = HandMotionGatePolicy.GRID_W
        val gh = HandMotionGatePolicy.GRID_H

        var idx = 0
        for (gy in 0 until gh) {
            val srcY = ((gy * 2 + 1) * h) / (gh * 2)
            val rowBase = srcY * rowStride
            for (gx in 0 until gw) {
                val srcX = ((gx * 2 + 1) * w) / (gw * 2)
                val off = rowBase + srcX * pixelStride
                outGrid[idx++] = if (off in 0 until cap) (yBuf.get(off).toInt() and 0xFF) else 0
            }
        }
        return true
    }

    private fun analyzeHeadlessYuvImage(image: Image, buffers: FrameBuffers, nowMs: Long): Long {
        val rec = recognizer
        if (!isStarted || rec == null) {
            return HandMotionGatePolicy.IDLE_DELAY_BUDGET_MS
        }

        val thermalTier = currentThermalTier(nowMs)
        val hasGrid = extractLumaGrid(image, buffers.lumaGrid)
        if (hasGrid && blackFrameDetector.onFrame(buffers.lumaGrid, nowMs) && isStarted) {
            // Camera opened but sees nothing: Quick Settings camera access off, lens covered, or pitch dark
            emitStatus(
                HandGestureStatus(
                    active = true,
                    hasPermission = true,
                    detail = "Camera picture is black",
                    unavailableReason = "Camera picture is black. Uncover the front camera, add light, " +
                        "or turn on camera access in Quick Settings"
                )
            )
        }
        val gate = if (hasGrid) {
            motionGatePolicy.evaluateFrame(
                lumaGrid = buffers.lumaGrid,
                nowMs = nowMs,
                lowMemoryMode = lowMemoryMode,
                thermalTier = thermalTier
            )
        } else {
            null
        }

        if (gate != null && !gate.shouldRunMl) {
            return gate.nextCaptureDelayMs
        }

        lastFrameProcessedMs = nowMs
        try {
            val rotationDeg = computeFrontCameraRotationDegrees()
            val prepared = prepareUprightBitmapFromYuv(image, rotationDeg, buffers)
            if (prepared != null) {
                runMediaPipeInference(rec, prepared, nowMs)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Headless YUV frame error in HandGestureTracker", t)
        }
        rejectionLog.recordFrameTime(SystemClock.elapsedRealtime() - nowMs)

        // If a hand appeared on a slow safety-heartbeat frame, immediately switch to fast active gear
        if (lastHandSeenMs == nowMs && thermalTier != HandThermalTier.SEVERE) {
            return when (thermalTier) {
                HandThermalTier.NORMAL -> if (lowMemoryMode) {
                    HandMotionGatePolicy.ACTIVE_DELAY_BUDGET_MS
                } else {
                    HandMotionGatePolicy.ACTIVE_DELAY_NORMAL_MS
                }
                HandThermalTier.LIGHT -> HandMotionGatePolicy.ACTIVE_DELAY_LIGHT_MS
                HandThermalTier.MODERATE -> HandMotionGatePolicy.ACTIVE_DELAY_MODERATE_MS
                HandThermalTier.SEVERE -> HandMotionGatePolicy.SEVERE_THERMAL_DELAY_MS
            }
        }
        return gate?.nextCaptureDelayMs ?: currentFrameIntervalMs(nowMs)
    }

    private fun analyzePreviewFrame(imageProxy: ImageProxy, buffers: FrameBuffers) {
        val nowMs = SystemClock.elapsedRealtime()
        val rec = recognizer
        if (!isStarted || rec == null || (nowMs - lastFrameProcessedMs) < currentFrameIntervalMs(nowMs)) {
            imageProxy.close()
            return
        }
        lastFrameProcessedMs = nowMs

        try {
            val prepared = prepareUprightBitmapFromRgba(imageProxy, mirrorX = true, buffers = buffers) ?: return
            runMediaPipeInference(rec, prepared, nowMs)
        } catch (t: Throwable) {
            Log.w(TAG, "Preview frame error in HandGestureTracker", t)
        } finally {
            imageProxy.close()
        }
    }

    private fun runMediaPipeInference(rec: GestureRecognizer, prepared: Bitmap, nowMs: Long) {
        val frameW = prepared.width
        val frameH = prepared.height
        val videoTsMs = if (nowMs > lastVideoTimestampMs) nowMs else lastVideoTimestampMs + 1L
        lastVideoTimestampMs = videoTsMs

        val mpImage = BitmapImageBuilder(prepared).build()
        val result = rec.recognizeForVideo(mpImage, videoTsMs)

        val firstHandImage = result.landmarks().firstOrNull()
        if (firstHandImage.isNullOrEmpty() || firstHandImage.size < HandGestureDetector.LANDMARK_COUNT) {
            synchronized(signatureLock) { recentPoseSamples.clear() }
            rejectionLog.recordNoHand()
            val decision = detector.onNoHand(nowMs)
            if (calibrationMode && nowMs - lastStatusEmitMs >= 180L) {
                lastStatusEmitMs = nowMs
                emitStatus(
                    HandGestureStatus(
                        active = true,
                        hasPermission = true,
                        handDetected = false,
                        detail = if (decision.inCooldown) "Cooldown..." else "Position hand in view",
                        lastTriggered = lastTriggered,
                        frameWidth = frameW,
                        frameHeight = frameH,
                        canCaptureCustomPose = false
                    )
                )
            }
            return
        }

        lastHandSeenMs = nowMs
        motionGatePolicy.noteHandDetected(nowMs)
        val imagePoints = firstHandImage.map { lm ->
            HandLandmarkPoint(lm.x(), lm.y(), lm.z())
        }
        val worldPoints = result.worldLandmarks().firstOrNull()?.map { lm ->
            HandLandmarkPoint(lm.x(), lm.y(), lm.z())
        }.orEmpty()

        val topCategory = result.gestures().firstOrNull()?.firstOrNull()
        val neuralName = topCategory?.categoryName()?.takeUnless { it.equals("None", ignoreCase = true) }
        val neuralScore = topCategory?.score() ?: 0f
        val handednessScore = result.handednesses().firstOrNull()?.firstOrNull()?.score() ?: 0f

        val decision = detector.onLandmarks(
            sample = HandLandmarksSample(
                imageLandmarks = imagePoints,
                worldLandmarks = worldPoints,
                neuralGestureName = neuralName,
                neuralConfidence = neuralScore,
                handednessConfidence = handednessScore,
                timestampMs = nowMs
            ),
            sensitivity = currentSensitivity,
            enabledBuiltIns = currentEnabledBuiltIns,
            customPoses = currentCustomPoses,
            allowDisabledInCalibration = calibrationMode,
            isContinuousRepeatTrigger = ::isContinuousVolumeTrigger
        )

        val rejection = decision.rejection
        val countsAsTrigger = decision.triggered != null && !decision.isContinuousRepeat
        if (rejectionLog.record(rejection, countsAsTrigger, nowMs) && rejection != null) {
            Log.d(
                TAG,
                "Rejected ${rejection.name}" +
                    (decision.rejectionDetail?.let { " ($it)" } ?: "") +
                    (decision.detectedCandidate?.let { " while holding ${it.label}" } ?: "")
            )
        }

        if (calibrationMode) {
            decision.liveSignature?.let { sig ->
                synchronized(signatureLock) {
                    if (recentPoseSamples.size >= SIGNATURE_BUFFER_SIZE) {
                        recentPoseSamples.removeFirst()
                    }
                    recentPoseSamples.addLast(PoseSample(sig, decision.liveOrientation, nowMs))
                }
            }
        }
        val canCapture = calibrationMode && synchronized(signatureLock) { recentPoseSamples.size >= 2 }

        val triggered = decision.triggered
        if (triggered != null) {
            lastTriggered = triggered
            if (!decision.isContinuousRepeat) {
                Log.d(
                    TAG,
                    "Triggered ${triggered.label} (handedness=${"%.2f".format(handednessScore)}, neural=$neuralName/${"%.2f".format(neuralScore)})"
                )
            }
            val repeatCb = onContinuousGestureStep
            if (decision.isContinuousRepeat && repeatCb != null) {
                mainHandler.post { repeatCb(triggered) }
            } else {
                mainHandler.post { onGestureTriggered(triggered) }
            }
            if (calibrationMode) {
                lastStatusEmitMs = nowMs
                emitStatus(
                    HandGestureStatus(
                        active = true,
                        hasPermission = true,
                        handDetected = true,
                        detail = "${triggered.label} triggered",
                        activeCandidate = triggered,
                        lastTriggered = triggered,
                        holdProgress = 1f,
                        pinchRatio = decision.pinchRatio,
                        neuralLabel = neuralName,
                        neuralConfidence = neuralScore,
                        landmarks = imagePoints,
                        frameWidth = frameW,
                        frameHeight = frameH,
                        canCaptureCustomPose = canCapture
                    )
                )
            }
        } else if (calibrationMode && nowMs - lastStatusEmitMs >= 115L) {
            lastStatusEmitMs = nowMs
            val detailText = when {
                decision.inCooldown -> "Cooldown..."
                decision.isLatched && decision.detectedCandidate != null ->
                    "${decision.detectedCandidate.label} (lower hand to re-arm)"
                decision.detectedCandidate != null -> {
                    val pct = (neuralScore * 100f).toInt()
                    if (neuralName != null && pct >= 55) {
                        "Holding ${decision.detectedCandidate.label} ($pct%)"
                    } else {
                        "Holding ${decision.detectedCandidate.label}..."
                    }
                }
                decision.rejection != null -> decision.rejection.hint
                else -> "Hand tracked - show a gesture"
            }
            emitStatus(
                HandGestureStatus(
                    active = true,
                    hasPermission = true,
                    handDetected = true,
                    detail = detailText,
                    activeCandidate = decision.detectedCandidate,
                    lastTriggered = lastTriggered,
                    holdProgress = decision.holdProgress,
                    pinchRatio = decision.pinchRatio,
                    neuralLabel = neuralName,
                    neuralConfidence = neuralScore,
                    landmarks = imagePoints,
                    frameWidth = frameW,
                    frameHeight = frameH,
                    canCaptureCustomPose = canCapture
                )
            )
        }
    }

    /** Zero-allocation fast integer YUV_420_888 -> upright ARGB_8888 Bitmap conversion. */
    private fun prepareUprightBitmapFromYuv(image: Image, rotationDeg: Int, buffers: FrameBuffers): Bitmap? {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0 || image.planes.size < 3) return null

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride
        val yCap = yBuf.capacity()
        val uCap = uBuf.capacity()
        val vCap = vBuf.capacity()

        val total = w * h
        val pixels = buffers.pixels?.takeIf { it.size == total } ?: IntArray(total).also { buffers.pixels = it }

        var outIdx = 0
        for (row in 0 until h) {
            val yRowBase = row * yRowStride
            val uvRowBase = (row shr 1) * uvRowStride
            for (col in 0 until w) {
                val yIdx = yRowBase + col * yPixelStride
                val uvIdx = uvRowBase + (col shr 1) * uvPixelStride
                val yVal = if (yIdx in 0 until yCap) (yBuf.get(yIdx).toInt() and 0xFF) else 0
                val uVal = if (uvIdx in 0 until uCap) (uBuf.get(uvIdx).toInt() and 0xFF) - 128 else 0
                val vVal = if (uvIdx in 0 until vCap) (vBuf.get(uvIdx).toInt() and 0xFF) - 128 else 0

                val r = (yVal + ((1436 * vVal) shr 10)).coerceIn(0, 255)
                val g = (yVal - ((352 * uVal + 731 * vVal) shr 10)).coerceIn(0, 255)
                val b = (yVal + ((1815 * uVal) shr 10)).coerceIn(0, 255)
                pixels[outIdx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val srcBmp = buffers.srcBitmap?.takeIf { !it.isRecycled && it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                val old = buffers.srcBitmap
                buffers.srcBitmap = it
                if (old != null && !old.isRecycled) old.recycle()
            }
        srcBmp.setPixels(pixels, 0, w, 0, 0, w, h)

        return rotateBitmapIntoReused(srcBmp, rotationDeg, mirrorX = true, buffers = buffers)
    }

    private fun prepareUprightBitmapFromRgba(
        imageProxy: ImageProxy,
        mirrorX: Boolean,
        buffers: FrameBuffers
    ): Bitmap? {
        val srcW = imageProxy.width
        val srcH = imageProxy.height
        if (srcW <= 0 || srcH <= 0) return null

        val plane = imageProxy.planes.firstOrNull() ?: return null
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val buffer = plane.buffer
        buffer.rewind()

        val srcBmp = if (pixelStride == 4 && rowStride == srcW * 4) {
            val reused = buffers.srcBitmap?.takeIf { !it.isRecycled && it.width == srcW && it.height == srcH }
                ?: Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888).also {
                    val old = buffers.srcBitmap
                    buffers.srcBitmap = it
                    if (old != null && !old.isRecycled) old.recycle()
                }
            reused.copyPixelsFromBuffer(buffer)
            reused
        } else {
            val fallback = imageProxy.toBitmap()
            val reused = buffers.srcBitmap?.takeIf { !it.isRecycled && it.width == srcW && it.height == srcH }
                ?: Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888).also {
                    val old = buffers.srcBitmap
                    buffers.srcBitmap = it
                    if (old != null && !old.isRecycled) old.recycle()
                }
            Canvas(reused).drawBitmap(fallback, 0f, 0f, null)
            fallback.recycle()
            reused
        }

        val rotationDeg = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
        return rotateBitmapIntoReused(srcBmp, rotationDeg, mirrorX, buffers)
    }

    private fun rotateBitmapIntoReused(
        srcBmp: Bitmap,
        rotationDeg: Int,
        mirrorX: Boolean,
        buffers: FrameBuffers
    ): Bitmap {
        val normRot = ((rotationDeg % 360) + 360) % 360
        if (normRot == 0 && !mirrorX) return srcBmp

        val srcW = srcBmp.width
        val srcH = srcBmp.height
        val dstW = if (normRot == 90 || normRot == 270) srcH else srcW
        val dstH = if (normRot == 90 || normRot == 270) srcW else srcH
        val workBmp = buffers.workBitmap?.takeIf { !it.isRecycled && it.width == dstW && it.height == dstH }
            ?: Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888).also {
                val old = buffers.workBitmap
                buffers.workBitmap = it
                buffers.workCanvas = Canvas(it)
                if (old != null && !old.isRecycled) old.recycle()
            }
        val canvas = buffers.workCanvas ?: Canvas(workBmp).also { buffers.workCanvas = it }

        buffers.matrix.reset()
        buffers.matrix.postTranslate(-srcW * 0.5f, -srcH * 0.5f)
        if (normRot != 0) {
            buffers.matrix.postRotate(normRot.toFloat())
        }
        if (mirrorX) {
            buffers.matrix.postScale(-1f, 1f)
        }
        buffers.matrix.postTranslate(dstW * 0.5f, dstH * 0.5f)
        canvas.drawBitmap(srcBmp, buffers.matrix, null)
        return workBmp
    }

    private fun computeFrontCameraRotationDegrees(): Int {
        val displayRotation = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.rotation ?: Surface.ROTATION_0
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        } catch (_: Throwable) {
            Surface.ROTATION_0
        }
        val deviceDeg = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return (sensorOrientation + deviceDeg) % 360
    }

    fun stop() {
        stopInternal(
            HandGestureStatus(
                active = false,
                hasPermission = hasCameraPermission(context),
                detail = "Off"
            )
        )
    }

    private fun stopInternal(finalStatus: HandGestureStatus) {
        val hasResources = isStarted ||
            cameraProvider != null ||
            captureSession != null ||
            cameraDevice != null ||
            imageReader != null ||
            recognizer != null ||
            analyzerExecutor != null ||
            headlessHandler != null ||
            headlessThread != null ||
            activeSessionBuffers != null
        if (!hasResources) return

        rejectionLog.drain(System.currentTimeMillis())?.let { stats ->
            Log.d(TAG, "Session summary: ${stats.toLogLine()}")
            // The setup screen's live preview is practice, not real use, so only real sessions count
            if (!calibrationMode) CheroRepository.recordHandGestureSession(stats)
        }
        isStarted = false
        sessionSeq++

        // Release CameraX preview resources if active
        val provider = cameraProvider
        cameraProvider = null
        if (provider != null) {
            mainHandler.post {
                try {
                    provider.unbindAll()
                } catch (_: Throwable) {
                }
            }
        }

        // Release direct Camera2 headless resources if active. Stopping the frame listener is
        // cheap, but CameraDevice.close() blocks for ~250 ms while the camera HAL flushes, and
        // stop() is called from accessibility events on the main thread, so the closes run on
        // the session's own camera thread below (after any frame it is processing).
        val session = captureSession
        captureSession = null
        val device = cameraDevice
        cameraDevice = null
        val reader = imageReader
        imageReader = null
        try {
            reader?.setOnImageAvailableListener(null, null)
        } catch (_: Throwable) {
        }
        val closeCamera = {
            try {
                session?.close()
            } catch (_: Throwable) {
            }
            try {
                device?.close()
            } catch (_: Throwable) {
            }
            try {
                reader?.close()
            } catch (_: Throwable) {
            }
        }

        val rec = recognizer
        recognizer = null
        val buffersToFree = activeSessionBuffers
        activeSessionBuffers = null

        val exec = analyzerExecutor
        analyzerExecutor = null
        val hThread = headlessThread
        headlessThread = null
        val hHandler = headlessHandler
        headlessHandler = null

        if (exec != null) {
            // CameraX preview mode never opens the Camera2 objects above, so nothing to close here
            closeCamera()
            try {
                exec.execute {
                    closeRecognizerQuietly(rec)
                    buffersToFree?.recycleOnOwnerThread()
                }
            } catch (_: Throwable) {
                closeRecognizerQuietly(rec)
            }
            exec.shutdown()
        } else if (hHandler != null) {
            // Front of the queue: release the camera before any queued frame callbacks
            val posted = hHandler.postAtFrontOfQueue {
                closeCamera()
                closeRecognizerQuietly(rec)
                buffersToFree?.recycleOnOwnerThread()
                try {
                    hThread?.quitSafely()
                } catch (_: Throwable) {
                }
            }
            if (!posted) {
                closeCamera()
                closeRecognizerQuietly(rec)
                try {
                    hThread?.quitSafely()
                } catch (_: Throwable) {
                }
            }
        } else {
            closeCamera()
            closeRecognizerQuietly(rec)
            try {
                hThread?.quitSafely()
            } catch (_: Throwable) {
            }
        }

        synchronized(signatureLock) { recentPoseSamples.clear() }
        detector.reset()
        motionGatePolicy.reset()
        emitStatus(finalStatus)
    }

    private fun closeRecognizerQuietly(rec: GestureRecognizer?) {
        try {
            rec?.close()
        } catch (_: Throwable) {
        }
    }

    private fun emitStatus(status: HandGestureStatus) {
        mainHandler.post { onStatusChanged(status) }
    }
}
