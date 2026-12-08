package com.chero.autoswipe.data

import com.chero.autoswipe.engine.HandGestureRejection
import com.chero.autoswipe.engine.HandGestureSessionStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandGestureStatsStoreTest {

    private val day = 24L * 60 * 60 * 1000

    @Test
    fun encodeDecodeRoundTrip() {
        val sessions = listOf(
            HandGestureSessionStats(
                endedAtMs = 1_700_000_000_000L,
                triggers = 3,
                acceptedFrames = 12,
                noHandFrames = 40,
                framesTimed = 52,
                frameMsTotal = 9_100L,
                frameMsMax = 767L,
                rejections = mapOf(
                    HandGestureRejection.HAND_TOO_FAR to 61,
                    HandGestureRejection.LOW_HANDEDNESS to 4
                )
            ),
            HandGestureSessionStats(endedAtMs = 1_700_000_100_000L, framesTimed = 5, frameMsTotal = 500L)
        )

        assertEquals(sessions, HandGestureStatsStore.decode(HandGestureStatsStore.encode(sessions)))
    }

    @Test
    fun decodeSkipsBadEntriesAndUnknownReasons() {
        val raw = """[{"at":5,"triggers":1,"rejected":{"HAND_TOO_FAR":2,"FUTURE_REASON":9,"NOT_UPRIGHT":-1}},""" +
            """{"triggers":4},"junk",{"at":7,"accepted":-3}]"""

        val decoded = HandGestureStatsStore.decode(raw)

        assertEquals(2, decoded.size)
        assertEquals(mapOf(HandGestureRejection.HAND_TOO_FAR to 2), decoded[0].rejections)
        assertEquals(0, decoded[1].acceptedFrames)
        assertTrue(HandGestureStatsStore.decode("not json").isEmpty())
        assertTrue(HandGestureStatsStore.decode(null).isEmpty())
    }

    @Test
    fun pruneDropsOldSessionsAndKeepsNewestHundredInOrder() {
        val now = 30 * day
        val old = HandGestureSessionStats(endedAtMs = now - 8 * day)
        val recent = (1..105).map { HandGestureSessionStats(endedAtMs = now - it * 1_000L) }

        val pruned = HandGestureStatsStore.prune(recent + old, now)

        assertEquals(HandGestureStatsStore.MAX_SESSIONS, pruned.size)
        assertEquals(now - 100_000L, pruned.first().endedAtMs) // oldest kept
        assertEquals(now - 1_000L, pruned.last().endedAtMs) // newest last
    }
}
