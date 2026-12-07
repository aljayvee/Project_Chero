package com.chero.autoswipe.engine

enum class TouchGuardRejection {
    NONE,
    TOO_BRIEF,
    DEBOUNCE,
    MOVED_OFF_TARGET
}

data class TouchGuardResult(
    val accepted: Boolean,
    val rejection: TouchGuardRejection = TouchGuardRejection.NONE
)

/**
 * Pure, JVM-testable touch stabilization filter for floating overlay and assistive dock buttons.
 *
 * Helps users with hand tremors, spasms, or limited fine-motor control in two independent ways:
 * - **Hold-to-confirm ([holdRequiredMs])**: ignores brief accidental brushes shorter than the
 *   configured hold duration.
 * - **Tap repeat guard ([debounceMs])**: ignores involuntary rapid double-taps after an accepted
 *   press.
 */
class OverlayTouchGuard {

    private var lastAcceptedAtMs: Long = Long.MIN_VALUE / 2

    fun reset() {
        lastAcceptedAtMs = Long.MIN_VALUE / 2
    }

    fun evaluateTap(
        downAtMs: Long,
        upAtMs: Long,
        movedOffTarget: Boolean,
        holdRequiredMs: Long,
        debounceMs: Long
    ): TouchGuardResult {
        if (movedOffTarget) {
            return TouchGuardResult(accepted = false, rejection = TouchGuardRejection.MOVED_OFF_TARGET)
        }
        val heldMs = (upAtMs - downAtMs).coerceAtLeast(0L)
        val requiredHold = holdRequiredMs.coerceAtLeast(0L)
        if (requiredHold > 0L && heldMs < requiredHold) {
            return TouchGuardResult(accepted = false, rejection = TouchGuardRejection.TOO_BRIEF)
        }
        val guard = debounceMs.coerceAtLeast(0L)
        if (guard > 0L && (upAtMs - lastAcceptedAtMs) < guard) {
            return TouchGuardResult(accepted = false, rejection = TouchGuardRejection.DEBOUNCE)
        }
        lastAcceptedAtMs = upAtMs
        return TouchGuardResult(accepted = true, rejection = TouchGuardRejection.NONE)
    }
}
