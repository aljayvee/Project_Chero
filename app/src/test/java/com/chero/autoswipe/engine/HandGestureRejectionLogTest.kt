package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandGestureRejectionLogTest {

    @Test
    fun logsNewReasonsImmediatelyAndRepeatsAtMostOncePerInterval() {
        val log = HandGestureRejectionLog()

        assertTrue(log.record(HandGestureRejection.HAND_TOO_FAR, triggered = false, nowMs = 1_000L))
        assertFalse(log.record(HandGestureRejection.HAND_TOO_FAR, triggered = false, nowMs = 1_125L))
        assertFalse(log.record(HandGestureRejection.HAND_TOO_FAR, triggered = false, nowMs = 1_999L))
        assertTrue(log.record(HandGestureRejection.HAND_TOO_FAR, triggered = false, nowMs = 2_000L))

        // A different reason logs right away
        assertTrue(log.record(HandGestureRejection.NOT_UPRIGHT, triggered = false, nowMs = 2_100L))

        // An accepted frame in between lets the same reason log again immediately
        assertFalse(log.record(null, triggered = false, nowMs = 2_200L))
        assertTrue(log.record(HandGestureRejection.NOT_UPRIGHT, triggered = false, nowMs = 2_300L))

        // So does the hand leaving the frame
        log.recordNoHand()
        assertTrue(log.record(HandGestureRejection.NOT_UPRIGHT, triggered = false, nowMs = 2_400L))
    }

    @Test
    fun summaryCountsReasonsMostFrequentFirstAndClears() {
        val log = HandGestureRejectionLog()
        assertNull(log.drainSummary())

        log.recordNoHand()
        repeat(3) { log.record(HandGestureRejection.HAND_TOO_FAR, triggered = false, nowMs = 1_000L + it) }
        log.record(HandGestureRejection.NOT_UPRIGHT, triggered = false, nowMs = 1_100L)
        log.record(null, triggered = false, nowMs = 1_200L)
        log.record(null, triggered = true, nowMs = 1_300L)

        assertEquals(
            "triggers=1, accepted=2, noHand=1, rejected: HAND_TOO_FAR=3, NOT_UPRIGHT=1",
            log.drainSummary()
        )
        assertNull(log.drainSummary())
    }

    @Test
    fun summaryIncludesFrameTimingEvenWithoutAHand() {
        val log = HandGestureRejectionLog()
        log.recordNoHand()
        log.recordFrameTime(80L)
        log.recordFrameTime(240L)
        log.recordFrameTime(100L)

        assertEquals("triggers=0, accepted=0, noHand=1, frameMs avg=140 max=240 n=3", log.drainSummary())
        assertNull(log.drainSummary())
    }

    @Test
    fun drainReturnsSessionStatsAndClears() {
        val log = HandGestureRejectionLog()
        log.recordNoHand()
        log.record(HandGestureRejection.HAND_TOO_FAR, triggered = false, nowMs = 1_000L)
        log.record(null, triggered = true, nowMs = 1_100L)
        log.recordFrameTime(90L)

        assertEquals(
            HandGestureSessionStats(
                endedAtMs = 42L,
                triggers = 1,
                acceptedFrames = 1,
                noHandFrames = 1,
                framesTimed = 1,
                frameMsTotal = 90L,
                frameMsMax = 90L,
                rejections = mapOf(HandGestureRejection.HAND_TOO_FAR to 1)
            ),
            log.drain(endedAtMs = 42L)
        )
        assertNull(log.drain(endedAtMs = 43L))
    }

    @Test
    fun sessionWithNoHandSeenHasNoSummary() {
        val log = HandGestureRejectionLog()
        log.recordNoHand()
        log.recordNoHand()
        assertNull(log.drainSummary())
    }
}
