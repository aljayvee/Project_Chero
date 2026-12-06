package com.chero.autoswipe.service

import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingPillPolicyTest {

    @Test
    fun `hides pill when floating button is disabled or quick menu is open`() {
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = false,
                accessibilityButtonAvailable = false,
                onlyShowPillInTargetApp = false,
                inTargetApp = true,
                phase = EnginePhase.WATCHING
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = true,
                showFloatingPill = true,
                accessibilityButtonAvailable = false,
                onlyShowPillInTargetApp = false,
                inTargetApp = true,
                phase = EnginePhase.COUNTDOWN_ACTIVE
            )
        )
    }

    @Test
    fun `respects onlyShowPillInTargetApp in fallback pill mode`() {
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = false,
                onlyShowPillInTargetApp = true,
                inTargetApp = false,
                phase = EnginePhase.WAITING_FOR_APP
            )
        )
        assertTrue(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = false,
                onlyShowPillInTargetApp = false,
                inTargetApp = false,
                phase = EnginePhase.WAITING_FOR_APP
            )
        )
        assertTrue(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = false,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.WATCHING
            )
        )
    }

    @Test
    fun `shows pill only during active ad phases when accessibility shortcut is active`() {
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.WATCHING
            )
        )
        assertTrue(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.COUNTDOWN_ACTIVE
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = false,
                phase = EnginePhase.COOLDOWN
            )
        )
    }

    @Test
    fun `dims pill only while watching when enabled and not interacting`() {
        assertTrue(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.WATCHING,
                isExpanded = false,
                isDragging = false
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = false,
                phase = EnginePhase.WATCHING,
                isExpanded = false,
                isDragging = false
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.COUNTDOWN_ACTIVE,
                isExpanded = false,
                isDragging = false
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.WATCHING,
                isExpanded = true,
                isDragging = false
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.WATCHING,
                isExpanded = false,
                isDragging = true
            )
        )
    }

    @Test
    fun `distinguishes Timed Swipe countdown labels from Ad countdown labels`() {
        assertEquals(
            "Swipe · 29s",
            FloatingPillPolicy.pillLabel(EnginePhase.COUNTDOWN_ACTIVE, 29, DetectionMode.FIXED_TIMER)
        )
        assertEquals(
            "Ad · 12s",
            FloatingPillPolicy.pillLabel(EnginePhase.COUNTDOWN_ACTIVE, 12, DetectionMode.SMART_AD_COUNTDOWN)
        )
        assertEquals(
            "Next swipe: 29s",
            FloatingPillPolicy.menuStatusLabel(EnginePhase.COUNTDOWN_ACTIVE, 29, DetectionMode.FIXED_TIMER)
        )
        assertEquals(
            "Ad timer: 12s",
            FloatingPillPolicy.menuStatusLabel(EnginePhase.COUNTDOWN_ACTIVE, 12, DetectionMode.SMART_AD_COUNTDOWN)
        )
    }

    @Test
    fun `renders calm holding labels and dims pill during USER_INTERACTING`() {
        assertEquals(
            "Chero · Holding",
            FloatingPillPolicy.pillLabel(EnginePhase.USER_INTERACTING, null, DetectionMode.SMART_AD_COUNTDOWN)
        )
        assertEquals(
            "Paused while interacting",
            FloatingPillPolicy.menuStatusLabel(EnginePhase.USER_INTERACTING, null, DetectionMode.SMART_AD_COUNTDOWN)
        )
        assertTrue(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.USER_INTERACTING,
                isExpanded = false,
                isDragging = false
            )
        )
    }

    @Test
    fun `renders episode mode labels cleanly in pill and quick menu`() {
        assertEquals(
            "Chero · Auto-Ep",
            FloatingPillPolicy.pillLabel(EnginePhase.WATCHING, null, DetectionMode.ADS_AND_EPISODES)
        )
        assertEquals(
            "Next ep...",
            FloatingPillPolicy.pillLabel(EnginePhase.SETTLING, null, DetectionMode.ADS_AND_EPISODES, isEpisodeAction = true)
        )
        assertEquals(
            "Watching ads & episodes",
            FloatingPillPolicy.menuStatusLabel(EnginePhase.WATCHING, null, DetectionMode.ADS_AND_EPISODES)
        )
        assertEquals(
            "Advancing episode...",
            FloatingPillPolicy.menuStatusLabel(EnginePhase.SETTLING, null, DetectionMode.ADS_AND_EPISODES, isEpisodeAction = true)
        )
        assertEquals(
            "Holding auto-next",
            FloatingPillPolicy.menuStatusLabel(EnginePhase.USER_INTERACTING, null, DetectionMode.ADS_AND_EPISODES)
        )
    }

    @Test
    fun `keeps pill visible and bright while undo is offered in the target app`() {
        // Accessibility-shortcut mode normally hides the pill once the ad phase is over
        assertTrue(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.WATCHING,
                actionOffered = true
            )
        )
        // ...but never outside the target app, over the quick menu, or when the user turned the pill off
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = false,
                phase = EnginePhase.WAITING_FOR_APP,
                actionOffered = true
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = true,
                showFloatingPill = true,
                accessibilityButtonAvailable = true,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.WATCHING,
                actionOffered = true
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldShowPill(
                isMenuAttached = false,
                showFloatingPill = false,
                accessibilityButtonAvailable = false,
                onlyShowPillInTargetApp = true,
                inTargetApp = true,
                phase = EnginePhase.WATCHING,
                actionOffered = true
            )
        )
        assertFalse(
            FloatingPillPolicy.shouldDimPill(
                dimPillWhileWatching = true,
                phase = EnginePhase.WATCHING,
                isExpanded = false,
                isDragging = false,
                actionOffered = true
            )
        )
    }

    @Test
    fun `renders Tap-Only and Ad-Muted labels cleanly in pill and quick menu`() {
        assertEquals(
            "Chero · Tap Only",
            FloatingPillPolicy.pillLabel(
                EnginePhase.WATCHING,
                null,
                DetectionMode.ADS_AND_EPISODES,
                activeAppProfile = AppActionProfile.TAP_ONLY
            )
        )
        assertEquals(
            "Ad · Muted",
            FloatingPillPolicy.pillLabel(
                EnginePhase.WATCHING,
                null,
                DetectionMode.SMART_AD_COUNTDOWN,
                activeAppProfile = AppActionProfile.TAP_ONLY,
                isAdMuted = true
            )
        )
        assertEquals(
            "Watching (Tap Skip Only)",
            FloatingPillPolicy.menuStatusLabel(
                EnginePhase.WATCHING,
                null,
                DetectionMode.SMART_AD_COUNTDOWN,
                activeAppProfile = AppActionProfile.TAP_ONLY
            )
        )
        assertEquals(
            "Ad muted (waiting for Skip)",
            FloatingPillPolicy.menuStatusLabel(
                EnginePhase.WATCHING,
                null,
                DetectionMode.SMART_AD_COUNTDOWN,
                activeAppProfile = AppActionProfile.TAP_ONLY,
                isAdMuted = true
            )
        )
    }
}
