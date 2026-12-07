package com.chero.autoswipe.engine

enum class WaveAction {
    NONE,
    /** Swipe up (next video) emitted on a single quick wave (20ms .. 1199ms). */
    WAVE_SWIPE,
    /** Swipe down (previous video) emitted on a double quick wave or downward camera wave. */
    WAVE_SWIPE_DOWN,
    /** Cue emitted at 1200ms while still covered so the user knows to lift their hand to pause/resume. */
    HOLD_READY,
    /** Pause/resume toggle emitted on release after holding 1200ms .. 3000ms. */
    HOLD_TOGGLE_PAUSE,
    /** Emitted if a hold exceeds 3000ms (pocket or face-down cover) so any hold-ready cue is dismissed. */
    HOLD_CANCELLED
}

enum class WaveRejectionReason {
    TOO_FAST,
    HELD_TOO_LONG,
    COOLDOWN
}

data class WaveDecision(
    val action: WaveAction = WaveAction.NONE,
    val nextCheckDelayMs: Long? = null,
    val holdDurationMs: Long? = null,
    val rejectionReason: WaveRejectionReason? = null
)

/**
 * Pure-Kotlin deterministic hand-wave & hold detector.
 *
 * Rules:
 * - Quick wave (`20ms .. 1199ms`):
 *   - When [doubleWaveEnabled] is `false`: emits [WaveAction.WAVE_SWIPE] immediately on FAR (0ms lag).
 *   - When [doubleWaveEnabled] is `true`: waits up to [DOUBLE_WAVE_WINDOW_MS] for a second quick wave.
 *     - Second quick wave arrives -> emits [WaveAction.WAVE_SWIPE_DOWN] (previous video) immediately.
 *     - Window expires without a second wave -> emits [WaveAction.WAVE_SWIPE] (next video).
 * - Deliberate hold (`1200ms .. 3000ms`):
 *   - At `1200ms` while still NEAR -> emits [WaveAction.HOLD_READY] (visual + haptic/audio cue).
 *   - Released between `1200ms` and `3000ms` -> emits [WaveAction.HOLD_TOGGLE_PAUSE].
 * - Prolonged cover (`> 3000ms`): treated as pocket / face-down cover -> emits [WaveAction.HOLD_CANCELLED]
 *   if [WaveAction.HOLD_READY] was shown, then ignores until uncovered.
 * - Sub-20ms pulses are rejected as sensor flicker.
 * - Enforces [ACTION_COOLDOWN_MS] after any emitted action to prevent bounce double-triggers.
 */
