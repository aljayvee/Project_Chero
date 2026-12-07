package com.chero.autoswipe.engine

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class VisualTargetAction(val label: String, val shortLabel: String) {
    TAP_TARGET("Tap this button", "Tap"),
    SWIPE_UP("Swipe up when seen", "Swipe")
}

enum class VisualCropPreset(val label: String, val widthFrac: Float) {
    SMALL("Small", 0.09f),
    MEDIUM("Medium", 0.14f),
    LARGE("Large", 0.21f)
}

/**
 * Pure-Kotlin grayscale image buffer (row-major, unsigned 0..255 bytes) for zero-dependency
 * on-device template extraction, auto-heatmap scoring, and live matching.
 */
class GrayscaleImage(
    val width: Int,
    val height: Int,
    val luma: ByteArray
) {
    init {
        require(width > 0 && height > 0) { "Image dimensions must be positive" }
        require(luma.size == width * height) { "Luma buffer size must match width * height" }
    }

    fun pixelAt(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return luma[cy * width + cx].toInt() and 0xFF
    }

    /**
     * Samples luma using fast bilinear interpolation at fractional pixel coordinates.
     */
    fun sampleBilinear(fx: Float, fy: Float): Int {
        val clampedX = fx.coerceIn(0f, (width - 1).toFloat())
        val clampedY = fy.coerceIn(0f, (height - 1).toFloat())
        val x0 = clampedX.toInt()
        val y0 = clampedY.toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val dx = clampedX - x0
        val dy = clampedY - y0

        val p00 = luma[y0 * width + x0].toInt() and 0xFF
        val p10 = luma[y0 * width + x1].toInt() and 0xFF
        val p01 = luma[y1 * width + x0].toInt() and 0xFF
        val p11 = luma[y1 * width + x1].toInt() and 0xFF

        val top = p00 + (p10 - p00) * dx
        val bottom = p01 + (p11 - p01) * dx
        return (top + (bottom - top) * dy).roundToInt().coerceIn(0, 255)
    }

    fun contrastStdDev(): Float {
        val step = maxOf(1, (width * height) / 1024)
        var count = 0
        var sum = 0.0
        var idx = 0
        while (idx < luma.size) {
            sum += (luma[idx].toInt() and 0xFF) / 255.0
            count++
            idx += step
        }
        if (count == 0) return 0f
        val mean = sum / count
        var sqSum = 0.0
        idx = 0
        while (idx < luma.size) {
            val d = ((luma[idx].toInt() and 0xFF) / 255.0) - mean
            sqSum += d * d
            idx += step
        }
        return sqrt(sqSum / count).toFloat()
    }

    fun hasUsefulDetail(): Boolean = contrastStdDev() >= 0.04f
}

/**
 * Saved image-based visual target rule (e.g., an icon-only X close button or graphic Skip pill).
 */
data class VisualTargetRule(
    val id: String,
    val label: String,
    /** Target app package name, or null to match across all targeted apps. */
    val packageName: String? = null,
    val action: VisualTargetAction = VisualTargetAction.TAP_TARGET,
    val centerXFrac: Float,
    val centerYFrac: Float,
    val boxWidthFrac: Float,
    val boxHeightFrac: Float,
    val mirrorTopCorners: Boolean = false,
    val templateWidth: Int = VisualTemplateMath.DEFAULT_TEMPLATE_SIZE,
    val templateHeight: Int = VisualTemplateMath.DEFAULT_TEMPLATE_SIZE,
    val lumaTemplate: ByteArray,
    val edgeTemplate: ByteArray,
    val matchThreshold: Float = VisualTemplateMath.DEFAULT_MATCH_THRESHOLD,
    val hitCount: Int = 0,
    val createdAtMs: Long = 0L
) {
    fun appliesToPackage(activePackage: String): Boolean {
        return packageName.isNullOrBlank() || packageName == activePackage
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisualTargetRule) return false
        return id == other.id &&
            label == other.label &&
            packageName == other.packageName &&
            action == other.action &&
            centerXFrac == other.centerXFrac &&
            centerYFrac == other.centerYFrac &&
            boxWidthFrac == other.boxWidthFrac &&
            boxHeightFrac == other.boxHeightFrac &&
            mirrorTopCorners == other.mirrorTopCorners &&
            templateWidth == other.templateWidth &&
            templateHeight == other.templateHeight &&
            lumaTemplate.contentEquals(other.lumaTemplate) &&
            edgeTemplate.contentEquals(other.edgeTemplate) &&
            matchThreshold == other.matchThreshold &&
            hitCount == other.hitCount &&
            createdAtMs == other.createdAtMs
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + (packageName?.hashCode() ?: 0)
        result = 31 * result + action.hashCode()
        result = 31 * result + centerXFrac.hashCode()
        result = 31 * result + centerYFrac.hashCode()
        result = 31 * result + lumaTemplate.contentHashCode()
        result = 31 * result + edgeTemplate.contentHashCode()
        result = 31 * result + hitCount
        return result
    }
}

data class VisualMatchResult(
    val rule: VisualTargetRule,
    val matchedXFrac: Float,
    val matchedYFrac: Float,
    val score: Float
)

data class TapHeatPoint(
    val packageName: String,
    val xFrac: Float,
    val yFrac: Float,
    val timestampMs: Long
)

/**
 * Pure-Kotlin Sobel edge extraction, bilinear patch resampling, and Zero-Mean Normalized
 * Cross-Correlation (ZNCC) math for robust brightness-invariant button matching.
 */
