package com.chero.autoswipe.engine

import kotlin.math.abs

enum class CameraWaveDirection {
    NONE,
    UP,
    DOWN
}

data class CameraWaveDecision(
    val direction: CameraWaveDirection = CameraWaveDirection.NONE,
    val motionCoverage: Float = 0f,
    val velocityRowsPerFrame: Float = 0f,
    val cumulativeDisplacementRows: Float = 0f,
    val strokeDurationMs: Long? = null,
    val inCooldown: Boolean = false
)

/**
 * Pure-Kotlin front-camera vertical directional wave detector using 2D vertical shift SAD
 * (Sum of Absolute Differences) optical flow on portrait-oriented `24x32` grayscale frames.
 *
 * Unlike blob-centroid tracking (which gets distorted by trailing edges and the user's forearm
 * staying in frame during downward waves), matching `curr[y, x]` against `prev[y - dy, x]` over
 * active motion pixels directly measures true vertical velocity (`dy < 0` = physical UP,
 * `dy > 0` = physical DOWN).
 */
class CameraDirectionalWaveDetector(
    val width: Int = DEFAULT_WIDTH,
    val height: Int = DEFAULT_HEIGHT,
    private var tremorSafeEnabled: Boolean = false
) {

    companion object {
        const val DEFAULT_WIDTH = 24
        const val DEFAULT_HEIGHT = 32

        /** Maximum vertical pixel shift searched per frame (+/- 6 rows on a 32-row frame). */
        const val MAX_SHIFT_ROWS = 6

        /** Per-pixel luma change (0..255) to mark a pixel as actively changing. */
        const val PIXEL_DIFF_THRESHOLD = 18

        /** Minimum fraction of frame pixels changing to consider a hand present. */
        const val MIN_MOTION_COVERAGE = 0.05f

        /** Reject global auto-exposure / room light flicker where nearly every pixel shifts together. */
        const val MAX_GLOBAL_BRIGHTNESS_SHIFT_FRACTION = 0.90f

        /** Winning shift SAD must beat zero-shift SAD by at least this ratio (proves real translation). */
        const val MIN_SAD_IMPROVEMENT_RATIO = 0.90f

        /** Cumulative signed vertical flow (in rows) required to emit a directional wave. */
        const val TRIGGER_DISPLACEMENT_ROWS = 4.0f
        const val TREMOR_SAFE_TRIGGER_DISPLACEMENT_ROWS = 6.0f

        /** Minimum consecutive/recent active frames contributing velocity to confirm a deliberate stroke. */
        const val MIN_VELOCITY_FRAMES = 2
        const val TREMOR_SAFE_MIN_VELOCITY_FRAMES = 3

        /** Idle gap (ms) before resetting accumulated stroke displacement. */
        const val STROKE_RESET_IDLE_MS = 240L

        /** Cooldown after emitting a wave so returning the hand to rest never triggers the opposite swipe. */
        const val WAVE_COOLDOWN_MS = 1000L
        const val TREMOR_SAFE_WAVE_COOLDOWN_MS = 1600L
    }

    fun setTremorSafe(enabled: Boolean) {
        tremorSafeEnabled = enabled
    }

    private fun effectiveTriggerDisplacementRows(): Float =
        if (tremorSafeEnabled) TREMOR_SAFE_TRIGGER_DISPLACEMENT_ROWS else TRIGGER_DISPLACEMENT_ROWS

    private fun effectiveMinVelocityFrames(): Int =
        if (tremorSafeEnabled) TREMOR_SAFE_MIN_VELOCITY_FRAMES else MIN_VELOCITY_FRAMES

    private fun effectiveCooldownMs(): Long =
        if (tremorSafeEnabled) TREMOR_SAFE_WAVE_COOLDOWN_MS else WAVE_COOLDOWN_MS

    private var prevFrame: IntArray? = null
    private var strokeStartMs: Long = 0L
    private var lastMotionMs: Long = 0L
    private var accumDisplacement: Float = 0f
    private var upFrames: Int = 0
    private var downFrames: Int = 0
    private var cooldownUntilMs: Long = 0L

    fun reset() {
        prevFrame = null
        clearStroke()
        cooldownUntilMs = 0L
    }

    private fun clearStroke() {
        strokeStartMs = 0L
        lastMotionMs = 0L
        accumDisplacement = 0f
        upFrames = 0
        downFrames = 0
    }

    /**
     * Feeds a portrait-oriented grayscale frame (`luma.size == width * height`, values 0..255,
     * row `0` = physical top of phone, row `height - 1` = physical bottom of phone).
     */
    fun onFrame(luma: IntArray, timestampMs: Long): CameraWaveDecision {
        val expectedSize = width * height
        if (luma.size != expectedSize || expectedSize <= 0) {
            return CameraWaveDecision()
        }

        val prev = prevFrame
        if (prev == null) {
            prevFrame = luma.copyOf()
            return CameraWaveDecision()
        }

        // 1. Measure active motion coverage and detect uniform exposure jumps
        var movingPixels = 0
        var positiveShifts = 0
        var negativeShifts = 0
        for (i in 0 until expectedSize) {
            val delta = luma[i] - prev[i]
            val absDelta = abs(delta)
            if (absDelta >= PIXEL_DIFF_THRESHOLD) {
                movingPixels++
                if (delta > 0) positiveShifts++ else negativeShifts++
            }
        }

        val coverage = movingPixels.toFloat() / expectedSize.toFloat()
        val sameSignDominance = if (movingPixels > 0) {
            maxOf(positiveShifts, negativeShifts).toFloat() / movingPixels.toFloat()
        } else {
            0f
        }
        val isExposureJump = coverage >= MAX_GLOBAL_BRIGHTNESS_SHIFT_FRACTION && sameSignDominance >= 0.90f

        if (timestampMs < cooldownUntilMs) {
            luma.copyInto(prev)
            clearStroke()
            return CameraWaveDecision(
                motionCoverage = if (isExposureJump) 0f else coverage,
                inCooldown = true
            )
        }

        if (isExposureJump || coverage < MIN_MOTION_COVERAGE) {
            luma.copyInto(prev)
            if (lastMotionMs > 0L && timestampMs - lastMotionMs >= STROKE_RESET_IDLE_MS) {
                clearStroke()
            }
            return CameraWaveDecision(
                motionCoverage = if (isExposureJump) 0f else coverage,
                cumulativeDisplacementRows = accumDisplacement
            )
        }

        // 2. Estimate vertical optical flow via 2D vertical shift SAD over interior rows
        // If object moved DOWN by +dy rows: curr[y, x] matches prev[y - dy, x].
        // If object moved UP by -dy rows:   curr[y, x] matches prev[y - dy, x] (i.e. prev[y + |dy|, x]).
        val yMin = MAX_SHIFT_ROWS
        val yMax = height - 1 - MAX_SHIFT_ROWS
        val xMin = 1
        val xMax = width - 2

        var zeroShiftSad = 0L
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        val sadByShift = LongArray(MAX_SHIFT_ROWS * 2 + 1)

        if (yMax > yMin && xMax > xMin) {
            for (shiftIdx in sadByShift.indices) {
                val dy = shiftIdx - MAX_SHIFT_ROWS
                var sad = 0L
                for (y in yMin..yMax) {
                    val currRow = y * width
                    val prevRow = (y - dy) * width
                    for (x in xMin..xMax) {
                        sad += abs(luma[currRow + x] - prev[prevRow + x])
                    }
                }
                sadByShift[shiftIdx] = sad
                if (dy == 0) {
                    zeroShiftSad = sad
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDy = dy
                }
            }
        }

        // Update previous frame buffer
        luma.copyInto(prev)

        // Sub-pixel parabolic refinement around bestDy if strictly better than zero-shift
        val hasClearTranslation = bestDy != 0 &&
            zeroShiftSad > 0L &&
            bestSad.toFloat() <= zeroShiftSad.toFloat() * MIN_SAD_IMPROVEMENT_RATIO

        val velocity = if (hasClearTranslation) {
            val idx = bestDy + MAX_SHIFT_ROWS
            if (idx in 1 until (sadByShift.size - 1)) {
                val left = sadByShift[idx - 1].toFloat()
                val center = sadByShift[idx].toFloat()
                val right = sadByShift[idx + 1].toFloat()
                val denom = (left - 2f * center + right)
                val sub = if (abs(denom) > 1e-3f) ((left - right) / (2f * denom)).coerceIn(-0.5f, 0.5f) else 0f
                bestDy.toFloat() + sub
            } else {
                bestDy.toFloat()
            }
        } else {
            0f
        }

        if (lastMotionMs > 0L && timestampMs - lastMotionMs >= STROKE_RESET_IDLE_MS) {
            clearStroke()
        }

        if (velocity == 0f) {
            return CameraWaveDecision(
                motionCoverage = coverage,
                velocityRowsPerFrame = 0f,
                cumulativeDisplacementRows = accumDisplacement
            )
        }

        if (strokeStartMs == 0L) {
            strokeStartMs = timestampMs
        }
        lastMotionMs = timestampMs

        // If direction abruptly reversed strongly, start a fresh stroke in the new direction
        if ((accumDisplacement > 1.2f && velocity < -1.0f) || (accumDisplacement < -1.2f && velocity > 1.0f)) {
            clearStroke()
            strokeStartMs = timestampMs
            lastMotionMs = timestampMs
        }

        accumDisplacement += velocity
        if (velocity < 0f) upFrames++ else downFrames++

        val strokeDuration = (timestampMs - strokeStartMs).coerceAtLeast(0L)

        val triggerDisplacement = effectiveTriggerDisplacementRows()
        val minFrames = effectiveMinVelocityFrames()
        val cooldownMs = effectiveCooldownMs()

        if (accumDisplacement <= -triggerDisplacement && upFrames >= minFrames) {
            val disp = accumDisplacement
            cooldownUntilMs = timestampMs + cooldownMs
            clearStroke()
            return CameraWaveDecision(
                direction = CameraWaveDirection.UP,
                motionCoverage = coverage,
                velocityRowsPerFrame = velocity,
                cumulativeDisplacementRows = disp,
                strokeDurationMs = strokeDuration
            )
        }

        if (accumDisplacement >= triggerDisplacement && downFrames >= minFrames) {
            val disp = accumDisplacement
            cooldownUntilMs = timestampMs + cooldownMs
            clearStroke()
            return CameraWaveDecision(
                direction = CameraWaveDirection.DOWN,
                motionCoverage = coverage,
                velocityRowsPerFrame = velocity,
                cumulativeDisplacementRows = disp,
                strokeDurationMs = strokeDuration
            )
        }

        return CameraWaveDecision(
            motionCoverage = coverage,
            velocityRowsPerFrame = velocity,
            cumulativeDisplacementRows = accumDisplacement,
            strokeDurationMs = strokeDuration
        )
    }
}