class ProximityWaveDetector(
    private var doubleWaveEnabled: Boolean = false,
    private var tremorSafeEnabled: Boolean = false
) {

    companion object {
        const val MIN_WAVE_HOLD_MS = 30L
        const val TREMOR_SAFE_MIN_WAVE_HOLD_MS = 120L
        const val HOLD_PAUSE_MIN_MS = 1200L
        const val HOLD_PAUSE_MAX_MS = 3000L
        const val DOUBLE_WAVE_WINDOW_MS = 550L
        const val TREMOR_SAFE_DOUBLE_WAVE_WINDOW_MS = 750L
        const val ACTION_COOLDOWN_MS = 850L
        const val TREMOR_SAFE_ACTION_COOLDOWN_MS = 1500L
    }

    private fun effectiveMinWaveHoldMs(): Long =
        if (tremorSafeEnabled) TREMOR_SAFE_MIN_WAVE_HOLD_MS else MIN_WAVE_HOLD_MS

    private fun effectiveDoubleWaveWindowMs(): Long =
        if (tremorSafeEnabled) TREMOR_SAFE_DOUBLE_WAVE_WINDOW_MS else DOUBLE_WAVE_WINDOW_MS

    private fun effectiveActionCooldownMs(): Long =
        if (tremorSafeEnabled) TREMOR_SAFE_ACTION_COOLDOWN_MS else ACTION_COOLDOWN_MS

    fun setTremorSafe(enabled: Boolean) {
        tremorSafeEnabled = enabled
    }

    private var currentlyNear: Boolean = false
    private var nearStartedAtMs: Long = 0L
    private var holdReadyEmitted: Boolean = false
    private var ignoredCurrentCover: Boolean = false
    private var cooldownUntilMs: Long = 0L

    private var pendingSingleWaveReleaseMs: Long? = null
    private var pendingSingleWaveHoldMs: Long = 0L

    fun isCurrentlyNear(): Boolean = currentlyNear

    fun setDoubleWaveEnabled(enabled: Boolean) {
        if (doubleWaveEnabled == enabled) return
        doubleWaveEnabled = enabled
        if (!enabled) {
            pendingSingleWaveReleaseMs = null
            pendingSingleWaveHoldMs = 0L
        }
    }

    fun reset() {
        currentlyNear = false
        nearStartedAtMs = 0L
        holdReadyEmitted = false
        ignoredCurrentCover = false
        cooldownUntilMs = 0L
        pendingSingleWaveReleaseMs = null
        pendingSingleWaveHoldMs = 0L
    }

    fun onProximityChanged(isNear: Boolean, timestampMs: Long): WaveDecision {
        if (isNear) {
            if (currentlyNear) {
                return WaveDecision()
            }
            currentlyNear = true
            nearStartedAtMs = timestampMs
            holdReadyEmitted = false

            // Check if a pending first wave already expired before this new wave arrived
            val pendingRelease = pendingSingleWaveReleaseMs
            if (pendingRelease != null && timestampMs - pendingRelease > effectiveDoubleWaveWindowMs()) {
                pendingSingleWaveReleaseMs = null
                pendingSingleWaveHoldMs = 0L
            }

            if (timestampMs < cooldownUntilMs) {
                ignoredCurrentCover = true
                return WaveDecision(rejectionReason = WaveRejectionReason.COOLDOWN)
            }
            ignoredCurrentCover = false
            return WaveDecision(
                action = WaveAction.NONE,
                nextCheckDelayMs = HOLD_PAUSE_MIN_MS
            )
        }

        // Transitioned to FAR
        if (!currentlyNear) {
            return WaveDecision()
        }
        currentlyNear = false
        val holdDuration = (timestampMs - nearStartedAtMs).coerceAtLeast(0L)
        val wasHoldReady = holdReadyEmitted
        val wasIgnored = ignoredCurrentCover
        nearStartedAtMs = 0L
        holdReadyEmitted = false
        ignoredCurrentCover = false

        if (wasIgnored) {
            return WaveDecision(
                action = WaveAction.NONE,
                holdDurationMs = holdDuration,
                rejectionReason = if (timestampMs < cooldownUntilMs) WaveRejectionReason.COOLDOWN else null
            )
        }

        if (timestampMs < cooldownUntilMs) {
            return WaveDecision(
                action = WaveAction.NONE,
                holdDurationMs = holdDuration,
                rejectionReason = WaveRejectionReason.COOLDOWN
            )
        }

        if (holdDuration < effectiveMinWaveHoldMs()) {
            val pendingRelease = pendingSingleWaveReleaseMs
            val remaining = if (pendingRelease != null) {
                (effectiveDoubleWaveWindowMs() - (timestampMs - pendingRelease)).coerceAtLeast(1L)
            } else {
                null
            }
            return WaveDecision(
                action = WaveAction.NONE,
                nextCheckDelayMs = remaining,
                holdDurationMs = holdDuration,
                rejectionReason = WaveRejectionReason.TOO_FAST
            )
        }

        if (holdDuration < HOLD_PAUSE_MIN_MS) {
            val pendingRelease = pendingSingleWaveReleaseMs
            if (doubleWaveEnabled) {
                if (pendingRelease != null) {
                    // Second quick wave completes -> Swipe Down (Previous video)
                    pendingSingleWaveReleaseMs = null
                    pendingSingleWaveHoldMs = 0L
                    cooldownUntilMs = timestampMs + effectiveActionCooldownMs()
                    return WaveDecision(
                        action = WaveAction.WAVE_SWIPE_DOWN,
                        holdDurationMs = holdDuration
                    )
                }
                // First quick wave -> wait briefly for an optional second wave
                pendingSingleWaveReleaseMs = timestampMs
                pendingSingleWaveHoldMs = holdDuration
                return WaveDecision(
                    action = WaveAction.NONE,
                    nextCheckDelayMs = effectiveDoubleWaveWindowMs(),
                    holdDurationMs = holdDuration
                )
            }

            cooldownUntilMs = timestampMs + effectiveActionCooldownMs()
            return WaveDecision(
                action = WaveAction.WAVE_SWIPE,
                holdDurationMs = holdDuration
            )
        }

        // Deliberate hold always clears any pending single wave
        pendingSingleWaveReleaseMs = null
        pendingSingleWaveHoldMs = 0L

        if (holdDuration <= HOLD_PAUSE_MAX_MS) {
            cooldownUntilMs = timestampMs + effectiveActionCooldownMs()
            return WaveDecision(
                action = WaveAction.HOLD_TOGGLE_PAUSE,
                holdDurationMs = holdDuration
            )
        }

        return WaveDecision(
            action = if (wasHoldReady) WaveAction.HOLD_CANCELLED else WaveAction.NONE,
            holdDurationMs = holdDuration,
            rejectionReason = WaveRejectionReason.HELD_TOO_LONG
        )
    }

    fun onTimeoutCheck(timestampMs: Long): WaveDecision {
        // Case 1: Hand is currently FAR, checking whether a pending single wave should now fire
        if (!currentlyNear) {
            val pendingRelease = pendingSingleWaveReleaseMs ?: return WaveDecision()
            val waited = (timestampMs - pendingRelease).coerceAtLeast(0L)
            val doubleWindow = effectiveDoubleWaveWindowMs()
            if (waited < doubleWindow) {
                return WaveDecision(
                    action = WaveAction.NONE,
                    nextCheckDelayMs = (doubleWindow - waited).coerceAtLeast(1L)
                )
            }
            val firstHold = pendingSingleWaveHoldMs
            pendingSingleWaveReleaseMs = null
            pendingSingleWaveHoldMs = 0L
            cooldownUntilMs = timestampMs + effectiveActionCooldownMs()
            return WaveDecision(
                action = WaveAction.WAVE_SWIPE,
                holdDurationMs = firstHold
            )
        }

        // Case 2: Hand is currently NEAR, checking deliberate hold thresholds
        if (ignoredCurrentCover) {
            return WaveDecision()
        }
        val elapsed = (timestampMs - nearStartedAtMs).coerceAtLeast(0L)

        if (elapsed < HOLD_PAUSE_MIN_MS) {
            return WaveDecision(
                action = WaveAction.NONE,
                nextCheckDelayMs = (HOLD_PAUSE_MIN_MS - elapsed).coerceAtLeast(1L),
                holdDurationMs = elapsed
            )
        }

        // Once hold reaches 1200ms, cancel any pending single wave
        pendingSingleWaveReleaseMs = null
        pendingSingleWaveHoldMs = 0L

        if (elapsed <= HOLD_PAUSE_MAX_MS) {
            val remainingUntilCancel = (HOLD_PAUSE_MAX_MS - elapsed + 1L).coerceAtLeast(1L)
            if (!holdReadyEmitted) {
                holdReadyEmitted = true
                return WaveDecision(
                    action = WaveAction.HOLD_READY,
                    nextCheckDelayMs = remainingUntilCancel,
                    holdDurationMs = elapsed
                )
            }
            return WaveDecision(
                action = WaveAction.NONE,
                nextCheckDelayMs = remainingUntilCancel,
                holdDurationMs = elapsed
            )
        }

        // Held longer than HOLD_PAUSE_MAX_MS -> pocket or face-down cover
        val wasHoldReady = holdReadyEmitted
        holdReadyEmitted = false
        ignoredCurrentCover = true
        return WaveDecision(
            action = if (wasHoldReady) WaveAction.HOLD_CANCELLED else WaveAction.NONE,
            holdDurationMs = elapsed,
            rejectionReason = WaveRejectionReason.HELD_TOO_LONG
        )
    }
}
