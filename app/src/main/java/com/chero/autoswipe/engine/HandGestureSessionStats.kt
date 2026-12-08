package com.chero.autoswipe.engine

/**
 * Counts from one hand-gesture camera session (camera on until camera off). Counts only: no
 * images, no hand shapes. Saved so the Activity tab can show why gestures were missed.
 */
data class HandGestureSessionStats(
    val endedAtMs: Long,
    val triggers: Int = 0,
    val acceptedFrames: Int = 0,
    val noHandFrames: Int = 0,
    val framesTimed: Int = 0,
    val frameMsTotal: Long = 0L,
    val frameMsMax: Long = 0L,
    val rejections: Map<HandGestureRejection, Int> = emptyMap()
) {
    val rejectedFrames: Int get() = rejections.values.sum()

    /** Example: "triggers=1, accepted=12, noHand=40, frameMs avg=85 max=240 n=52, rejected: HAND_TOO_FAR=9". */
    fun toLogLine(): String = buildString {
        append("triggers=$triggers, accepted=$acceptedFrames, noHand=$noHandFrames")
        if (framesTimed > 0) {
            append(", frameMs avg=${frameMsTotal / framesTimed} max=$frameMsMax n=$framesTimed")
        }
        val parts = rejections.entries
            .sortedByDescending { it.value }
            .joinToString(", ") { "${it.key.name}=${it.value}" }
        if (parts.isNotEmpty()) append(", rejected: ").append(parts)
    }
}

/** Totals over many sessions, for the Activity tab card and the text testers copy. */
data class HandGestureStatsTotals(
    val sessions: Int,
    val triggers: Int,
    val handFrames: Int,
    /** Frames with a hand that did not count, not including the expected cooldown after a gesture. */
    val missedFrames: Int,
    val avgFrameMs: Long?,
    val maxFrameMs: Long?,
    /** Miss reasons, most frequent first, without [HandGestureRejection.COOLDOWN]. */
    val missReasons: List<Pair<HandGestureRejection, Int>>,
    val firstEndedAtMs: Long?,
    val lastEndedAtMs: Long?
) {
    companion object {
        fun of(sessions: List<HandGestureSessionStats>): HandGestureStatsTotals {
            val reasonTotals = LinkedHashMap<HandGestureRejection, Int>()
            var timed = 0
            var timedTotal = 0L
            var maxMs = 0L
            for (s in sessions) {
                for ((reason, count) in s.rejections) {
                    reasonTotals[reason] = (reasonTotals[reason] ?: 0) + count
                }
                timed += s.framesTimed
                timedTotal += s.frameMsTotal
                maxMs = maxOf(maxMs, s.frameMsMax)
            }
            val misses = reasonTotals.filterKeys { it != HandGestureRejection.COOLDOWN }
            val missed = misses.values.sum()
            return HandGestureStatsTotals(
                sessions = sessions.size,
                triggers = sessions.sumOf { it.triggers },
                handFrames = sessions.sumOf { it.acceptedFrames } + reasonTotals.values.sum(),
                missedFrames = missed,
                avgFrameMs = if (timed > 0) timedTotal / timed else null,
                maxFrameMs = if (timed > 0) maxMs else null,
                missReasons = misses.entries
                    .sortedWith(compareByDescending<Map.Entry<HandGestureRejection, Int>> { it.value }.thenBy { it.key.ordinal })
                    .map { it.key to it.value },
                firstEndedAtMs = sessions.minOfOrNull { it.endedAtMs },
                lastEndedAtMs = sessions.maxOfOrNull { it.endedAtMs }
            )
        }
    }

    /** Share of hand frames that were missed, 0..100, or null with no hand frames. */
    val missedPercent: Int?
        get() = if (handFrames > 0) ((missedFrames * 100L + handFrames / 2) / handFrames).toInt() else null

    /** Plain text a tester can paste into a chat. [dateLabel] formats a timestamp for people. */
    fun toShareText(appVersion: String, dateLabel: (Long) -> String): String = buildString {
        append("Chero $appVersion hand gesture stats\n")
        if (firstEndedAtMs != null && lastEndedAtMs != null) {
            append("Sessions: $sessions (${dateLabel(firstEndedAtMs)} to ${dateLabel(lastEndedAtMs)})\n")
        } else {
            append("Sessions: $sessions\n")
        }
        append("Gestures triggered: $triggers\n")
        append("Frames with a hand: $handFrames")
        missedPercent?.let { append(" ($it% missed)") }
        append('\n')
        if (avgFrameMs != null) append("Frame time: avg $avgFrameMs ms, max $maxFrameMs ms\n")
        if (missReasons.isNotEmpty()) {
            append("Why hands were missed:\n")
            for ((reason, count) in missReasons) {
                append("- ${reason.name}: $count (${reason.hint})\n")
            }
        }
    }.trimEnd()
}
