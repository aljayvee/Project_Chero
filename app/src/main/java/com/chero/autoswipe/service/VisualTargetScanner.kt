package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import com.chero.autoswipe.engine.GrayscaleImage
import com.chero.autoswipe.engine.VisualMatchResult
import com.chero.autoswipe.engine.VisualTargetRule
import com.chero.autoswipe.engine.VisualTemplateMatcher
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight Android 11+ image-based visual target scanner using AccessibilityService.takeScreenshot.
 *
 * - Editor capture produces a clean 540px RGB preview Bitmap + GrayscaleImage for AutoHeatmapAnalyzer.
 * - Live matching downscales to 360px grayscale, matches only saved rules for the active app within
 *   their +/-12% neighborhood (+ optional top-corner mirror), confirms across 2 frames, and recycles
 *   all Bitmaps immediately. Zero ML Kit dependency.
 */
class VisualTargetScanner {

    companion object {
        private const val EDITOR_TARGET_WIDTH_PX = 540
        private const val LIVE_MATCH_WIDTH_PX = 360
        private const val STANDARD_INTERVAL_MS = 1_200L
        private const val BUDGET_INTERVAL_MS = 1_550L

        /**
         * Converts any Bitmap (captured screenshot or Gallery-imported image) into a compact
         * [GrayscaleImage] downscaled to at most [maxWidthPx] wide.
         */
        fun bitmapToGrayscale(source: Bitmap, maxWidthPx: Int = LIVE_MATCH_WIDTH_PX): GrayscaleImage {
            val scale = if (source.width > maxWidthPx) maxWidthPx.toFloat() / source.width.toFloat() else 1f
            val w = (source.width * scale).toInt().coerceAtLeast(16)
            val h = (source.height * scale).toInt().coerceAtLeast(16)
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            if (scaled !== source) scaled.recycle()

            val luma = ByteArray(pixels.size)
            for (i in pixels.indices) {
                val argb = pixels[i]
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                luma[i] = (((77 * r + 150 * g + 29 * b) shr 8).coerceIn(0, 255)).toByte()
            }
            return GrayscaleImage(width = w, height = h, luma = luma)
        }

        /**
         * Downscales a Bitmap to a crisp editor preview width while preserving aspect ratio.
         */
        fun downscaleForEditor(source: Bitmap, maxWidthPx: Int = EDITOR_TARGET_WIDTH_PX): Bitmap {
            if (source.width <= maxWidthPx) {
                return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
            }
            val scale = maxWidthPx.toFloat() / source.width.toFloat()
            val w = maxWidthPx.coerceAtLeast(16)
            val h = (source.height * scale).toInt().coerceAtLeast(16)
            return Bitmap.createScaledBitmap(source, w, h, true)
        }
    }

    private val executorLock = Any()
    private var executor: ExecutorService? = null
    private val inFlight = AtomicBoolean(false)
    private val confirmTracker = VisualTemplateMatcher.VisualMatchConfirmTracker()

    @Volatile
    private var isClosed = false

    @Volatile
    private var lastScanTimeMs: Long = 0L

    @Volatile
    private var lowMemoryCooldownUntilMs: Long = 0L

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun resetConfirmation() {
        confirmTracker.reset()
    }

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
                Thread(r, "CheroVisualMatcher").apply { isDaemon = true }
            }
            executor = created
            return created
        }
    }

    fun captureForEditor(
        service: AccessibilityService,
        onCaptured: (previewBitmap: Bitmap, grayscale: GrayscaleImage) -> Unit,
        onFailed: () -> Unit = {}
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isClosed) {
            onFailed()
            return
        }
        try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                getOrCreateExecutor(),
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var copied: Bitmap? = null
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
                                onFailed()
                                return
                            }
                            copied = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            hwBitmap = null
                            if (copied == null || copied.width < 32 || copied.height < 32) {
                                copied?.recycle()
                                onFailed()
                                return
                            }
                            val preview = downscaleForEditor(copied, EDITOR_TARGET_WIDTH_PX)
                            if (preview !== copied) {
                                copied.recycle()
                            }
                            copied = null
                            val gray = bitmapToGrayscale(preview, LIVE_MATCH_WIDTH_PX)
                            onCaptured(preview, gray)
                        } catch (_: Throwable) {
                            hwBitmap?.recycle()
                            copied?.recycle()
                            onFailed()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        onFailed()
                    }
                }
            )
        } catch (_: Throwable) {
            onFailed()
        }
    }

    fun requestLiveMatch(
        service: AccessibilityService,
        rules: List<VisualTargetRule>,
        profile: DeviceMemoryProfile = DeviceMemoryProfile.BUDGET_4GB,
        onConfirmedMatch: (VisualMatchResult) -> Unit,
        onNoMatch: () -> Unit = {}
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isClosed || rules.isEmpty()) {
            onNoMatch()
            return
        }
        val now = System.currentTimeMillis()
        if (now < lowMemoryCooldownUntilMs) {
            onNoMatch()
            return
        }
        val minInterval = if (profile.isBudgetRamDevice) BUDGET_INTERVAL_MS else STANDARD_INTERVAL_MS
        if (now - lastScanTimeMs < minInterval) {
            onNoMatch()
            return
        }
        if (!ScreenshotRateGate.tryAcquire()) {
            onNoMatch()
            return
        }
        if (!inFlight.compareAndSet(false, true)) {
            onNoMatch()
            return
        }
        lastScanTimeMs = now

        try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                getOrCreateExecutor(),
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var copied: Bitmap? = null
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
                                onNoMatch()
                                return
                            }
                            copied = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            hwBitmap = null
                            if (copied == null || copied.width < 32 || copied.height < 32) {
                                copied?.recycle()
                                inFlight.set(false)
                                onNoMatch()
                                return
                            }
                            val gray = bitmapToGrayscale(copied, LIVE_MATCH_WIDTH_PX)
                            copied.recycle()
                            copied = null

                            val rawMatch = VisualTemplateMatcher.findBestMatch(gray, rules)
                            val confirmed = confirmTracker.onCandidate(rawMatch, System.currentTimeMillis())
                            inFlight.set(false)
                            if (confirmed != null) {
                                onConfirmedMatch(confirmed)
                            } else {
                                onNoMatch()
                            }
                        } catch (_: Throwable) {
                            hwBitmap?.recycle()
                            copied?.recycle()
                            inFlight.set(false)
                            onNoMatch()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        inFlight.set(false)
                        onNoMatch()
                    }
                }
            )
        } catch (_: Throwable) {
            inFlight.set(false)
            onNoMatch()
        }
    }

    fun close() {
        isClosed = true
        confirmTracker.reset()
        synchronized(executorLock) {
            executor?.shutdownNow()
            executor = null
        }
    }
}