object VisualTemplateMath {
    const val DEFAULT_TEMPLATE_SIZE = 24
    const val DEFAULT_MATCH_THRESHOLD = 0.78f
    private const val MIN_VARIANCE = 1e-4

    /**
     * Computes a fast 3x3 Sobel gradient magnitude map normalized to [0..255].
     */
    fun computeSobelEdgeMap(luma: ByteArray, width: Int, height: Int): ByteArray {
        val out = ByteArray(width * height)
        if (width < 3 || height < 3) return out

        for (y in 1 until height - 1) {
            val rowAbove = (y - 1) * width
            val rowCur = y * width
            val rowBelow = (y + 1) * width
            for (x in 1 until width - 1) {
                val p00 = luma[rowAbove + x - 1].toInt() and 0xFF
                val p01 = luma[rowAbove + x].toInt() and 0xFF
                val p02 = luma[rowAbove + x + 1].toInt() and 0xFF

                val p10 = luma[rowCur + x - 1].toInt() and 0xFF
                val p12 = luma[rowCur + x + 1].toInt() and 0xFF

                val p20 = luma[rowBelow + x - 1].toInt() and 0xFF
                val p21 = luma[rowBelow + x].toInt() and 0xFF
                val p22 = luma[rowBelow + x + 1].toInt() and 0xFF

                val gx = -p00 + p02 - (p10 shl 1) + (p12 shl 1) - p20 + p22
                val gy = -p00 - (p01 shl 1) - p02 + p20 + (p21 shl 1) + p22
                val mag = ((abs(gx) + abs(gy)) shr 2).coerceIn(0, 255)
                out[rowCur + x] = mag.toByte()
            }
        }
        return out
    }

    /**
     * Extracts both a [outSize]x[outSize] grayscale luma template and a crisp Sobel edge
     * magnitude template centered at ([centerXFrac], [centerYFrac]).
     */
    fun extractTemplate(
        source: GrayscaleImage,
        centerXFrac: Float,
        centerYFrac: Float,
        boxWidthFrac: Float,
        boxHeightFrac: Float,
        outSize: Int = DEFAULT_TEMPLATE_SIZE
    ): Pair<ByteArray, ByteArray> {
        val cx = centerXFrac.coerceIn(0f, 1f) * source.width
        val cy = centerYFrac.coerceIn(0f, 1f) * source.height
        val bw = (boxWidthFrac.coerceIn(0.03f, 0.5f) * source.width).coerceAtLeast(6f)
        val bh = (boxHeightFrac.coerceIn(0.02f, 0.5f) * source.height).coerceAtLeast(6f)

        val paddedSize = outSize + 2
        val stepX = bw / outSize.toFloat()
        val stepY = bh / outSize.toFloat()
        val startX = cx - bw * 0.5f - stepX * 0.5f
        val startY = cy - bh * 0.5f - stepY * 0.5f

        val padded = ByteArray(paddedSize * paddedSize)
        for (py in 0 until paddedSize) {
            val sy = startY + py * stepY
            val row = py * paddedSize
            for (px in 0 until paddedSize) {
                val sx = startX + px * stepX
                padded[row + px] = source.sampleBilinear(sx, sy).toByte()
            }
        }

        val paddedEdges = computeSobelEdgeMap(padded, paddedSize, paddedSize)
        val lumaOut = ByteArray(outSize * outSize)
        val edgeOut = ByteArray(outSize * outSize)
        for (y in 0 until outSize) {
            val srcRow = (y + 1) * paddedSize + 1
            val dstRow = y * outSize
            System.arraycopy(padded, srcRow, lumaOut, dstRow, outSize)
            System.arraycopy(paddedEdges, srcRow, edgeOut, dstRow, outSize)
        }
        return lumaOut to edgeOut
    }

    /**
     * Zero-Mean Normalized Cross-Correlation (ZNCC) in [-1f, 1f].
     * Invariant to linear brightness/contrast changes; returns 0f for flat patches.
     */
    fun normalizedCrossCorrelation(a: ByteArray, b: ByteArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        val n = a.size
        var sumA = 0.0
        var sumB = 0.0
        for (i in 0 until n) {
            sumA += (a[i].toInt() and 0xFF)
            sumB += (b[i].toInt() and 0xFF)
        }
        val meanA = sumA / n
        val meanB = sumB / n

        var num = 0.0
        var varA = 0.0
        var varB = 0.0
        for (i in 0 until n) {
            val da = (a[i].toInt() and 0xFF) - meanA
            val db = (b[i].toInt() and 0xFF) - meanB
            num += da * db
            varA += da * da
            varB += db * db
        }
        val denom = sqrt(varA * varB)
        if (denom < MIN_VARIANCE * n) return 0f
        return (num / denom).toFloat().coerceIn(-1f, 1f)
    }

    /**
     * Combines luma ZNCC and edge ZNCC, also allowing polarity-inverted icon strokes
     * (e.g. a white X switching to dark X over bright video backgrounds) when edge geometry is strong.
     */
    fun combinedTemplateScore(lumaZncc: Float, edgeZncc: Float): Float {
        val standard = 0.45f * lumaZncc + 0.55f * edgeZncc
        val invertedIcon = if (edgeZncc >= 0.80f && abs(lumaZncc) >= 0.55f) {
            0.35f * abs(lumaZncc) + 0.65f * edgeZncc
        } else {
            0f
        }
        return maxOf(standard, invertedIcon).coerceIn(-1f, 1f)
    }
}
