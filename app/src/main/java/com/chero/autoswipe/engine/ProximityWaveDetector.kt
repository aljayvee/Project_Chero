package com.chero.autoswipe.engine

enum class WaveAction {
    NONE,
    SINGLE_WAVE,
    DOUBLE_WAVE
}

data class WaveDecision(
    val action: WaveAction = WaveAction.NONE,
    val confirmDelayMs: Long? = null
)

/**
 * Pure-Kotlin deterministic proximity hand-wave detector.
 *
 * Rules:
 * - A valid wave is a NEAR -> FAR pulse lasting between [MIN_WAVE_HOLD_MS] and [MAX_WAVE_HOLD_MS].
 *   This rejects brief sensor glitches (< 60ms) and pocket/face covers (> 900ms).
 * - After a valid first wave, waits [DOUBLE_WAVE_WINDOW_MS]:
 *   - If a second valid wave finishes within the window -> emits [WaveAction.DOUBLE_WAVE] (Pause/Resume).
 *   - If the window expires with no second wave -> emits [WaveAction.SINGLE_WAVE] (Swipe Up).
 * - Enforces [ACTION_COOLDOWN_MS] after any emitted action to prevent double-triggers.
 */
class ProximityWaveDetector {

    companion object {
        const val MIN_WAVE_HOLD_MS = 60L
        const val MAX_WAVE_HOLD_MS = 900L
        const val DOUBLE_WAVE_WINDOW_MS = 480L
        const val ACTION_COOLDOWN_MS = 1200L
    }

    private var currentlyNear: Boolean = false
    private var nearStartedAtMs: Long = 0L
    private var firstWaveFinishedAtMs: Long? = null
    private var cooldownUntilMs: Long = 0L

    fun reset() {
        currentlyNear = false
        nearStartedAtMs = 0L
        firstWaveFinishedAtMs = null
        cooldownUntilMs = 0L
    }

    fun onProximityChanged(isNear: Boolean, timestampMs: Long): WaveDecision {
        // Ignore transitions during post-action cooldown, while still tracking physical near state
        if (timestampMs < cooldownUntilMs) {
            currentlyNear = isNear
            nearStartedAtMs = if (isNear) timestampMs else 0L
            firstWaveFinishedAtMs = null
            return WaveDecision()
        }

        if (isNear) {
            if (!currentlyNear) {
                currentlyNear = true
                nearStartedAtMs = timestampMs
            }
            return WaveDecision()
        }

        // Transitioned to FAR
        if (!currentlyNear) {
            return WaveDecision()
        }
        currentlyNear = false
        val holdDuration = timestampMs - nearStartedAtMs
        nearStartedAtMs = 0L

        // Reject flicker or prolonged pocket/face cover
        if (holdDuration < MIN_WAVE_HOLD_MS || holdDuration > MAX_WAVE_HOLD_MS) {
            // If a prolonged cover happened while waiting for a second wave, cancel the pending first wave
            if (holdDuration > MAX_WAVE_HOLD_MS) {
                firstWaveFinishedAtMs = null
            }
            return WaveDecision()
        }

        val previousWaveEnd = firstWaveFinishedAtMs
        if (previousWaveEnd != null && (timestampMs - previousWaveEnd) <= DOUBLE_WAVE_WINDOW_MS) {
            firstWaveFinishedAtMs = null
            cooldownUntilMs = timestampMs + ACTION_COOLDOWN_MS
            return WaveDecision(action = WaveAction.DOUBLE_WAVE)
        }

        firstWaveFinishedAtMs = timestampMs
        return WaveDecision(
            action = WaveAction.NONE,
            confirmDelayMs = DOUBLE_WAVE_WINDOW_MS
        )
    }

    fun onTimeoutCheck(timestampMs: Long): WaveDecision {
        val pendingEnd = firstWaveFinishedAtMs ?: return WaveDecision()
        // If user is currently mid-wave (NEAR) for a potential second wave, wait until release
        if (currentlyNear) {
            val holdSoFar = timestampMs - nearStartedAtMs
            if (holdSoFar <= MAX_WAVE_HOLD_MS) {
                return WaveDecision(confirmDelayMs = (MAX_WAVE_HOLD_MS - holdSoFar + 50L).coerceAtLeast(50L))
            }
            // Held too long (pocket cover), discard pending wave
            firstWaveFinishedAtMs = null
            return WaveDecision()
        }

        val elapsed = timestampMs - pendingEnd
        return if (elapsed >= DOUBLE_WAVE_WINDOW_MS) {
            firstWaveFinishedAtMs = null
            cooldownUntilMs = timestampMs + ACTION_COOLDOWN_MS
            WaveDecision(action = WaveAction.SINGLE_WAVE)
        } else {
            WaveDecision(confirmDelayMs = (DOUBLE_WAVE_WINDOW_MS - elapsed).coerceAtLeast(1L))
        }
    }
}
