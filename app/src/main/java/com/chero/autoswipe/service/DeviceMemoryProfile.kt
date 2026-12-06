package com.chero.autoswipe.service

import android.app.ActivityManager
import android.content.Context
import com.chero.autoswipe.engine.OcrCadence

/**
 * Memory-aware runtime tuning profile so Chero automatically stays lightweight on
 * 4GB RAM budget Android devices while preserving responsive ad detection.
 */
data class DeviceMemoryProfile(
    val isBudgetRamDevice: Boolean,
    val ocrTargetWidthPx: Int,
    val ocrIdleIntervalMs: Long,
    val ocrAdContextIntervalMs: Long,
    val ocrFastIntervalMs: Long,
    val ocrIdleUnloadDelayMs: Long,
    val lowMemoryOcrCooldownMs: Long
) {
    fun intervalForCadence(cadence: OcrCadence, forceImmediate: Boolean): Long {
        if (forceImmediate) return ocrFastIntervalMs
        return when (cadence) {
            OcrCadence.NONE -> Long.MAX_VALUE
            OcrCadence.FAST_FINAL -> ocrFastIntervalMs
            OcrCadence.AD_CONTEXT -> ocrAdContextIntervalMs
            OcrCadence.IDLE_WATCHING -> ocrIdleIntervalMs
        }
    }

    companion object {
        // 4GB RAM phones typically report ~3.5-4.2 GB usable kernel memory; 4.6 GB catches all 4GB models safely.
        const val LOW_RAM_TOTAL_BYTES: Long = 4_600_000_000L

        val BUDGET_4GB = DeviceMemoryProfile(
            isBudgetRamDevice = true,
            ocrTargetWidthPx = 540,
            ocrIdleIntervalMs = 5_000L,
            ocrAdContextIntervalMs = 1_850L,
            ocrFastIntervalMs = 1_050L,
            ocrIdleUnloadDelayMs = 15_000L,
            lowMemoryOcrCooldownMs = 60_000L
        )

        val STANDARD = DeviceMemoryProfile(
            isBudgetRamDevice = false,
            ocrTargetWidthPx = 720,
            ocrIdleIntervalMs = 3_500L,
            ocrAdContextIntervalMs = 1_850L,
            ocrFastIntervalMs = 1_050L,
            ocrIdleUnloadDelayMs = 20_000L,
            lowMemoryOcrCooldownMs = 45_000L
        )

        fun fromMetrics(totalRamBytes: Long, isLowRamDevice: Boolean): DeviceMemoryProfile {
            return if (isLowRamDevice || (totalRamBytes > 0L && totalRamBytes <= LOW_RAM_TOTAL_BYTES)) {
                BUDGET_4GB
            } else {
                STANDARD
            }
        }

        fun forContext(context: Context): DeviceMemoryProfile {
            return try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am == null) {
                    BUDGET_4GB
                } else {
                    val info = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(info)
                    fromMetrics(totalRamBytes = info.totalMem, isLowRamDevice = am.isLowRamDevice)
                }
            } catch (_: Throwable) {
                BUDGET_4GB
            }
        }
    }
}
