package com.chero.autoswipe.engine

/**
 * Pure, JVM-testable check for a front camera that opens fine but only delivers black frames.
 *
 * Android 12+ does this when camera access is turned off in Quick Settings, and the same picture
 * comes from a covered lens or a pitch-dark room. In each case hand gestures cannot work, so the
 * user should be told instead of seeing gestures silently do nothing.
 */
class BlackFrameDetector {

    companion object {
        /** Brightest cell (0..255 luma) still treated as black; limited-range video black is 16. */
        const val MAX_BLACK_LUMA = 24

        /** The picture must stay black this long, which also covers auto-exposure warm-up. */
        const val BLACK_CONFIRM_MS = 3_000L
    }

    private var blackSinceMs = 0L
    private var trackingBlack = false
    private var reported = false

    fun reset() {
        blackSinceMs = 0L
        trackingBlack = false
        reported = false
    }

    /**
     * Feeds one luma grid. Returns true exactly once per session: the first time the picture has
     * stayed black for [BLACK_CONFIRM_MS].
     */
    fun onFrame(lumaGrid: IntArray, nowMs: Long): Boolean {
        if (lumaGrid.isEmpty()) return false
        var brightest = 0
        for (value in lumaGrid) {
            if (value > brightest) brightest = value
        }
        if (brightest > MAX_BLACK_LUMA) {
            trackingBlack = false
            return false
        }
        if (!trackingBlack) {
            trackingBlack = true
            blackSinceMs = nowMs
            return false
        }
        if (!reported && nowMs - blackSinceMs >= BLACK_CONFIRM_MS) {
            reported = true
            return true
        }
        return false
    }
}
