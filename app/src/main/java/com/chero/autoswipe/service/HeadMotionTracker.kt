package com.chero.autoswipe.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.chero.autoswipe.data.HeadGesture
import com.chero.autoswipe.data.HeadMotionSensitivity
import com.chero.autoswipe.engine.HeadMotionDetector
import com.chero.autoswipe.engine.HeadPoseSample
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean

data class HeadMotionStatus(
    val active: Boolean = false,
    val hasPermission: Boolean = false,
    val faceDetected: Boolean = false,
    val baselineReady: Boolean = false,
    val detail: String = "Off",
    val deltaYawDeg: Float = 0f,
    val deltaPitchDeg: Float = 0f,
    val activeCandidate: HeadGesture? = null,
    val holdProgress: Float = 0f,
    val lastGesture: HeadGesture? = null,
    val unavailableReason: String? = null
)

/**
 * On-device front-camera head-pose tracker powered by Camera2 + bundled ML Kit Face Detection.
 *
 * - Runs 100% offline on the device. Never records, saves, previews, or uploads images.
 * - Throttled to ~9 fps on a small YUV stream and closed immediately on screen off, leaving
 *   target apps, or disable so battery and memory impact remain low.
 */
class HeadMotionTracker(
    private val context: Context,
    private val onGestureDetected: (HeadGesture) -> Unit,
    private val onStatusChanged: (HeadMotionStatus) -> Unit = {}
) {

    companion object {
        private const val TAG = "CheroHeadMotion"
        private const val ACTIVE_FRAME_INTERVAL_MS = 135L
        private const val IDLE_FRAME_INTERVAL_MS = 280L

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
                    val chars = cm.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val detector = HeadMotionDetector()
    private val frameInFlight = AtomicBoolean(false)

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var faceDetector: FaceDetector? = null

    @Volatile
    private var isStarted = false

    @Volatile
    private var sensorOrientation = 270

    @Volatile
    private var lastFrameProcessedMs = 0L

    @Volatile
    private var lastFaceSeenMs = 0L

    @Volatile
    private var lastStatusEmitMs = 0L

    @Volatile
    private var lastGesture: HeadGesture? = null

    @Volatile
    private var currentSensitivity: HeadMotionSensitivity = HeadMotionSensitivity.BALANCED

    @Volatile
    private var currentEnabledGestures: Set<HeadGesture> = HeadGesture.entries.toSet()

    fun updateConfig(
        sensitivity: HeadMotionSensitivity,
        enabledGestures: Set<HeadGesture>
    ) {
        currentSensitivity = sensitivity
        currentEnabledGestures = enabledGestures
    }

    fun recenter() {
        workerHandler?.post { detector.recenter() } ?: detector.recenter()
    }

    @SuppressLint("MissingPermission")
    fun start(
        sensitivity: HeadMotionSensitivity = currentSensitivity,
        enabledGestures: Set<HeadGesture> = currentEnabledGestures
    ): Boolean {
        currentSensitivity = sensitivity
        currentEnabledGestures = enabledGestures
        if (isStarted) return true

        val hasPerm = hasCameraPermission(context)
        if (!hasPerm) {
            emitStatus(
                HeadMotionStatus(
                    active = false,
                    hasPermission = false,
                    detail = "Camera permission required",
                    unavailableReason = "Grant Camera permission to use Head-Motion Control"
                )
            )
            return false
        }

        val cameraId = findFrontCameraId(context)
        if (cameraId == null) {
            emitStatus(
                HeadMotionStatus(
                    active = false,
                    hasPermission = true,
                    detail = "No front camera found",
                    unavailableReason = "Front camera is not available on this device"
                )
            )
            return false
        }

        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        val chars = try {
            cm.getCameraCharacteristics(cameraId)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed reading front camera characteristics", t)
            emitStatus(
                HeadMotionStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = "Could not inspect front camera"
                )
            )
            return false
        }

        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        val chosenSize = selectFaceYuvSize(chars)
        val fpsRange = selectLowPowerFpsRange(chars)
        Log.d(TAG, "Starting HeadMotionTracker id=$cameraId orient=$sensorOrientation size=${chosenSize.width}x${chosenSize.height}")

        detector.reset()
        lastFrameProcessedMs = 0L
        lastStatusEmitMs = 0L
        lastGesture = null
        frameInFlight.set(false)
        isStarted = true

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()
        faceDetector = FaceDetection.getClient(options)

        val thread = HandlerThread("CheroHeadMotion", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        val handler = Handler(thread.looper)
        workerThread = thread
        workerHandler = handler

        val reader = ImageReader.newInstance(
            chosenSize.width,
            chosenSize.height,
            ImageFormat.YUV_420_888,
            3
        )
        reader.setOnImageAvailableListener({ r ->
            val img = try {
                r.acquireLatestImage()
            } catch (_: Throwable) {
                null
            } ?: return@setOnImageAvailableListener

            val nowMs = SystemClock.elapsedRealtime()
            val intervalMs = if (lastFaceSeenMs > 0L && (nowMs - lastFaceSeenMs) <= 1_500L) {
                ACTIVE_FRAME_INTERVAL_MS
            } else {
                IDLE_FRAME_INTERVAL_MS
            }
            if (!isStarted ||
                nowMs - lastFrameProcessedMs < intervalMs ||
                !frameInFlight.compareAndSet(false, true)
            ) {
                closeImageQuietly(img)
                return@setOnImageAvailableListener
            }

            lastFrameProcessedMs = nowMs
            processImageAsync(img, nowMs)
        }, handler)
        imageReader = reader

        emitStatus(
            HeadMotionStatus(
                active = false,
                hasPermission = true,
                detail = "Starting front camera..."
            )
        )

        try {
            cm.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!isStarted) {
                            camera.close()
                            return
                        }
                        cameraDevice = camera
                        createCaptureSession(camera, reader, fpsRange, handler)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        Log.w(TAG, "Front camera disconnected")
                        stopInternal(
                            HeadMotionStatus(
                                active = false,
                                hasPermission = true,
                                detail = "Camera disconnected",
                                unavailableReason = "Another app took the front camera"
                            )
                        )
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        Log.w(TAG, "Front camera error: $error")
                        val reason = when (error) {
                            ERROR_CAMERA_IN_USE, ERROR_MAX_CAMERAS_IN_USE -> "Front camera is busy in another app"
                            ERROR_CAMERA_DISABLED -> "Camera access blocked in background by system policy"
                            else -> "Front camera stopped (code $error)"
                        }
                        stopInternal(
                            HeadMotionStatus(
                                active = false,
                                hasPermission = true,
                                detail = "Camera unavailable",
                                unavailableReason = reason
                            )
                        )
                    }
                },
                handler
            )
            return true
        } catch (se: SecurityException) {
            Log.w(TAG, "Camera permission denied", se)
            stopInternal(
                HeadMotionStatus(
                    active = false,
                    hasPermission = false,
                    detail = "Camera permission required",
                    unavailableReason = "Grant Camera permission to use Head-Motion Control"
                )
            )
            return false
        } catch (cae: CameraAccessException) {
            Log.w(TAG, "CameraAccessException opening front camera: ${cae.reason}", cae)
            val reason = when (cae.reason) {
                CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE ->
                    "Front camera is in use by another app"
                CameraAccessException.CAMERA_DISABLED ->
                    "Camera blocked by system privacy policy"
                else -> "Could not open front camera"
            }
            stopInternal(
                HeadMotionStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = reason
                )
            )
            return false
        } catch (t: Throwable) {
            Log.w(TAG, "Unexpected error starting head-motion camera", t)
            stopInternal(
                HeadMotionStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = "Could not start front camera"
                )
            )
            return false
        }
    }

    fun stop() {
        stopInternal(
            HeadMotionStatus(
                active = false,
                hasPermission = hasCameraPermission(context),
                detail = "Off"
            )
        )
    }

    private fun createCaptureSession(
        camera: CameraDevice,
        reader: ImageReader,
        fpsRange: Range<Int>?,
        handler: Handler
    ) {
        try {
            val surface = reader.surface
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!isStarted || cameraDevice !== camera) {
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
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                                if (fpsRange != null) {
                                    set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                                }
                            }
                            session.setRepeatingRequest(req.build(), null, handler)
                            emitStatus(
                                HeadMotionStatus(
                                    active = true,
                                    hasPermission = true,
                                    detail = "Calibrating neutral pose..."
                                )
                            )
                        } catch (t: Throwable) {
                            Log.w(TAG, "Failed starting repeating request for head motion", t)
                            stopInternal(
                                HeadMotionStatus(
                                    active = false,
                                    hasPermission = true,
                                    detail = "Camera unavailable",
                                    unavailableReason = "Could not stream front camera frames"
                                )
                            )
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        stopInternal(
                            HeadMotionStatus(
                                active = false,
                                hasPermission = true,
                                detail = "Camera unavailable",
                                unavailableReason = "Front camera session failed"
                            )
                        )
                    }
                },
                handler
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed creating capture session", t)
            stopInternal(
                HeadMotionStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = "Front camera session error"
                )
            )
        }
    }

    private fun processImageAsync(image: android.media.Image, nowMs: Long) {
        val mlDetector = faceDetector
        if (mlDetector == null || !isStarted) {
            closeImageQuietly(image)
            frameInFlight.set(false)
            return
        }

        val rotationDeg = computeFrontCameraRotationDegrees()
        val inputImage = try {
            InputImage.fromMediaImage(image, rotationDeg)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed creating InputImage for head motion", t)
            closeImageQuietly(image)
            frameInFlight.set(false)
            return
        }

        mlDetector.process(inputImage)
            .addOnSuccessListener { faces ->
                if (!isStarted) return@addOnSuccessListener
                val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                if (primaryFace == null) {
                    val decision = detector.onNoFace(nowMs)
                    if (nowMs - lastStatusEmitMs >= 200L) {
                        lastStatusEmitMs = nowMs
                        emitStatus(
                            HeadMotionStatus(
                                active = true,
                                hasPermission = true,
                                faceDetected = false,
                                baselineReady = decision.baselineReady,
                                detail = "Position face in view",
                                lastGesture = lastGesture
                            )
                        )
                    }
                    return@addOnSuccessListener
                }

                // On a front camera, raw image is un-mirrored, so turning toward viewer's right
                // yields negative ML Kit headEulerAngleY; negate so positive = viewer's right.
                lastFaceSeenMs = nowMs
                val yawRightPositive = -primaryFace.headEulerAngleY
                val pitchUpPositive = primaryFace.headEulerAngleX

                val decision = detector.onPose(
                    sample = HeadPoseSample(
                        yawRightPositiveDeg = yawRightPositive,
                        pitchUpPositiveDeg = pitchUpPositive,
                        timestampMs = nowMs
                    ),
                    sensitivity = currentSensitivity,
                    enabledGestures = currentEnabledGestures
                )

                val triggered = decision.triggeredGesture
                if (triggered != null) {
                    lastGesture = triggered
                    mainHandler.post { onGestureDetected(triggered) }
                    lastStatusEmitMs = nowMs
                    emitStatus(
                        HeadMotionStatus(
                            active = true,
                            hasPermission = true,
                            faceDetected = true,
                            baselineReady = true,
                            detail = "${triggered.label} triggered",
                            deltaYawDeg = decision.deltaYawDeg,
                            deltaPitchDeg = decision.deltaPitchDeg,
                            activeCandidate = triggered,
                            holdProgress = 1f,
                            lastGesture = triggered
                        )
                    )
                } else if (nowMs - lastStatusEmitMs >= 110L) {
                    lastStatusEmitMs = nowMs
                    val detailText = when {
                        !decision.baselineReady -> "Hold still - calibrating neutral pose..."
                        decision.isLatchedWaitingReturn -> "Return head to center to re-arm"
                        decision.inCooldown -> "Cooldown..."
                        decision.activeCandidate != null -> "Holding ${decision.activeCandidate.label}..."
                        else -> "Face tracked - ready"
                    }
                    emitStatus(
                        HeadMotionStatus(
                            active = true,
                            hasPermission = true,
                            faceDetected = true,
                            baselineReady = decision.baselineReady,
                            detail = detailText,
                            deltaYawDeg = decision.deltaYawDeg,
                            deltaPitchDeg = decision.deltaPitchDeg,
                            activeCandidate = decision.activeCandidate,
                            holdProgress = decision.holdProgress,
                            lastGesture = lastGesture
                        )
                    )
                }
            }
            .addOnFailureListener { t ->
                Log.w(TAG, "ML Kit face detection failed on frame", t)
            }
            .addOnCompleteListener {
                closeImageQuietly(image)
                frameInFlight.set(false)
            }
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

    private fun selectFaceYuvSize(chars: CameraCharacteristics): Size {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        // ML Kit Face Detection works best at >= 320x240 while keeping CPU/RAM minimal
        val preferred = sizes
            .filter { it.width >= 320 && it.height >= 240 }
            .minByOrNull { it.width * it.height }
        return preferred ?: sizes.minByOrNull { it.width * it.height } ?: Size(320, 240)
    }

    private fun selectLowPowerFpsRange(chars: CameraCharacteristics): Range<Int>? {
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        return ranges
            .filter { it.upper in 10..24 }
            .minByOrNull { it.upper }
            ?: ranges.minByOrNull { it.upper }
    }

    private fun stopInternal(finalStatus: HeadMotionStatus) {
        isStarted = false
        try {
            captureSession?.close()
        } catch (_: Throwable) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Throwable) {
        }
        cameraDevice = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Throwable) {
        }
        imageReader = null

        try {
            faceDetector?.close()
        } catch (_: Throwable) {
        }
        faceDetector = null

        try {
            workerThread?.quitSafely()
        } catch (_: Throwable) {
        }
        workerThread = null
        workerHandler = null
        frameInFlight.set(false)
        detector.reset()

        emitStatus(finalStatus)
    }

    private fun closeImageQuietly(image: android.media.Image) {
        try {
            image.close()
        } catch (_: Throwable) {
        }
    }

    private fun emitStatus(status: HeadMotionStatus) {
        mainHandler.post { onStatusChanged(status) }
    }
}
