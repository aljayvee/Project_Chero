package com.chero.autoswipe.engine

/**
 * Pure, JVM-testable backoff for restarting the hand-gesture camera after it fails to start.
 *
 * Without it, every screen scan (every 280-650 ms) would reload the MediaPipe model and retry a
 * front camera that another app is holding, for example while recording in TikTok or during a
 * video call. Waits 5 s, 10 s, 20 s, then 30 s between attempts, and starts over once the camera
 * runs again or the user does something that makes a retry worth it (switching apps, turning the
 * screen on, waking hand gestures by hand).
 */
class HandCameraRetryPolicy {

    companion object {
        const val FIRST_BACKOFF_MS = 5_000L
        const val MAX_BACKOFF_MS = 30_000L
        private const val MAX_DOUBLINGS = 3
    }

    private var failures = 0
    private var retryAfterMs = 0L

    val isBackingOff: Boolean get() = failures > 0

    fun canStart(nowMs: Long): Boolean = failures == 0 || nowMs >= retryAfterMs

    /** Records a failed start and returns how long to wait before the next attempt. */
    fun onFailure(nowMs: Long): Long {
        failures++
        val doublings = (failures - 1).coerceAtMost(MAX_DOUBLINGS)
        val delayMs = (FIRST_BACKOFF_MS shl doublings).coerceAtMost(MAX_BACKOFF_MS)
        retryAfterMs = nowMs + delayMs
        return delayMs
    }

    fun reset() {
        failures = 0
        retryAfterMs = 0L
    }
}
