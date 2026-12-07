package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandMotionGatePolicyTest {

    private fun solidGrid(luma: Int): IntArray = IntArray(HandMotionGatePolicy.GRID_CELLS) { luma }

    @Test
    fun stillSceneSkipsMediaPipeAndDropsToLowPowerIdleCaptureRate() {
        val policy = HandMotionGatePolicy()
        val room = solidGrid(110)

        // First frame establishes baseline + warmup delay
        val d0 = policy.evaluateFrame(room, nowMs = 1_000L, lowMemoryMode = true, thermalTier = HandThermalTier.NORMAL)
        assertTrue(d0.shouldRunMl)
        assertEquals(HandMotionGatePolicy.AE_WARMUP_DELAY_MS, d0.nextCaptureDelayMs)

        // Finish AE warmup frames
        policy.evaluateFrame(room, nowMs = 1_100L, lowMemoryMode = true, thermalTier = HandThermalTier.NORMAL)
        policy.evaluateFrame(room, nowMs = 1_200L, lowMemoryMode = true, thermalTier = HandThermalTier.NORMAL)
        policy.evaluateFrame(room, nowMs = 1_300L, lowMemoryMode = true, thermalTier = HandThermalTier.NORMAL)

        // After initial motion window (> 2s) expires with static scene, MediaPipe is skipped and capture drops to 480ms
        val idle = policy.evaluateFrame(room, nowMs = 3_500L, lowMemoryMode = true, thermalTier = HandThermalTier.NORMAL)
        assertFalse(idle.motionDetected)
        assertFalse(idle.inActiveGear)
        // Safety heartbeat (3500 - 1300 = 2200ms) runs once, then next still frame skips ML completely
        assertTrue(idle.shouldRunMl)
        assertEquals(HandMotionGatePolicy.IDLE_DELAY_BUDGET_MS, idle.nextCaptureDelayMs)

        val idleSkip = policy.evaluateFrame(room, nowMs = 4_000L, lowMemoryMode = true, thermalTier = HandThermalTier.NORMAL)
        assertFalse(idleSkip.shouldRunMl)
        assertFalse(idleSkip.inActiveGear)
        assertEquals(HandMotionGatePolicy.IDLE_DELAY_BUDGET_MS, idleSkip.nextCaptureDelayMs)
    }

    @Test
    fun handEnteringPartialRegionImmediatelyWakesActiveGearAndMl() {
        val policy = HandMotionGatePolicy()
        val room = solidGrid(100)

        // Warmup + settle into idle
        for (i in 0 until 5) {
            policy.evaluateFrame(room, nowMs = 1_000L + i * 600L, lowMemoryMode = false, thermalTier = HandThermalTier.NORMAL)
        }
        val idle = policy.evaluateFrame(room, nowMs = 4_200L, lowMemoryMode = false, thermalTier = HandThermalTier.NORMAL)
        assertFalse(idle.inActiveGear)

        // Hand enters just ~10% of the frame (20 cells shift brightness by +40)
        val handEntering = room.copyOf()
        for (i in 0 until 20) {
            handEntering[i] = 140
        }
        val woke = policy.evaluateFrame(handEntering, nowMs = 4_650L, lowMemoryMode = false, thermalTier = HandThermalTier.NORMAL)
        assertTrue(woke.motionDetected)
        assertTrue(woke.inActiveGear)
        assertTrue(woke.shouldRunMl)
        assertEquals(HandMotionGatePolicy.ACTIVE_DELAY_NORMAL_MS, woke.nextCaptureDelayMs)
    }

    @Test
    fun thermalBackoffWidensCaptureIntervalsAsDeviceWarms() {
        val policy = HandMotionGatePolicy()
        val room = solidGrid(120)
        // Exhaust warmup
        for (i in 0 until 4) {
            policy.evaluateFrame(room, nowMs = 1_000L + i * 100L, lowMemoryMode = false, thermalTier = HandThermalTier.NORMAL)
        }

        val light = policy.evaluateFrame(room, nowMs = 4_000L, lowMemoryMode = false, thermalTier = HandThermalTier.LIGHT)
        assertEquals(HandMotionGatePolicy.IDLE_DELAY_LIGHT_MS, light.nextCaptureDelayMs)

        val moderate = policy.evaluateFrame(room, nowMs = 4_600L, lowMemoryMode = false, thermalTier = HandThermalTier.MODERATE)
        assertEquals(HandMotionGatePolicy.IDLE_DELAY_MODERATE_MS, moderate.nextCaptureDelayMs)

        val severe = policy.evaluateFrame(room, nowMs = 5_500L, lowMemoryMode = false, thermalTier = HandThermalTier.SEVERE)
        assertEquals(HandMotionGatePolicy.SEVERE_THERMAL_DELAY_MS, severe.nextCaptureDelayMs)
        assertFalse(severe.shouldRunMl)
    }
}
