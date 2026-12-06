package com.chero.autoswipe.engine

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Ultra-lightweight grayscale perceptual frame fingerprint (e.g. 24x36 = 864 bytes)
 * used for Android 11+ visual freeze and loop detection without loading ML Kit.
 */
class VideoFrameFingerprint(
    val width: Int,
    val height: Int,
    val luma: ByteArray,
    val timestampMs: Long
) {
    init {
        require(width > 0 && height > 0) { "Frame dimensions must be positive" }
        require(luma.size == width * height) { "Luma buffer size must match width * height" }
    }

    companion object {
        const val DEFAULT_WIDTH = 24
        const val DEFAULT_HEIGHT = 36
        const val MIN_CONTRAST_STDDEV = 0.055f

        /**
         * Normalized mean absolute difference in [0f, 1f] between two same-sized frames.
         * Returns 1f if dimensions mismatch.
         */
        fun meanAbsDiff(a: VideoFrameFingerprint, b: VideoFrameFingerprint): Float {
            if (a.width != b.width || a.height != b.height || a.luma.size != b.luma.size) {
                return 1f
            }
            val n = a.luma.size
            if (n == 0) return 0f
            var sum = 0L
            for (i in 0 until n) {
                val av = a.luma[i].toInt() and 0xFF
                val bv = b.luma[i].toInt() and 0xFF
                sum += abs(av - bv)
            }
            return (sum.toFloat() / (n * 255f)).coerceIn(0f, 1f)
        }

        /**
         * Normalized visual similarity in [0f, 1f], where 1f is pixel-identical.
         */
        fun similarity(a: VideoFrameFingerprint, b: VideoFrameFingerprint): Float {
            return (1f - meanAbsDiff(a, b)).coerceIn(0f, 1f)
        }

        /**
         * Standard deviation of normalized pixel luma in [0f, 0.5f].
         * Solid black/white fade screens have near-zero standard deviation and are rejected
         * as opening-frame loop anchors.
         */
        fun contrastStdDev(frame: VideoFrameFingerprint): Float {
            val n = frame.luma.size
            if (n == 0) return 0f
            var sum = 0.0
            for (i in 0 until n) {
                sum += (frame.luma[i].toInt() and 0xFF) / 255.0
            }
            val mean = sum / n
            var sqSum = 0.0
            for (i in 0 until n) {
                val d = ((frame.luma[i].toInt() and 0xFF) / 255.0) - mean
                sqSum += d * d
            }
            return sqrt(sqSum / n).toFloat()
        }

        fun hasUsefulDetail(frame: VideoFrameFingerprint): Boolean {
            return contrastStdDev(frame) >= MIN_CONTRAST_STDDEV
        }
    }
}
