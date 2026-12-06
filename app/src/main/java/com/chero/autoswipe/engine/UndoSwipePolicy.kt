package com.chero.autoswipe.engine

import com.chero.autoswipe.data.SkipTriggerType

/**
 * The most recent automatic swipe-up that the user may still take back.
 */
data class UndoCandidate(
    val swipedAtMs: Long,
    val reason: String,
    val triggerType: SkipTriggerType,
    val packageName: String
)

/**
 * Pure rules for the "Undo last skip" action shown on the floating pill after an automatic swipe.
 */
object UndoSwipePolicy {
    /** How long the Undo button stays on screen after an automatic swipe. */
    const val UNDO_WINDOW_MS = 6_000L

    /**
     * Scroll events that arrive this soon after Chero's own swipe are the target app still
     * settling from that swipe, not the user moving on, so they must not cancel the undo.
     */
    const val SELF_SCROLL_GRACE_MS = 1_500L

    /** How long "Never skip…" stays on the pill after a successful undo. */
    const val NEVER_SKIP_OFFER_MS = 12_000L

    /**
     * Only Chero's own automatic swipe-ups can be undone. Manual / hand-wave swipes were intended
     * by the user, and skip-button taps are not a swipe that a swipe-down can reverse.
     */
    fun isUndoableTrigger(triggerType: SkipTriggerType): Boolean {
        return triggerType != SkipTriggerType.MANUAL_OR_WAVE &&
            triggerType != SkipTriggerType.SKIP_BUTTON
    }

    fun canUndo(candidate: UndoCandidate?, nowMs: Long, currentPackage: String): Boolean {
        if (candidate == null) return false
        val age = nowMs - candidate.swipedAtMs
        if (age !in 0L..UNDO_WINDOW_MS) return false
        return currentPackage.isEmpty() || currentPackage == candidate.packageName
    }

    /** A user scroll after the grace period means they moved on, so "go back one" no longer applies. */
    fun shouldInvalidateOnUserScroll(candidate: UndoCandidate?, nowMs: Long): Boolean {
        if (candidate == null) return false
        return isPastSelfScrollGrace(candidate.swipedAtMs, nowMs)
    }

    /** True once a scroll at [nowMs] can no longer be the tail of Chero's own gesture at [gestureAtMs]. */
    fun isPastSelfScrollGrace(gestureAtMs: Long, nowMs: Long): Boolean {
        return nowMs - gestureAtMs > SELF_SCROLL_GRACE_MS
    }
}
