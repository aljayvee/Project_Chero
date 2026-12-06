package com.chero.autoswipe.engine

/** What Chero does when the sleep timer runs out. */
data class SleepTimerOutcome(
    val pauseMonitoring: Boolean,
    val lockScreen: Boolean
)

/**
 * Pure rules for the sleep timer: after the chosen time, Chero pauses itself (which also releases
 * "Keep screen on") and can lock the screen, since the video app itself keeps the screen awake
 * while it plays.
 */
object SleepTimerPolicy {
    val PRESET_MINUTES: List<Int> = listOf(15, 30, 60, 90)

    /**
     * Timers are checked on a wall-clock tick that stops while the phone deep-sleeps. If the
     * timer is found this late, the screen was off when it ran out, so nobody was watching:
     * just clear it instead of pausing or locking a phone the user has just picked up.
     */
    const val STALE_AFTER_MS = 5 * 60_000L

    /** Locking is only right while the timer ends on time; a late lock would hit a user who just woke the phone. */
    const val LOCK_GRACE_MS = 60_000L

    /** How often the service re-checks the wall clock while a timer runs. */
    const val CHECK_INTERVAL_MS = 30_000L

    fun endsAt(nowMs: Long, minutes: Int): Long = nowMs + minutes.coerceAtLeast(1) * 60_000L

    fun remainingMs(endsAtMs: Long, nowMs: Long): Long {
        if (endsAtMs <= 0L) return 0L
        return (endsAtMs - nowMs).coerceAtLeast(0L)
    }

    fun isActive(endsAtMs: Long, nowMs: Long): Boolean = endsAtMs > 0L && nowMs < endsAtMs

    /** Delay until the next wall-clock check, or null when no timer is set. */
    fun nextCheckDelayMs(endsAtMs: Long, nowMs: Long): Long? {
        if (endsAtMs <= 0L) return null
        return remainingMs(endsAtMs, nowMs).coerceAtMost(CHECK_INTERVAL_MS)
    }

    fun outcome(
        overdueMs: Long,
        monitoringEnabled: Boolean,
        lockScreenEnabled: Boolean,
        lockSupported: Boolean,
        screenInteractive: Boolean,
        inTargetApp: Boolean
    ): SleepTimerOutcome {
        if (overdueMs > STALE_AFTER_MS) {
            return SleepTimerOutcome(pauseMonitoring = false, lockScreen = false)
        }
        val lock = lockScreenEnabled &&
            lockSupported &&
            screenInteractive &&
            inTargetApp &&
            overdueMs <= LOCK_GRACE_MS
        return SleepTimerOutcome(pauseMonitoring = monitoringEnabled, lockScreen = lock)
    }

    /** "32 min left", "1 h 5 min left", "45 s left". */
    fun formatRemaining(remainingMs: Long): String {
        val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        if (totalSec < 60L) return "$totalSec s left"
        val totalMin = (totalSec + 59L) / 60L
        val hours = totalMin / 60L
        val minutes = totalMin % 60L
        return when {
            hours == 0L -> "$totalMin min left"
            minutes == 0L -> "$hours h left"
            else -> "$hours h $minutes min left"
        }
    }

    /** Short form for the floating quick menu: "32m", "1h5m", "45s". */
    fun formatShort(remainingMs: Long): String {
        val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        if (totalSec < 60L) return "${totalSec}s"
        val totalMin = (totalSec + 59L) / 60L
        val hours = totalMin / 60L
        val minutes = totalMin % 60L
        return when {
            hours == 0L -> "${totalMin}m"
            minutes == 0L -> "${hours}h"
            else -> "${hours}h${minutes}m"
        }
    }

    fun presetLabel(minutes: Int): String = if (minutes % 60 == 0) "${minutes / 60} h" else "$minutes min"
}
