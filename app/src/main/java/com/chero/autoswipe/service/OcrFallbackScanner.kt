package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.view.Display
import com.chero.autoswipe.engine.OcrCadence
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure coordinate helper used to exclude ML Kit OCR lines overlapping Chero's own floating pill
 * (preventing a self-feedback loop where OCR reads "Ad · 5s" off Chero's overlay).
 */
object OcrOverlayFilter {
    fun overlapsScaledExclusion(
        boxLeft: Int,
        boxTop: Int,
        boxRight: Int,
        boxBottom: Int,
        excludeLeft: Int,
        excludeTop: Int,
        excludeRight: Int,
        excludeBottom: Int,
        scale: Float
    ): Boolean {
        if (excludeRight <= excludeLeft || excludeBottom <= excludeTop) return false
        val scaledLeft = (excludeLeft * scale).toInt()
        val scaledTop = (excludeTop * scale).toInt()
        val scaledRight = (excludeRight * scale).toInt()
        val scaledBottom = (excludeBottom * scale).toInt()
        return boxLeft < scaledRight &&
            boxRight > scaledLeft &&
            boxTop < scaledBottom &&
            boxBottom > scaledTop
    }
}

/**
 * Pure gating helper determining whether an OCR scan should run given cadence,
 * device memory profile, last capture timestamp, and any active low-memory cooldown.
 */
object OcrScanGate {
    fun shouldRunScan(
        nowMs: Long,
        lastCaptureTimeMs: Long,
        lowMemoryCooldownUntilMs: Long,
        cadence: OcrCadence,
        forceImmediate: Boolean,
        profile: DeviceMemoryProfile
    ): Boolean {
        if (!forceImmediate) {
            if (cadence == OcrCadence.NONE) return false
            if (nowMs < lowMemoryCooldownUntilMs) return false
        }
        val minInterval = profile.intervalForCadence(cadence, forceImmediate)
        return (nowMs - lastCaptureTimeMs) >= minInterval
    }
}

/**
 * Optional Android 11+ on-device OCR fallback using AccessibilityService.takeScreenshot
 * and ML Kit Text Recognition.
 * - Uses 3-tier adaptive cadence (idle watching / ad context / fast final seconds) tuned by DeviceMemoryProfile.
 * - Lazily initializes ML Kit and releases it via [releaseModel] when idle, paused, screen off, or under low RAM.
 * - Filters out any recognized text overlapping Chero's own floating overlay bounds (zero flicker).
 */
class OcrFallbackScanner {

    private val recognizerLock = Any()
    private var recognizer: TextRecognizer? = null
    private var pendingRelease = false
    private var isClosed = false

    private val executorLock = Any()
    private var executor: ExecutorService? = null

    private val inFlight = AtomicBoolean(false)

    @Volatile
    private var lastCaptureTimeMs: Long = 0L

    @Volatile
    private var lowMemoryCooldownUntilMs: Long = 0L

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun isModelLoaded(): Boolean = synchronized(recognizerLock) { recognizer != null }

    fun isInLowMemoryCooldown(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs < lowMemoryCooldownUntilMs
    }

    /**
     * Releases the native ML Kit TextRecognizer to free ~45-80 MB of native RAM.
     * Safe to call at any time; if an OCR frame is currently in flight, defers closing
     * until that frame finishes so no native race occurs.
     *
     * @param cooldownMs Optional backoff duration during which automatic OCR scans pause
     *                   (e.g. 60s after TRIM_MEMORY_RUNNING_LOW) while Accessibility detection continues.
     * @return true if a loaded model was released (or scheduled for release), false if already unloaded.
     */
    fun releaseModel(cooldownMs: Long = 0L): Boolean {
        if (cooldownMs > 0L) {
            val targetUntil = System.currentTimeMillis() + cooldownMs
            if (targetUntil > lowMemoryCooldownUntilMs) {
                lowMemoryCooldownUntilMs = targetUntil
            }
        }
        synchronized(recognizerLock) {
            val current = recognizer ?: return false
            if (inFlight.get()) {
                pendingRelease = true
                return true
            }
            recognizer = null
            pendingRelease = false
            try {
                current.close()
            } catch (_: Throwable) {
            }
            return true
        }
    }

    private fun getOrCreateRecognizer(): TextRecognizer? {
        synchronized(recognizerLock) {
            if (isClosed) return null
            pendingRelease = false
            val existing = recognizer
            if (existing != null) return existing
            val created = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer = created
            return created
        }
    }

    private fun getOrCreateExecutor(): ExecutorService {
        synchronized(executorLock) {
            val existing = executor
            if (existing != null && !existing.isShutdown) return existing
            val created = Executors.newSingleThreadExecutor { r ->
                Thread(r, "CheroOcrWorker").apply { isDaemon = true }
            }
            executor = created
            return created
        }
    }

    private fun finishInFlight() {
        inFlight.set(false)
        synchronized(recognizerLock) {
            if (pendingRelease || isClosed) {
                val current = recognizer
                recognizer = null
                pendingRelease = false
                if (current != null) {
                    try {
                        current.close()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    fun requestScan(
        service: AccessibilityService,
        cadence: OcrCadence = OcrCadence.AD_CONTEXT,
        profile: DeviceMemoryProfile = DeviceMemoryProfile.BUDGET_4GB,
        forceImmediate: Boolean = false,
        excludeRect: Rect? = null,
        onResult: (List<String>) -> Unit,
        onSkippedOrFailed: () -> Unit = {}
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isClosed) {
            onSkippedOrFailed()
            return
        }

        val now = System.currentTimeMillis()
        if (!OcrScanGate.shouldRunScan(
                nowMs = now,
                lastCaptureTimeMs = lastCaptureTimeMs,
                lowMemoryCooldownUntilMs = lowMemoryCooldownUntilMs,
                cadence = cadence,
                forceImmediate = forceImmediate,
                profile = profile
            )
        ) {
            onSkippedOrFailed()
            return
        }
        if (!forceImmediate && !ScreenshotRateGate.tryAcquire()) {
            onSkippedOrFailed()
            return
        }
        if (!inFlight.compareAndSet(false, true)) {
            onSkippedOrFailed()
            return
        }
        lastCaptureTimeMs = now

        val exclusionSnapshot = excludeRect?.let { Rect(it) }
        val targetW = profile.ocrTargetWidthPx.coerceAtLeast(360)

        try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                getOrCreateExecutor(),
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var copied: Bitmap? = null
                        var softBitmap: Bitmap? = null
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
                                finishInFlight()
                                onSkippedOrFailed()
                                return
                            }

                            // Downscale for snappy, low-RAM on-device OCR (540px on <= 4GB, 720px on > 4GB)
                            val scale = if (hwBitmap.width > targetW) targetW.toFloat() / hwBitmap.width else 1f
                            copied = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            hwBitmap = null

                            if (copied == null) {
                                finishInFlight()
                                onSkippedOrFailed()
                                return
                            }

                            softBitmap = if (scale < 1f) {
                                val scaled = Bitmap.createScaledBitmap(
                                    copied,
                                    (copied.width * scale).toInt().coerceAtLeast(1),
                                    (copied.height * scale).toInt().coerceAtLeast(1),
                                    true
                                )
                                copied.recycle()
                                copied = null
                                scaled
                            } else {
                                val full = copied
                                copied = null
                                full
                            }

                            val client = getOrCreateRecognizer()
                            if (client == null) {
                                softBitmap.recycle()
                                softBitmap = null
                                finishInFlight()
                                onSkippedOrFailed()
                                return
                            }

                            val bitmapForMl = softBitmap
                            softBitmap = null // Ownership transfers to ML Kit callbacks below
                            val image = InputImage.fromBitmap(bitmapForMl, 0)
                            client.process(image)
                                .addOnSuccessListener { visionText ->
                                    val lines = ArrayList<String>()
                                    for (block in visionText.textBlocks) {
                                        for (line in block.lines) {
                                            val box = line.boundingBox
                                            if (exclusionSnapshot != null && box != null &&
                                                OcrOverlayFilter.overlapsScaledExclusion(
                                                    boxLeft = box.left,
                                                    boxTop = box.top,
                                                    boxRight = box.right,
                                                    boxBottom = box.bottom,
                                                    excludeLeft = exclusionSnapshot.left,
                                                    excludeTop = exclusionSnapshot.top,
                                                    excludeRight = exclusionSnapshot.right,
                                                    excludeBottom = exclusionSnapshot.bottom,
                                                    scale = scale
                                                )
                                            ) {
                                                continue
                                            }
                                            val t = line.text.trim()
                                            if (t.isNotEmpty()) lines.add(t)
                                        }
                                    }
                                    bitmapForMl.recycle()
                                    finishInFlight()
                                    onResult(lines)
                                }
                                .addOnFailureListener {
                                    bitmapForMl.recycle()
                                    finishInFlight()
                                    onSkippedOrFailed()
                                }
                        } catch (_: Throwable) {
                            hwBitmap?.recycle()
                            copied?.recycle()
                            softBitmap?.recycle()
                            finishInFlight()
                            onSkippedOrFailed()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                            ScreenshotRateGate.onRateLimitHit()
                        }
                        finishInFlight()
                        onSkippedOrFailed()
                    }
                }
            )
        } catch (_: Throwable) {
            finishInFlight()
            onSkippedOrFailed()
        }
    }

    fun close() {
        synchronized(recognizerLock) {
            isClosed = true
        }
        releaseModel()
        synchronized(executorLock) {
            executor?.shutdownNow()
            executor = null
        }
    }
}
