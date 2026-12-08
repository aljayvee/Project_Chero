package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandGestureSessionStatsTest {

    private val sessionA = HandGestureSessionStats(
        endedAtMs = 1_000L,
        triggers = 2,
        acceptedFrames = 10,
        noHandFrames = 30,
        framesTimed = 40,
        frameMsTotal = 4_000L,
        frameMsMax = 300L,
        rejections = mapOf(
            HandGestureRejection.HAND_TOO_FAR to 20,
            HandGestureRejection.COOLDOWN to 5
        )
    )
    private val sessionB = HandGestureSessionStats(
        endedAtMs = 5_000L,
        triggers = 1,
        acceptedFrames = 5,
        framesTimed = 10,
        frameMsTotal = 2_000L,
        frameMsMax = 700L,
        rejections = mapOf(
            HandGestureRejection.NOT_UPRIGHT to 10,
            HandGestureRejection.HAND_TOO_FAR to 5
        )
    )

    @Test
    fun totalsAddUpSessionsAndLeaveCooldownOutOfMisses() {
        val totals = HandGestureStatsTotals.of(listOf(sessionA, sessionB))

        assertEquals(2, totals.sessions)
        assertEquals(3, totals.triggers)
        // accepted 15 + every rejected frame (20 + 5 + 10 + 5), cooldown included as "hand seen"
        assertEquals(55, totals.handFrames)
        assertEquals(35, totals.missedFrames)
        assertEquals(64, totals.missedPercent) // 35 / 55 = 63.6%
        assertEquals(120L, totals.avgFrameMs) // 6000 ms / 50 frames
        assertEquals(700L, totals.maxFrameMs)
        assertEquals(
            listOf(HandGestureRejection.HAND_TOO_FAR to 25, HandGestureRejection.NOT_UPRIGHT to 10),
            totals.missReasons
        )
        assertEquals(1_000L, totals.firstEndedAtMs)
        assertEquals(5_000L, totals.lastEndedAtMs)
    }

    @Test
    fun emptyTotalsHaveNoPercentOrFrameTime() {
        val totals = HandGestureStatsTotals.of(emptyList())
        assertEquals(0, totals.sessions)
        assertNull(totals.missedPercent)
        assertNull(totals.avgFrameMs)
        assertNull(totals.firstEndedAtMs)
    }

    @Test
    fun shareTextIsReadableAndListsReasons() {
        val text = HandGestureStatsTotals.of(listOf(sessionA, sessionB))
            .toShareText("1.2.1") { ms -> "t$ms" }

        assertEquals(
            """
            Chero 1.2.1 hand gesture stats
            Sessions: 2 (t1000 to t5000)
            Gestures triggered: 3
            Frames with a hand: 55 (64% missed)
            Frame time: avg 120 ms, max 700 ms
            Why hands were missed:
            - HAND_TOO_FAR: 25 (Hand too far - bring it closer)
            - NOT_UPRIGHT: 10 (Hand not upright)
            """.trimIndent(),
            text
        )
    }

    @Test
    fun logLineMatchesSessionCounts() {
        assertEquals(
            "triggers=2, accepted=10, noHand=30, frameMs avg=100 max=300 n=40, rejected: HAND_TOO_FAR=20, COOLDOWN=5",
            sessionA.toLogLine()
        )
    }
}
