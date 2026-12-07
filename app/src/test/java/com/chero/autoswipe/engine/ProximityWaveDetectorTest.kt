package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProximityWaveDetectorTest {

    @Test
    fun `quick wave emits WAVE_SWIPE immediately on release with zero confirmation delay`() {
        val detector = ProximityWaveDetector()

        val near = detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        assertEquals(WaveAction.NONE, near.action)
        assertEquals(ProximityWaveDetector.HOLD_PAUSE_MIN_MS, near.nextCheckDelayMs)

        // Brisk 65ms wave fires immediately on FAR
        val briskRelease = detector.onProximityChanged(isNear = false, timestampMs = 1065L)
        assertEquals(WaveAction.WAVE_SWIPE, briskRelease.action)
        assertNull(briskRelease.nextCheckDelayMs)
        assertEquals(65L, briskRelease.holdDurationMs)

        // After 1100ms cooldown, moderate 550ms wave also fires immediately on FAR
        detector.onProximityChanged(isNear = true, timestampMs = 2300L)
        val moderateRelease = detector.onProximityChanged(isNear = false, timestampMs = 2850L)
        assertEquals(WaveAction.WAVE_SWIPE, moderateRelease.action)
        assertNull(moderateRelease.nextCheckDelayMs)
    }

    @Test
    fun `hold reaching 1200ms emits HOLD_READY cue and release before 3000ms emits HOLD_TOGGLE_PAUSE`() {
        val detector = ProximityWaveDetector()

        detector.onProximityChanged(isNear = true, timestampMs = 1000L)

        // Still under 1200ms -> keeps waiting
        val early = detector.onTimeoutCheck(timestampMs = 1900L)
        assertEquals(WaveAction.NONE, early.action)
        assertEquals(300L, early.nextCheckDelayMs)

        // At 1200ms -> emits HOLD_READY cue and schedules pocket-cover cancel timer
        val ready = detector.onTimeoutCheck(timestampMs = 2200L)
        assertEquals(WaveAction.HOLD_READY, ready.action)
        assertNotNull(ready.nextCheckDelayMs)

        // Lifting hand at 1650ms -> toggles pause/resume immediately
        val release = detector.onProximityChanged(isNear = false, timestampMs = 2650L)
        assertEquals(WaveAction.HOLD_TOGGLE_PAUSE, release.action)
        assertEquals(1650L, release.holdDurationMs)
    }

    @Test
    fun `ignores sub-20ms sensor flicker and cancels prolonged pocket covers over 3000ms`() {
        val detector = ProximityWaveDetector()

        // 12ms flicker -> rejected as TOO_FAST
        detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        val flicker = detector.onProximityChanged(isNear = false, timestampMs = 1012L)
        assertEquals(WaveAction.NONE, flicker.action)
        assertEquals(WaveRejectionReason.TOO_FAST, flicker.rejectionReason)

        // Pocket cover: hits HOLD_READY at 1200ms, then cancelled after 3000ms
        detector.onProximityChanged(isNear = true, timestampMs = 3000L)
        assertEquals(WaveAction.HOLD_READY, detector.onTimeoutCheck(4200L).action)
        val cancelled = detector.onTimeoutCheck(6050L)
        assertEquals(WaveAction.HOLD_CANCELLED, cancelled.action)
        assertEquals(WaveRejectionReason.HELD_TOO_LONG, cancelled.rejectionReason)

        // Uncovering later must NOT fire swipe or pause
        val uncover = detector.onProximityChanged(isNear = false, timestampMs = 9000L)
        assertEquals(WaveAction.NONE, uncover.action)
    }

    @Test
    fun `enforces 750ms cooldown after wave action including covers starting during cooldown`() {
        val detector = ProximityWaveDetector()

        detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        val first = detector.onProximityChanged(isNear = false, timestampMs = 1150L)
        assertEquals(WaveAction.WAVE_SWIPE, first.action)

        // Wave starting inside 850ms cooldown (ends at 2000L) -> ignored even if released after 2000L
        val nearDuringCooldown = detector.onProximityChanged(isNear = true, timestampMs = 1750L)
        assertEquals(WaveRejectionReason.COOLDOWN, nearDuringCooldown.rejectionReason)
        val releaseAfterCooldown = detector.onProximityChanged(isNear = false, timestampMs = 2050L)
        assertEquals(WaveAction.NONE, releaseAfterCooldown.action)

        // Fresh wave after cooldown -> succeeds immediately
        detector.onProximityChanged(isNear = true, timestampMs = 2200L)
        val second = detector.onProximityChanged(isNear = false, timestampMs = 2380L)
        assertEquals(WaveAction.WAVE_SWIPE, second.action)
    }

    @Test
    fun `double wave mode emits WAVE_SWIPE_DOWN on two quick waves and WAVE_SWIPE after window expires`() {
        val detector = ProximityWaveDetector(doubleWaveEnabled = true)

        // Single wave -> waits for DOUBLE_WAVE_WINDOW_MS before firing WAVE_SWIPE
        detector.onProximityChanged(isNear = true, timestampMs = 1000L)
        val firstRelease = detector.onProximityChanged(isNear = false, timestampMs = 1120L)
        assertEquals(WaveAction.NONE, firstRelease.action)
        assertEquals(ProximityWaveDetector.DOUBLE_WAVE_WINDOW_MS, firstRelease.nextCheckDelayMs)

        // Window expires without second wave -> emits WAVE_SWIPE
        val timeout = detector.onTimeoutCheck(timestampMs = 1120L + ProximityWaveDetector.DOUBLE_WAVE_WINDOW_MS)
        assertEquals(WaveAction.WAVE_SWIPE, timeout.action)
        assertEquals(120L, timeout.holdDurationMs)

        // After cooldown, two quick waves within 380ms -> emits WAVE_SWIPE_DOWN immediately
        detector.onProximityChanged(isNear = true, timestampMs = 3000L)
        val wave1 = detector.onProximityChanged(isNear = false, timestampMs = 3110L)
        assertEquals(WaveAction.NONE, wave1.action)

        detector.onProximityChanged(isNear = true, timestampMs = 3260L)
        val wave2 = detector.onProximityChanged(isNear = false, timestampMs = 3380L)
        assertEquals(WaveAction.WAVE_SWIPE_DOWN, wave2.action)
        assertNull(wave2.nextCheckDelayMs)
    }
}
