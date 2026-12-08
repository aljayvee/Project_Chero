package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandCameraRetryPolicyTest {

    @Test
    fun startsFreelyUntilFirstFailure() {
        val policy = HandCameraRetryPolicy()
        assertTrue(policy.canStart(1_000L))
        assertFalse(policy.isBackingOff)
    }

    @Test
    fun waitsLongerAfterEachFailureUpToTheCap() {
        val policy = HandCameraRetryPolicy()
        assertEquals(5_000L, policy.onFailure(0L))
        assertEquals(10_000L, policy.onFailure(0L))
        assertEquals(20_000L, policy.onFailure(0L))
        assertEquals(30_000L, policy.onFailure(0L))
        assertEquals(30_000L, policy.onFailure(0L))
        repeat(100) { policy.onFailure(0L) }
        assertEquals(HandCameraRetryPolicy.MAX_BACKOFF_MS, policy.onFailure(0L))
    }

    @Test
    fun blocksStartsUntilTheWaitIsOver() {
        val policy = HandCameraRetryPolicy()
        policy.onFailure(1_000L) // retry allowed from 6_000
        assertTrue(policy.isBackingOff)
        assertFalse(policy.canStart(1_000L))
        assertFalse(policy.canStart(5_999L))
        assertTrue(policy.canStart(6_000L))
    }

    @Test
    fun resetAllowsAnImmediateRetryAndRestartsTheBackoff() {
        val policy = HandCameraRetryPolicy()
        policy.onFailure(0L)
        policy.onFailure(0L)
        policy.reset()
        assertFalse(policy.isBackingOff)
        assertTrue(policy.canStart(1L))
        assertEquals(HandCameraRetryPolicy.FIRST_BACKOFF_MS, policy.onFailure(1L))
    }
}
