package com.chero.autoswipe.engine

/**
 * Pure, JVM-testable wake-window policy for On-Demand Hand-Gesture Control.
 *
 * Keeps the front camera and MediaPipe completely off during passive video watching (zero CPU,
 * zero camera RAM, zero MIUI camera-boost stalls), waking for a short burst only when the user
 * triggers a wake (proximity pass or floating button tap) and extending slightly on each gesture
 * so multi-step actions (such as Pinch-In / Pinch-Out volume steps) work smoothly.
 */
class HandGestureWakePolicy {

    companion object {
        const val INITIAL_WAKE_WINDOW_MS = 8_000L
        const val EXTEND_ON_GESTURE_MS = 5_000L
        const val MAX_WINDOW_REMAINING_MS = 10_000L
    }

    private var wakeUntilMs: Long = 0L

    fun isAwake(nowMs: Long): Boolean = wakeUntilMs > 0L && nowMs < wakeUntilMs

    fun remainingMs(nowMs: Long): Long = (wakeUntilMs - nowMs).coerceAtLeast(0L)

    fun wake(nowMs: Long): Long {
        wakeUntilMs = nowMs + INITIAL_WAKE_WINDOW_MS
        return INITIAL_WAKE_WINDOW_MS
    }

    fun extendAfterGesture(nowMs: Long): Long {
        if (!isAwake(nowMs)) return 0L
        val candidate = maxOf(wakeUntilMs, nowMs + EXTEND_ON_GESTURE_MS)
        val capped = minOf(candidate, nowMs + MAX_WINDOW_REMAINING_MS)
        wakeUntilMs = capped
        return (wakeUntilMs - nowMs).coerceAtLeast(0L)
    }

    fun sleep() {
        wakeUntilMs = 0L
    }
}
