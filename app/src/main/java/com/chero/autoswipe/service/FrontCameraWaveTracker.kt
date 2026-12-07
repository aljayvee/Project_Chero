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
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.core.content.ContextCompat
import com.chero.autoswipe.engine.CameraDirectionalWaveDetector
import com.chero.autoswipe.engine.CameraWaveDirection
import com.chero.autoswipe.engine.FrontCameraOrientationMapper

data class CameraWaveStatus(
    val active: Boolean = false,
    val hasPermission: Boolean = false,
    val detail: String = "Off",
    val motionCoverage: Float = 0f,
    val lastDirection: CameraWaveDirection = CameraWaveDirection.NONE,
    val unavailableReason: String? = null
)

/**
 * Lightweight Camera2 front-camera motion tracker for true physical Wave Up / Wave Down gestures.
 *
 * - Runs 100% on-device on tiny 24x32 grayscale samples extracted directly from the Y plane.
 * - Never writes, saves, or previews images.
 * - Throttled to ~14 fps and released immediately on screen off, leaving target app, or disable.
 */
class FrontCameraWaveTracker(
    private val context: Context,
    private val onWaveUp: () -> Unit,
    private val onWaveDown: () -> Unit,
    private val onStatusChanged: (CameraWaveStatus) -> Unit = {}
) {

    companion object {
        private const val TAG = "CheroCamWave"
        private const val MIN_FRAME_INTERVAL_MS = 68L

        fun hasFrontCamera(context: Context): Boolean {
            return findFrontCameraId(context) != null
        }

        fun hasCameraPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        }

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
    private val detector = CameraDirectionalWaveDetector()
    private val lumaBuffer = IntArray(detector.width * detector.height)

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null

    @Volatile
    private var isStarted = false

    @Volatile
    private var sensorOrientation = 270

    @Volatile
    private var lastFrameProcessedMs = 0L

    @Volatile
    private var lastStatusEmitMs = 0L

    @Volatile
    private var lastDirection = CameraWaveDirection.NONE

    fun setTremorSafe(enabled: Boolean) {
        detector.setTremorSafe(enabled)
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isStarted) return true

        val hasPerm = hasCameraPermission(context)
        if (!hasPerm) {
            emitStatus(
                CameraWaveStatus(
                    active = false,
                    hasPermission = false,
                    detail = "Camera permission required",
                    unavailableReason = "Grant Camera permission to detect Wave Up and Wave Down"
                )
            )
            return false
        }

        val cameraId = findFrontCameraId(context)
        if (cameraId == null) {
            emitStatus(
                CameraWaveStatus(
                    active = false,
                    hasPermission = true,
                    detail = "No front camera found",
                    unavailableReason = "Front camera is not available on this phone"
                )
            )
            return false
        }

        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        val chars = try {
            cm.getCameraCharacteristics(cameraId)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed reading camera characteristics", t)
            emitStatus(
                CameraWaveStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = "Could not inspect front camera"
                )
            )
            return false
        }

        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        val chosenSize = selectSmallestYuvSize(chars)
        val fpsRange = selectLowPowerFpsRange(chars)
        Log.d(TAG, "Opening front camera id=$cameraId orient=$sensorOrientation size=${chosenSize.width}x${chosenSize.height} fps=$fpsRange")

        detector.reset()
        lastFrameProcessedMs = 0L
        lastStatusEmitMs = 0L
        lastDirection = CameraWaveDirection.NONE
        isStarted = true

        val thread = HandlerThread("CheroCameraWave").apply { start() }
        val handler = Handler(thread.looper)
        workerThread = thread
        workerHandler = handler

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
                if (isStarted) {
                    processImage(img)
                }
            } finally {
                try {
                    img.close()
                } catch (_: Throwable) {
                }
            }
        }, handler)
        imageReader = reader

        emitStatus(
            CameraWaveStatus(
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
                            CameraWaveStatus(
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
                            CameraWaveStatus(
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
                CameraWaveStatus(
                    active = false,
                    hasPermission = false,
                    detail = "Camera permission required",
                    unavailableReason = "Grant Camera permission to detect Wave Up and Wave Down"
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
                CameraWaveStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = reason
                )
            )
            return false
        } catch (t: Throwable) {
            Log.w(TAG, "Unexpected error opening front camera", t)
            stopInternal(
                CameraWaveStatus(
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
            CameraWaveStatus(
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
                                CameraWaveStatus(
                                    active = true,
                                    hasPermission = true,
                                    detail = "Watching Wave Up & Wave Down"
                                )
                            )
                        } catch (t: Throwable) {
                            Log.w(TAG, "Failed starting repeating camera request", t)
                            stopInternal(
                                CameraWaveStatus(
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
                            CameraWaveStatus(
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
                CameraWaveStatus(
                    active = false,
                    hasPermission = true,
                    detail = "Camera unavailable",
                    unavailableReason = "Front camera session error"
                )
            )
        }
    }

    private fun processImage(image: android.media.Image) {
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastFrameProcessedMs < MIN_FRAME_INTERVAL_MS) return
        lastFrameProcessedMs = nowMs

        val yPlane = image.planes.firstOrNull() ?: return
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val srcW = image.width
        val srcH = image.height
        if (srcW <= 0 || srcH <= 0) return

        val dstW = detector.width
        val dstH = detector.height
        val orient = sensorOrientation
        val capacity = buffer.capacity()

        for (dy in 0 until dstH) {
            val v = dy.toFloat() / (dstH - 1).coerceAtLeast(1).toFloat()
            val rowOut = dy * dstW
            for (dx in 0 until dstW) {
                val u = dx.toFloat() / (dstW - 1).coerceAtLeast(1).toFloat()
                val (sx, sy) = FrontCameraOrientationMapper.mapToSource(u, v, srcW, srcH, orient)
                val offset = sy * rowStride + sx * pixelStride
                lumaBuffer[rowOut + dx] = if (offset in 0 until capacity) {
                    buffer.get(offset).toInt() and 0xFF
                } else {
                    0
                }
            }
        }

        val decision = detector.onFrame(lumaBuffer, nowMs)
        when (decision.direction) {
            CameraWaveDirection.UP -> {
                Log.d(TAG, "Wave UP disp=${"%.1f".format(decision.cumulativeDisplacementRows)} cov=${"%.2f".format(decision.motionCoverage)}")
                lastDirection = CameraWaveDirection.UP
                mainHandler.post { onWaveUp() }
                emitStatus(
                    CameraWaveStatus(
                        active = true,
                        hasPermission = true,
                        detail = "Wave Up detected",
                        motionCoverage = decision.motionCoverage,
                        lastDirection = CameraWaveDirection.UP
                    )
                )
                lastStatusEmitMs = nowMs
            }
            CameraWaveDirection.DOWN -> {
                Log.d(TAG, "Wave DOWN disp=${"%.1f".format(decision.cumulativeDisplacementRows)} cov=${"%.2f".format(decision.motionCoverage)}")
                lastDirection = CameraWaveDirection.DOWN
                mainHandler.post { onWaveDown() }
                emitStatus(
                    CameraWaveStatus(
                        active = true,
                        hasPermission = true,
                        detail = "Wave Down detected",
                        motionCoverage = decision.motionCoverage,
                        lastDirection = CameraWaveDirection.DOWN
                    )
                )
                lastStatusEmitMs = nowMs
            }
            CameraWaveDirection.NONE -> {
                if (nowMs - lastStatusEmitMs >= 180L) {
                    lastStatusEmitMs = nowMs
                    emitStatus(
                        CameraWaveStatus(
                            active = true,
                            hasPermission = true,
                            detail = if (decision.inCooldown) {
                                "Cooldown..."
                            } else {
                                "Watching Wave Up & Wave Down"
                            },
                            motionCoverage = decision.motionCoverage,
                            lastDirection = lastDirection
                        )
                    )
                }
            }
        }
    }

    private fun selectSmallestYuvSize(chars: CameraCharacteristics): Size {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        val preferred = sizes
            .filter { it.width >= 120 && it.height >= 90 }
            .minByOrNull { it.width * it.height }
        return preferred ?: sizes.minByOrNull { it.width * it.height } ?: Size(160, 120)
    }

    private fun selectLowPowerFpsRange(chars: CameraCharacteristics): Range<Int>? {
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        return ranges
            .filter { it.upper in 12..24 }
            .minByOrNull { it.upper }
            ?: ranges.minByOrNull { it.upper }
    }

    private fun stopInternal(finalStatus: CameraWaveStatus) {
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
            workerThread?.quitSafely()
        } catch (_: Throwable) {
        }
        workerThread = null
        workerHandler = null
        detector.reset()

        emitStatus(finalStatus)
    }

    private fun emitStatus(status: CameraWaveStatus) {
        mainHandler.post { onStatusChanged(status) }
    }
}
