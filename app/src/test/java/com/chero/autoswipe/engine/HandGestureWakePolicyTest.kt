package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandGestureWakePolicyTest {

    @Test
    fun staysAsleepUntilWokenAndExpiresCleanly() {
        val policy = HandGestureWakePolicy()
        assertFalse(policy.isAwake(1_000L))
        assertEquals(0L, policy.remainingMs(1_000L))

        val dur = policy.wake(1_000L)
        assertEquals(HandGestureWakePolicy.INITIAL_WAKE_WINDOW_MS, dur)
        assertTrue(policy.isAwake(1_000L))
        assertTrue(policy.isAwake(8_999L))
        assertFalse(policy.isAwake(9_000L))
    }

    @Test
    fun extendsWindowAfterGestureAndSleepsOnReset() {
        val policy = HandGestureWakePolicy()
        policy.wake(1_000L) // expires at 9_000

        // Gesture triggered near end of window (7_500ms) extends by 5s -> expires at 12_500ms
        val extended = policy.extendAfterGesture(7_500L)
        assertEquals(HandGestureWakePolicy.EXTEND_ON_GESTURE_MS, extended)
        assertTrue(policy.isAwake(12_000L))
        assertFalse(policy.isAwake(12_600L))

        policy.wake(20_000L)
        assertTrue(policy.isAwake(21_000L))
        policy.sleep()
        assertFalse(policy.isAwake(21_000L))
    }
}
