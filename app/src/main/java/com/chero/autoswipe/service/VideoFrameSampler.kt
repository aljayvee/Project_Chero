package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import com.chero.autoswipe.engine.VideoFrameFingerprint
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight Android 11+ video frame sampler for episode-end visual backup.
 *
 * Extracts only a tiny 24x36 (864-byte) grayscale luminance fingerprint of the central
 * video viewport (excluding top status bar, bottom captions/nav bar, and right-side icons)
 * and recycles all Bitmaps immediately. Does NOT load ML Kit (zero native model RAM overhead).
 */
class VideoFrameSampler {

    companion object {
        private const val STANDARD_INTERVAL_MS = 1_800L
        private const val BUDGET_INTERVAL_MS = 2_200L

        // Central video crop region (avoids HUD bars, captions, clock, and side icons)
        private const val CROP_LEFT_FRAC = 0.16f
        private const val CROP_TOP_FRAC = 0.20f
        private const val CROP_WIDTH_FRAC = 0.62f
        private const val CROP_HEIGHT_FRAC = 0.56f
    }

    private val executorLock = Any()
    private var executor: ExecutorService? = null
    private val inFlight = AtomicBoolean(false)

    @Volatile
    private var isClosed = false

    @Volatile
    private var lastSampleTimeMs: Long = 0L

    @Volatile
    private var lowMemoryCooldownUntilMs: Long = 0L

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun applyLowMemoryCooldown(cooldownMs: Long) {
        if (cooldownMs <= 0L) return
        val until = System.currentTimeMillis() + cooldownMs
        if (until > lowMemoryCooldownUntilMs) {
            lowMemoryCooldownUntilMs = until
        }
    }

    private fun getOrCreateExecutor(): ExecutorService {
        synchronized(executorLock) {
            val existing = executor
            if (existing != null && !existing.isShutdown) return existing
            val created = Executors.newSingleThreadExecutor { r ->
                Thread(r, "CheroFrameSampler").apply { isDaemon = true }
            }
            executor = created
            return created
        }
    }

    fun requestSample(
        service: AccessibilityService,
        profile: DeviceMemoryProfile = DeviceMemoryProfile.BUDGET_4GB,
        onResult: (VideoFrameFingerprint) -> Unit,
        onSkippedOrFailed: () -> Unit = {}
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isClosed) {
            onSkippedOrFailed()
            return
        }

        val now = System.currentTimeMillis()
        if (now < lowMemoryCooldownUntilMs) {
            onSkippedOrFailed()
            return
        }
        val minInterval = if (profile.isBudgetRamDevice) BUDGET_INTERVAL_MS else STANDARD_INTERVAL_MS
        if (now - lastSampleTimeMs < minInterval) {
            onSkippedOrFailed()
            return
        }
        if (!inFlight.compareAndSet(false, true)) {
            onSkippedOrFailed()
            return
        }
        lastSampleTimeMs = now

        try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                getOrCreateExecutor(),
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var copied: Bitmap? = null
                        var cropped: Bitmap? = null
                        var tiny: Bitmap? = null
                        try {
                            hwBitmap = try {
                                Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                            } finally {
                                try {
                                    screenshot.hardwareBuffer.close()
                                } catch (_: Throwable) {
                                }
                            }

                            if (hwBitmap == null) {
                                inFlight.set(false)
                                onSkippedOrFailed()
                                return
                            }

                            copied = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            hwBitmap = null

                            if (copied == null || copied.width < 16 || copied.height < 16) {
                                copied?.recycle()
                                inFlight.set(false)
                                onSkippedOrFailed()
                                return
                            }

                            val cropX = (copied.width * CROP_LEFT_FRAC).toInt().coerceIn(0, copied.width - 1)
                            val cropY = (copied.height * CROP_TOP_FRAC).toInt().coerceIn(0, copied.height - 1)
                            val cropW = (copied.width * CROP_WIDTH_FRAC).toInt().coerceIn(1, copied.width - cropX)
                            val cropH = (copied.height * CROP_HEIGHT_FRAC).toInt().coerceIn(1, copied.height - cropY)

                            cropped = Bitmap.createBitmap(copied, cropX, cropY, cropW, cropH)
                            copied.recycle()
                            copied = null

                            val outW = VideoFrameFingerprint.DEFAULT_WIDTH
                            val outH = VideoFrameFingerprint.DEFAULT_HEIGHT
                            tiny = Bitmap.createScaledBitmap(cropped, outW, outH, true)
                            cropped.recycle()
                            cropped = null

                            val pixels = IntArray(outW * outH)
                            tiny.getPixels(pixels, 0, outW, 0, 0, outW, outH)
                            tiny.recycle()
                            tiny = null

                            val luma = ByteArray(pixels.size)
                            for (i in pixels.indices) {
                                val argb = pixels[i]
                                val r = (argb shr 16) and 0xFF
                                val g = (argb shr 8) and 0xFF
                                val b = argb and 0xFF
                                // Fast integer approximation of Rec.601 luma
                                val y = ((77 * r + 150 * g + 29 * b) shr 8).coerceIn(0, 255)
                                luma[i] = y.toByte()
                            }

                            val fingerprint = VideoFrameFingerprint(
                                width = outW,
                                height = outH,
                                luma = luma,
                                timestampMs = System.currentTimeMillis()
                            )
                            inFlight.set(false)
                            onResult(fingerprint)
                        } catch (_: Throwable) {
                            hwBitmap?.recycle()
                            copied?.recycle()
                            cropped?.recycle()
                            tiny?.recycle()
                            inFlight.set(false)
                            onSkippedOrFailed()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        inFlight.set(false)
                        onSkippedOrFailed()
                    }
                }
            )
        } catch (_: Throwable) {
            inFlight.set(false)
            onSkippedOrFailed()
        }
    }

    fun close() {
        isClosed = true
        synchronized(executorLock) {
            executor?.shutdownNow()
            executor = null
        }
    }
}
