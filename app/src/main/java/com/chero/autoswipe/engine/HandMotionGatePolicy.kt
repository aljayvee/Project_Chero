package com.chero.autoswipe.engine

import kotlin.math.abs

/**
 * Coarse thermal state mapped from Android [android.os.PowerManager.getCurrentThermalStatus]
 * so always-on camera pacing stays pure JVM and unit-testable.
 */
enum class HandThermalTier {
    NORMAL,
    LIGHT,
    MODERATE,
    SEVERE
}

data class MotionGateDecision(
    val shouldRunMl: Boolean,
    val motionDetected: Boolean,
    val inActiveGear: Boolean,
    val nextCaptureDelayMs: Long
)

/**
 * Pure-Kotlin power & thermal optimizer for Always-On headless Hand-Gesture Control:
 *
 * 1. **Zero-ML Luma Motion Gate**: Compares a tiny 16x12 (192-sample) Y-plane brightness grid
 *    between frames. When no hand is visible and the scene is still, skips YUV->RGB conversion,
 *    bitmap rotation, and all 4 MediaPipe neural models (with a slow periodic safety heartbeat).
 * 2. **Adaptive Single-Shot Capture Pacing**: Drives Camera2 `session.capture()` at ~2 fps while
 *    idle (cutting ISP throughput ~75-80% vs a 10 fps repeating stream) and instantly shifts into
 *    fast ~6.5-7 fps active tracking as soon as motion or a hand appears.
 * 3. **Thermal-Aware Backoff**: Automatically widens idle/active intervals if the device warms up.
 */
class HandMotionGatePolicy {

    companion object {
        const val GRID_W = 16
        const val GRID_H = 12
        const val GRID_CELLS = GRID_W * GRID_H

        const val CELL_DIFF_THRESHOLD = 12
        const val MEAN_DIFF_THRESHOLD = 5.5f
        const val MIN_CHANGED_CELLS = 14

        const val HAND_ACTIVE_HOLD_MS = 1_600L
        const val MOTION_ACTIVE_HOLD_MS = 2_000L

        const val AE_WARMUP_FRAMES = 4
        const val AE_WARMUP_DELAY_MS = 100L

        const val ACTIVE_DELAY_NORMAL_MS = 140L
        const val ACTIVE_DELAY_BUDGET_MS = 155L
        const val ACTIVE_DELAY_LIGHT_MS = 175L
        const val ACTIVE_DELAY_MODERATE_MS = 220L

        const val IDLE_DELAY_NORMAL_MS = 420L
        const val IDLE_DELAY_BUDGET_MS = 480L
        const val IDLE_DELAY_LIGHT_MS = 600L
        const val IDLE_DELAY_MODERATE_MS = 850L
        const val SEVERE_THERMAL_DELAY_MS = 1_800L

        const val SAFETY_HEARTBEAT_NORMAL_MS = 2_200L
        const val SAFETY_HEARTBEAT_WARM_MS = 3_200L
    }

    private var prevGrid: IntArray? = null
    private var motionActiveUntilMs: Long = 0L
    private var lastHandSeenMs: Long = 0L
    private var lastMlRunMs: Long = 0L
    private var warmupFramesLeft: Int = AE_WARMUP_FRAMES

    fun reset() {
        prevGrid = null
        motionActiveUntilMs = 0L
        lastHandSeenMs = 0L
        lastMlRunMs = 0L
        warmupFramesLeft = AE_WARMUP_FRAMES
    }

    fun noteHandDetected(nowMs: Long) {
        lastHandSeenMs = nowMs
    }

    /**
     * Evaluates a 192-cell luma grid (`0..255` per cell) and decides whether to run MediaPipe
     * inference on this frame and how long to wait before requesting the next Camera2 capture.
     */
    fun evaluateFrame(
        lumaGrid: IntArray,
        nowMs: Long,
        lowMemoryMode: Boolean,
        thermalTier: HandThermalTier
    ): MotionGateDecision {
        val isWarmup = warmupFramesLeft > 0
        if (warmupFramesLeft > 0) {
            warmupFramesLeft--
        }

        val previous = prevGrid
        var motionDetected = false
        if (previous != null && previous.size == GRID_CELLS && lumaGrid.size == GRID_CELLS) {
            var sumDiff = 0
            var changed = 0
            for (i in 0 until GRID_CELLS) {
                val d = abs(lumaGrid[i] - previous[i])
                sumDiff += d
                if (d >= CELL_DIFF_THRESHOLD) {
                    changed++
                }
            }
            val meanDiff = sumDiff.toFloat() / GRID_CELLS.toFloat()
            motionDetected = meanDiff >= MEAN_DIFF_THRESHOLD || changed >= MIN_CHANGED_CELLS
            lumaGrid.copyInto(previous)
        } else if (lumaGrid.size == GRID_CELLS) {
            prevGrid = lumaGrid.copyOf()
            // First frame establishes baseline and runs one initial check
            motionDetected = true
        }

        if (motionDetected) {
            motionActiveUntilMs = nowMs + MOTION_ACTIVE_HOLD_MS
        }

        val handRecentlySeen = lastHandSeenMs > 0L && (nowMs - lastHandSeenMs) <= HAND_ACTIVE_HOLD_MS
        val motionRecentlySeen = motionActiveUntilMs > 0L && nowMs <= motionActiveUntilMs
        val inActiveGear = handRecentlySeen || motionRecentlySeen

        val heartbeatMs = when (thermalTier) {
            HandThermalTier.NORMAL -> SAFETY_HEARTBEAT_NORMAL_MS
            HandThermalTier.LIGHT, HandThermalTier.MODERATE, HandThermalTier.SEVERE -> SAFETY_HEARTBEAT_WARM_MS
        }
        val heartbeatDue = lastMlRunMs == 0L || (nowMs - lastMlRunMs) >= heartbeatMs

        val shouldRunMl = when (thermalTier) {
            HandThermalTier.SEVERE -> handRecentlySeen || heartbeatDue
            else -> inActiveGear || heartbeatDue
        }
        if (shouldRunMl) {
            lastMlRunMs = nowMs
        }

        val nextDelayMs = when {
            thermalTier == HandThermalTier.SEVERE -> SEVERE_THERMAL_DELAY_MS
            isWarmup -> AE_WARMUP_DELAY_MS
            inActiveGear -> when (thermalTier) {
                HandThermalTier.NORMAL -> if (lowMemoryMode) ACTIVE_DELAY_BUDGET_MS else ACTIVE_DELAY_NORMAL_MS
                HandThermalTier.LIGHT -> ACTIVE_DELAY_LIGHT_MS
                HandThermalTier.MODERATE -> ACTIVE_DELAY_MODERATE_MS
                HandThermalTier.SEVERE -> SEVERE_THERMAL_DELAY_MS
            }
            else -> when (thermalTier) {
                HandThermalTier.NORMAL -> if (lowMemoryMode) IDLE_DELAY_BUDGET_MS else IDLE_DELAY_NORMAL_MS
                HandThermalTier.LIGHT -> IDLE_DELAY_LIGHT_MS
                HandThermalTier.MODERATE -> IDLE_DELAY_MODERATE_MS
                HandThermalTier.SEVERE -> SEVERE_THERMAL_DELAY_MS
            }
        }

        return MotionGateDecision(
            shouldRunMl = shouldRunMl,
            motionDetected = motionDetected,
            inActiveGear = inActiveGear,
            nextCaptureDelayMs = nextDelayMs
        )
    }
}
