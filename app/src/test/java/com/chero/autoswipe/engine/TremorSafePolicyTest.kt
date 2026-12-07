package com.chero.autoswipe.engine

import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.service.FloatingPillPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TremorSafePolicyTest {

    @Test
    fun touchGuardFiltersBriefBrushAndRapidDoubleTap() {
        val guard = OverlayTouchGuard()

        // Accidental 90ms brush rejected when 250ms hold required
        val brief = guard.evaluateTap(
            downAtMs = 1_000L,
            upAtMs = 1_090L,
            movedOffTarget = false,
            holdRequiredMs = 250L,
            debounceMs = 600L
        )
        assertFalse(brief.accepted)
        assertEquals(TouchGuardRejection.TOO_BRIEF, brief.rejection)

        // Steady 280ms hold accepted
        val steady = guard.evaluateTap(
            downAtMs = 1_500L,
            upAtMs = 1_780L,
            movedOffTarget = false,
            holdRequiredMs = 250L,
            debounceMs = 600L
        )
        assertTrue(steady.accepted)
        assertEquals(TouchGuardRejection.NONE, steady.rejection)

        // Tremor double-tap 300ms later rejected by 600ms debounce
        val bounce = guard.evaluateTap(
            downAtMs = 1_820L,
            upAtMs = 2_100L,
            movedOffTarget = false,
            holdRequiredMs = 250L,
            debounceMs = 600L
        )
        assertFalse(bounce.accepted)
        assertEquals(TouchGuardRejection.DEBOUNCE, bounce.rejection)

        // Deliberate press after debounce window accepted
        val next = guard.evaluateTap(
            downAtMs = 2_200L,
            upAtMs = 2_480L,
            movedOffTarget = false,
            holdRequiredMs = 250L,
            debounceMs = 600L
        )
        assertTrue(next.accepted)
    }

    @Test
    fun touchGuardRejectsMovedOffTarget() {
        val guard = OverlayTouchGuard()
        val result = guard.evaluateTap(
            downAtMs = 1_000L,
            upAtMs = 1_400L,
            movedOffTarget = true,
            holdRequiredMs = 0L,
            debounceMs = 0L
        )
        assertFalse(result.accepted)
        assertEquals(TouchGuardRejection.MOVED_OFF_TARGET, result.rejection)
    }

    @Test
    fun tremorSafeProximityWaveRejectsFlutterAndExtendsCooldown() {
        val detector = ProximityWaveDetector(doubleWaveEnabled = false, tremorSafeEnabled = true)

        // 80ms flutter (would pass normal 30ms threshold) is rejected in tremor-safe mode (120ms min)
        detector.onProximityChanged(isNear = true, timestampMs = 1_000L)
        val flutter = detector.onProximityChanged(isNear = false, timestampMs = 1_080L)
        assertEquals(WaveAction.NONE, flutter.action)
        assertEquals(WaveRejectionReason.TOO_FAST, flutter.rejectionReason)

        // Deliberate 180ms wave triggers swipe
        detector.onProximityChanged(isNear = true, timestampMs = 1_300L)
        val deliberate = detector.onProximityChanged(isNear = false, timestampMs = 1_480L)
        assertEquals(WaveAction.WAVE_SWIPE, deliberate.action)

        // Follow-up wave 1000ms later is still inside 1500ms tremor-safe cooldown
        val blocked = detector.onProximityChanged(isNear = true, timestampMs = 2_480L)
        assertEquals(WaveRejectionReason.COOLDOWN, blocked.rejectionReason)
        detector.onProximityChanged(isNear = false, timestampMs = 2_680L)

        // Wave after 1500ms cooldown succeeds
        detector.onProximityChanged(isNear = true, timestampMs = 3_050L)
        val allowed = detector.onProximityChanged(isNear = false, timestampMs = 3_230L)
        assertEquals(WaveAction.WAVE_SWIPE, allowed.action)
    }

    @Test
    fun tremorSafeCameraWaveRequiresLargerStrokeAndLongerCooldown() {
        val detector = CameraDirectionalWaveDetector(tremorSafeEnabled = true)

        fun bandFrame(centerRow: Int): IntArray {
            val frame = IntArray(detector.width * detector.height) { 20 }
            for (y in (centerRow - 2)..(centerRow + 2)) {
                if (y in 0 until detector.height) {
                    for (x in 4 until (detector.width - 4)) {
                        frame[y * detector.width + x] = 220
                    }
                }
            }
            return frame
        }

        // Small 2-frame tremor jitter (4 rows total, which triggers in normal mode) is ignored in tremor-safe mode
        detector.onFrame(bandFrame(20), 1_000L)
        detector.onFrame(bandFrame(18), 1_070L)
        val smallStroke = detector.onFrame(bandFrame(16), 1_140L)
        assertEquals(CameraWaveDirection.NONE, smallStroke.direction)

        // Continuing a deliberate 3-frame upward stroke (>= 6 rows total) triggers UP
        val fullStroke = detector.onFrame(bandFrame(13), 1_210L)
        assertEquals(CameraWaveDirection.UP, fullStroke.direction)

        // Inside 1600ms tremor-safe cooldown
        val inCooldown = detector.onFrame(bandFrame(10), 2_400L)
        assertTrue(inCooldown.inCooldown)
        assertEquals(CameraWaveDirection.NONE, inCooldown.direction)
    }

    @Test
    fun assistiveTouchDockStaysVisibleAndNeverDimsWhileWatching() {
        assertTrue(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.WATCHING,
                actionOffered = false,
                assistiveTouchDockEnabled = true
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.WATCHING,
                isExpanded = false,
                isDragging = false,
                actionOffered = false,
                assistiveTouchDockEnabled = true
            )
        )
    }
}