/**
 * Maps destination portrait coordinates (`dstXFrac`, `dstYFrac` in `0..1`, where `dstYFrac = 0` is
 * physical top of the phone) into raw camera sensor buffer coordinates (`srcX`, `srcY`) for any
 * `SENSOR_ORIENTATION` (`0`, `90`, `180`, `270`).
 */
object FrontCameraOrientationMapper {
    fun mapToSource(
        dstXFrac: Float,
        dstYFrac: Float,
        srcWidth: Int,
        srcHeight: Int,
        sensorOrientationDegrees: Int
    ): Pair<Int, Int> {
        val maxSrcX = (srcWidth - 1).coerceAtLeast(0)
        val maxSrcY = (srcHeight - 1).coerceAtLeast(0)
        val u = dstXFrac.coerceIn(0f, 1f)
        val v = dstYFrac.coerceIn(0f, 1f)

        val (sxFrac, syFrac) = when (((sensorOrientationDegrees % 360) + 360) % 360) {
            90 -> v to (1f - u)
            180 -> (1f - u) to (1f - v)
            270 -> (1f - v) to u
            else -> u to v
        }

        val sx = (sxFrac * maxSrcX).toInt().coerceIn(0, maxSrcX)
        val sy = (syFrac * maxSrcY).toInt().coerceIn(0, maxSrcY)
        return sx to sy
    }
}
