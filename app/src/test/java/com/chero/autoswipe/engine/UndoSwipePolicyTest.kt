package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSwipePolicyTest {

    private val tiktokPkg = "com.ss.android.ugc.trill"
    private val settings = CheroSettings(
        postCountdownDelayMs = 800L,
        swipeCooldownMs = 4000L
    )

    private fun candidate(atMs: Long = 10_000L, trigger: SkipTriggerType = SkipTriggerType.COUNTDOWN) =
        UndoCandidate(swipedAtMs = atMs, reason = "Ad countdown finished", triggerType = trigger, packageName = tiktokPkg)

    // --- Policy ---

    @Test
    fun `only automatic swipe-ups are undoable`() {
        assertTrue(UndoSwipePolicy.isUndoableTrigger(SkipTriggerType.COUNTDOWN))
        assertTrue(UndoSwipePolicy.isUndoableTrigger(SkipTriggerType.INSTANT_AD))
        assertTrue(UndoSwipePolicy.isUndoableTrigger(SkipTriggerType.EPISODE_END))
        assertTrue(UndoSwipePolicy.isUndoableTrigger(SkipTriggerType.FIXED_TIMER))
        assertFalse(UndoSwipePolicy.isUndoableTrigger(SkipTriggerType.MANUAL_OR_WAVE))
        assertFalse(UndoSwipePolicy.isUndoableTrigger(SkipTriggerType.SKIP_BUTTON))
    }

    @Test
    fun `undo is available only inside the window and in the same app`() {
        val c = candidate(atMs = 10_000L)
        assertFalse(UndoSwipePolicy.canUndo(null, 10_500L, tiktokPkg))
        assertTrue(UndoSwipePolicy.canUndo(c, 10_000L, tiktokPkg))
        assertTrue(UndoSwipePolicy.canUndo(c, 10_000L + UndoSwipePolicy.UNDO_WINDOW_MS, tiktokPkg))
        assertFalse(UndoSwipePolicy.canUndo(c, 10_001L + UndoSwipePolicy.UNDO_WINDOW_MS, tiktokPkg))
        assertFalse(UndoSwipePolicy.canUndo(c, 9_000L, tiktokPkg))
        assertFalse(UndoSwipePolicy.canUndo(c, 11_000L, "com.instagram.android"))
        assertTrue(UndoSwipePolicy.canUndo(c, 11_000L, ""))
    }

    @Test
    fun `scrolls right after Chero's own swipe do not cancel the undo`() {
        val c = candidate(atMs = 10_000L)
        assertFalse(UndoSwipePolicy.shouldInvalidateOnUserScroll(null, 20_000L))
        assertFalse(UndoSwipePolicy.shouldInvalidateOnUserScroll(c, 10_000L + UndoSwipePolicy.SELF_SCROLL_GRACE_MS))
        assertTrue(UndoSwipePolicy.shouldInvalidateOnUserScroll(c, 10_001L + UndoSwipePolicy.SELF_SCROLL_GRACE_MS))
    }

    // --- Engine hold after undo ---

    private fun obs(t: Long, texts: List<String>, scrolled: Boolean = false) =
        ScreenObservation(t, tiktokPkg, texts, "Accessibility", userScrolledSinceLastScan = scrolled)

    /** Drives a countdown ad to the point where the engine swipes up, returning the swipe time. */
    private fun swipeThroughAd(sm: AdCountdownStateMachine): Long {
        sm.onObservation(obs(1000L, listOf("Sponsored", "2s")), settings)
        sm.onObservation(obs(2000L, listOf("Sponsored", "1s")), settings)
        sm.onObservation(obs(2600L, listOf("Sponsored")), settings)
        val swiped = sm.onObservation(obs(3500L, listOf("Sponsored")), settings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
        return 3500L
    }

    @Test
    fun `after undo the engine holds on the same ad cues instead of swiping again`() {
        val sm = AdCountdownStateMachine()
        swipeThroughAd(sm)

        // User taps Undo at 5s; Chero swipes back to the same screen
        sm.holdAfterUndo(5000L)
        assertTrue(sm.isUndoHoldActive)

        // Same cues that caused the skip, well past the old cooldown: still no action
        for (t in listOf(5500L, 9000L, 20_000L, 60_000L)) {
            val d = sm.onObservation(obs(t, listOf("Sponsored", "Swipe up to continue")), settings)
            assertEquals(EngineAction.NONE, d.action)
            assertEquals(EnginePhase.USER_INTERACTING, d.phase)
        }
    }

    @Test
    fun `scroll events from the undo swipe itself do not release the hold`() {
        val sm = AdCountdownStateMachine()
        sm.holdAfterUndo(5000L)
        val d = sm.onObservation(obs(5800L, listOf("Like"), scrolled = true), settings)
        assertEquals(EnginePhase.USER_INTERACTING, d.phase)
        assertTrue(sm.isUndoHoldActive)
    }

    @Test
    fun `hold ends when the user swipes to another video`() {
        val sm = AdCountdownStateMachine()
        sm.holdAfterUndo(5000L)
        sm.onObservation(obs(6000L, listOf("Like")), settings)

        val released = sm.onObservation(obs(30_000L, listOf("Like"), scrolled = true), settings)
        assertEquals(EnginePhase.WATCHING, released.phase)
        assertEquals(EngineAction.NONE, released.action)
        assertNotNull(released.logMessage)
        assertFalse(sm.isUndoHoldActive)

        // Normal detection works again on the next ad
        val d = sm.onObservation(obs(31_000L, listOf("Sponsored", "3s")), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)
    }

    @Test
    fun `hold times out after the maximum hold`() {
        val sm = AdCountdownStateMachine()
        sm.holdAfterUndo(5000L)
        val still = sm.onObservation(obs(5000L + AdCountdownStateMachine.UNDO_HOLD_MAX_MS - 1, listOf("Like")), settings)
        assertEquals(EnginePhase.USER_INTERACTING, still.phase)

        val released = sm.onObservation(obs(5000L + AdCountdownStateMachine.UNDO_HOLD_MAX_MS, listOf("Like")), settings)
        assertEquals(EnginePhase.WATCHING, released.phase)
        assertFalse(sm.isUndoHoldActive)
    }

    @Test
    fun `hold also blocks fixed timer swipes`() {
        val sm = AdCountdownStateMachine()
        val fixed = settings.copy(detectionMode = DetectionMode.FIXED_TIMER, fixedIntervalSeconds = 5)
        sm.holdAfterUndo(1000L)
        for (t in 1000L..40_000L step 1000L) {
            val d = sm.onObservation(obs(t, listOf("Like")), fixed)
            assertEquals(EngineAction.NONE, d.action)
        }
    }

    @Test
    fun `releasing the hold clears it`() {
        val sm = AdCountdownStateMachine()
        sm.holdAfterUndo(5000L)
        sm.releaseUndoHold()
        assertFalse(sm.isUndoHoldActive)
    }

    @Test
    fun `hold survives a short trip to Chero and still blocks the same cues on return`() {
        val sm = AdCountdownStateMachine()
        swipeThroughAd(sm)
        sm.holdAfterUndo(5000L)

        // User opens Chero to add a Never-skip word, then comes back
        val away = sm.onObservation(ScreenObservation(7000L, "com.chero.autoswipe", listOf("Activity"), "Accessibility"), settings)
        assertEquals(EnginePhase.WAITING_FOR_APP, away.phase)
        assertTrue(sm.isUndoHoldActive)

        val back = sm.onObservation(obs(40_000L, listOf("Sponsored", "Swipe up to continue")), settings)
        assertEquals(EngineAction.NONE, back.action)
        assertEquals(EnginePhase.USER_INTERACTING, back.phase)
    }

    @Test
    fun `hold that expired while away is not restored`() {
        val sm = AdCountdownStateMachine()
        sm.holdAfterUndo(5000L)
        sm.onObservation(
            ScreenObservation(5000L + AdCountdownStateMachine.UNDO_HOLD_MAX_MS + 1, "com.android.launcher", listOf("Home"), "Accessibility"),
            settings
        )
        assertFalse(sm.isUndoHoldActive)
    }

    @Test
    fun `pausing clears the hold`() {
        val sm = AdCountdownStateMachine()
        sm.holdAfterUndo(5000L)
        sm.onObservation(obs(6000L, listOf("Like")), settings.copy(monitoringEnabled = false))
        assertFalse(sm.isUndoHoldActive)
    }
}
