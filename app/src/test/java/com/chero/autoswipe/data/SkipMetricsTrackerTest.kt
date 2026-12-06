package com.chero.autoswipe.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SkipMetricsTrackerTest {

    @Test
    fun `tracks 7-day rolling daily counts, prunes older days, and round-trips serialization`() {
        val baseDate = LocalDate.of(2026, 12, 1)
        var state = SkipMetricsState()

        // Day 0 (will be pruned once we advance 8 days)
        state = SkipMetricsTracker.record(state, baseDate, SkipTriggerType.COUNTDOWN)
        // Day 5
        state = SkipMetricsTracker.record(state, baseDate.plusDays(5), SkipTriggerType.INSTANT_AD)
        state = SkipMetricsTracker.record(state, baseDate.plusDays(5), SkipTriggerType.SKIP_BUTTON)
        // Day 8 (today)
        val today = baseDate.plusDays(8)
        state = SkipMetricsTracker.record(state, today, SkipTriggerType.MANUAL_OR_WAVE)
        state = SkipMetricsTracker.record(state, today, SkipTriggerType.FIXED_TIMER)

        val serialized = SkipMetricsTracker.serialize(state)
        val restored = SkipMetricsTracker.deserialize(serialized)

        val snapshot = SkipMetricsTracker.toSnapshot(restored, today)
        assertEquals(7, snapshot.last7Days.size)
        assertEquals(1, snapshot.countdownCount)
        assertEquals(1, snapshot.instantAdCount)
        assertEquals(1, snapshot.skipButtonCount)
        assertEquals(1, snapshot.fixedTimerCount)
        assertEquals(1, snapshot.manualOrWaveCount)

        // Only Day 5 (2 skips) and Day 8 (2 skips) fall inside the 7-day window ending on Day 8
        assertEquals(4, snapshot.last7Days.sumOf { it.count })
        assertEquals(2, snapshot.last7Days.last().count)
        assertEquals(today.toString(), snapshot.last7Days.last().dateIso)
    }

    @Test
    fun `seeds today count from legacy counter when missing`() {
        val today = LocalDate.of(2026, 12, 6)
        val seeded = SkipMetricsTracker.seedTodayIfMissing(SkipMetricsState(), today, todayCount = 7)
        val snapshot = SkipMetricsTracker.toSnapshot(seeded, today)
        assertEquals(7, snapshot.last7Days.last().count)
    }
}
