package com.chero.autoswipe.service

import com.chero.autoswipe.engine.OcrCadence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMemoryProfileTest {

    @Test
    fun `classifies 4GB RAM and low-ram devices into budget profile`() {
        // Typical 4GB budget phone reporting ~3.8 GB kernel RAM
        val fourGb = DeviceMemoryProfile.fromMetrics(
            totalRamBytes = 3_800_000_000L,
            isLowRamDevice = false
        )
        assertTrue(fourGb.isBudgetRamDevice)
        assertEquals(540, fourGb.ocrTargetWidthPx)
        assertEquals(5_000L, fourGb.ocrIdleIntervalMs)
        assertEquals(60_000L, fourGb.lowMemoryOcrCooldownMs)

        // Device flagged as lowRamDevice even with higher reported RAM
        val flaggedLowRam = DeviceMemoryProfile.fromMetrics(
            totalRamBytes = 6_000_000_000L,
            isLowRamDevice = true
        )
        assertTrue(flaggedLowRam.isBudgetRamDevice)
    }

    @Test
    fun `classifies 6GB and 8GB devices into standard profile`() {
        val sixGb = DeviceMemoryProfile.fromMetrics(
            totalRamBytes = 6_000_000_000L,
            isLowRamDevice = false
        )
        assertFalse(sixGb.isBudgetRamDevice)
        assertEquals(720, sixGb.ocrTargetWidthPx)
        assertEquals(3_500L, sixGb.ocrIdleIntervalMs)
    }

    @Test
    fun `gates OCR scans by 3-tier cadence on 4GB budget profile`() {
        val profile = DeviceMemoryProfile.BUDGET_4GB

        // Idle watching waits 5000ms
        assertFalse(
            OcrScanGate.shouldRunScan(
                nowMs = 4_900L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 0L,
                cadence = OcrCadence.IDLE_WATCHING,
                forceImmediate = false,
                profile = profile
            )
        )
        assertTrue(
            OcrScanGate.shouldRunScan(
                nowMs = 6_000L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 0L,
                cadence = OcrCadence.IDLE_WATCHING,
                forceImmediate = false,
                profile = profile
            )
        )

        // Ad context accelerates to 1850ms
        assertTrue(
            OcrScanGate.shouldRunScan(
                nowMs = 2_900L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 0L,
                cadence = OcrCadence.AD_CONTEXT,
                forceImmediate = false,
                profile = profile
            )
        )

        // Final countdown accelerates to 1050ms
        assertTrue(
            OcrScanGate.shouldRunScan(
                nowMs = 2_100L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 0L,
                cadence = OcrCadence.FAST_FINAL,
                forceImmediate = false,
                profile = profile
            )
        )
    }

    @Test
    fun `suppresses automatic OCR during low-memory cooldown while allowing manual capture`() {
        val profile = DeviceMemoryProfile.BUDGET_4GB

        // Automatic scan blocked during 60s cooldown
        assertFalse(
            OcrScanGate.shouldRunScan(
                nowMs = 20_000L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 70_000L,
                cadence = OcrCadence.FAST_FINAL,
                forceImmediate = false,
                profile = profile
            )
        )

        // Manual "Save Ad Text" capture still works during cooldown
        assertTrue(
            OcrScanGate.shouldRunScan(
                nowMs = 20_000L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 70_000L,
                cadence = OcrCadence.FAST_FINAL,
                forceImmediate = true,
                profile = profile
            )
        )

        // Automatic scan resumes once cooldown expires
        assertTrue(
            OcrScanGate.shouldRunScan(
                nowMs = 70_000L,
                lastCaptureTimeMs = 1_000L,
                lowMemoryCooldownUntilMs = 70_000L,
                cadence = OcrCadence.IDLE_WATCHING,
                forceImmediate = false,
                profile = profile
            )
        )
    }
}
