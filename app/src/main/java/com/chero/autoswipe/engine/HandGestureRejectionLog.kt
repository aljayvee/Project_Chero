package com.chero.autoswipe.engine

/**
 * Pure, JVM-testable rate limiter and tally for hand-gesture rejection logging.
 *
 * Gesture frames arrive several times a second, so logging every rejected frame would flood
 * logcat. This logs a reason when it first appears (or changes), repeats it at most once per
 * [REPEAT_INTERVAL_MS] while it persists, and keeps per-session counts for a one-line summary
 * when the camera session ends. Thread-safe: frames are recorded on the camera thread while the
 * summary is usually taken on the main thread.
 */
class HandGestureRejectionLog {

    companion object {
        const val REPEAT_INTERVAL_MS = 1_000L
    }

    private val counts = LinkedHashMap<HandGestureRejection, Int>()
    private var acceptedFrames = 0
    private var noHandFrames = 0
    private var triggers = 0
    private var framesTimed = 0
    private var frameMsTotal = 0L
    private var frameMsMax = 0L
    private var lastLoggedReason: HandGestureRejection? = null
    private var lastLoggedMs = 0L

    /**
     * Records one frame's outcome. Returns true when [rejection] should be written to the log now.
     * A null [rejection] means the frame counted toward a gesture and is never logged.
     */
    @Synchronized
    fun record(rejection: HandGestureRejection?, triggered: Boolean, nowMs: Long): Boolean {
        if (triggered) triggers++
        if (rejection == null) {
            acceptedFrames++
            lastLoggedReason = null
            return false
        }
        counts[rejection] = (counts[rejection] ?: 0) + 1
        val due = rejection != lastLoggedReason || (nowMs - lastLoggedMs) >= REPEAT_INTERVAL_MS
        if (due) {
            lastLoggedReason = rejection
            lastLoggedMs = nowMs
        }
        return due
    }

    /** Records a frame where MediaPipe found no hand at all. Counted, never logged per frame. */
    @Synchronized
    fun recordNoHand() {
        noHandFrames++
        lastLoggedReason = null
    }

    /** Records how long one camera frame took to convert and run through the hand model. */
    @Synchronized
    fun recordFrameTime(durationMs: Long) {
        framesTimed++
        frameMsTotal += durationMs.coerceAtLeast(0L)
        frameMsMax = maxOf(frameMsMax, durationMs)
    }

    /**
     * Returns a one-line summary of this session and clears it, or null if the hand model never
     * ran. Example: "triggers=1, accepted=12, noHand=40, frameMs avg=85 max=240 n=52,
     * rejected: HAND_TOO_FAR=9, NOT_UPRIGHT=3".
     */
    @Synchronized
    fun drainSummary(): String? {
        val rejected = counts.values.sum()
        val summary = if (acceptedFrames == 0 && rejected == 0 && framesTimed == 0) {
            null
        } else {
            val parts = counts.entries
                .sortedByDescending { it.value }
                .joinToString(", ") { "${it.key.name}=${it.value}" }
            buildString {
                append("triggers=$triggers, accepted=$acceptedFrames, noHand=$noHandFrames")
                if (framesTimed > 0) {
                    append(", frameMs avg=${frameMsTotal / framesTimed} max=$frameMsMax n=$framesTimed")
                }
                if (parts.isNotEmpty()) append(", rejected: ").append(parts)
            }
        }
        counts.clear()
        acceptedFrames = 0
        noHandFrames = 0
        triggers = 0
        framesTimed = 0
        frameMsTotal = 0L
        frameMsMax = 0L
        lastLoggedReason = null
        lastLoggedMs = 0L
        return summary
    }
}
