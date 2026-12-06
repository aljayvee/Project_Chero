package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ProximityWaveDetectorTest {

    @Test
    fun `single valid wave emits SINGLE_WAVE after double-wave window expires`() {
        val detector = ProximityWaveDetector()

        val near = detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        assertEquals(WaveAction.NONE, near.action)

        val far = detector.onProximityChanged(isNear = false, timestampMs = 1220L)
        assertEquals(WaveAction.NONE, far.action)
        assertNotNull(far.confirmDelayMs)

        // Before window expires -> still waiting
        val earlyCheck = detector.onTimeoutCheck(timestampMs = 1500L)
        assertEquals(WaveAction.NONE, earlyCheck.action)

        // After 480ms window -> emits SINGLE_WAVE
        val confirmed = detector.onTimeoutCheck(timestampMs = 1710L)
        assertEquals(WaveAction.SINGLE_WAVE, confirmed.action)
    }

    @Test
    fun `double quick wave emits DOUBLE_WAVE immediately and cancels single wave`() {
        val detector = ProximityWaveDetector()

        // First wave (200ms)
        detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        detector.onProximityChanged(isNear = false, timestampMs = 1200L)

        // Second wave inside 480ms window
        detector.onProximityChanged(isNear = true, timestampMs = 1350L)
        val secondRelease = detector.onProximityChanged(isNear = false, timestampMs = 1520L)
        assertEquals(WaveAction.DOUBLE_WAVE, secondRelease.action)

        // Subsequent timeout check must NOT also fire SINGLE_WAVE
        val after = detector.onTimeoutCheck(timestampMs = 2500L)
        assertEquals(WaveAction.NONE, after.action)
    }

    @Test
    fun `ignores tiny flicker pulses and prolonged pocket or face covers`() {
        val detector = ProximityWaveDetector()

        // 25ms flicker -> ignored
        detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        val flicker = detector.onProximityChanged(isNear = false, timestampMs = 1025L)
        assertEquals(WaveAction.NONE, flicker.action)
        assertEquals(WaveAction.NONE, detector.onTimeoutCheck(2000L).action)

        // 1500ms pocket cover -> ignored
        detector.onProximityChanged(isNear = true, timestampMs = 3000L)
        val pocket = detector.onProximityChanged(isNear = false, timestampMs = 4500L)
        assertEquals(WaveAction.NONE, pocket.action)
        assertEquals(WaveAction.NONE, detector.onTimeoutCheck(6000L).action)
    }

    @Test
    fun `enforces cooldown after emitting wave action`() {
        val detector = ProximityWaveDetector()

        detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        detector.onProximityChanged(isNear = false, timestampMs = 1200L)
        assertEquals(WaveAction.SINGLE_WAVE, detector.onTimeoutCheck(1700L).action)

        // Wave immediately during 1200ms cooldown -> ignored
        detector.onProximityChanged(isNear = true, timestampMs = 2000L)
        detector.onProximityChanged(isNear = false, timestampMs = 2200L)
        assertEquals(WaveAction.NONE, detector.onTimeoutCheck(2800L).action)

        // Wave after cooldown ends -> works again
        detector.onProximityChanged(isNear = true, timestampMs = 3200L)
        detector.onProximityChanged(isNear = false, timestampMs = 3400L)
        assertEquals(WaveAction.SINGLE_WAVE, detector.onTimeoutCheck(3900L).action)
    }
}
