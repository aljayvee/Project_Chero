package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerPolicyTest {

    private fun outcome(
        overdueMs: Long = 0L,
        monitoring: Boolean = true,
        lockEnabled: Boolean = true,
        lockSupported: Boolean = true,
        screenOn: Boolean = true,
        inTarget: Boolean = true
    ) = SleepTimerPolicy.outcome(overdueMs, monitoring, lockEnabled, lockSupported, screenOn, inTarget)

    @Test
    fun `timer runs for the chosen minutes`() {
        val endsAt = SleepTimerPolicy.endsAt(1_000L, 30)
        assertEquals(1_000L + 30 * 60_000L, endsAt)
        assertTrue(SleepTimerPolicy.isActive(endsAt, endsAt - 1))
        assertFalse(SleepTimerPolicy.isActive(endsAt, endsAt))
        assertFalse(SleepTimerPolicy.isActive(0L, 5_000L))
        assertEquals(0L, SleepTimerPolicy.remainingMs(endsAt, endsAt + 10_000L))
    }

    @Test
    fun `checks the wall clock at least every 30 seconds`() {
        assertNull(SleepTimerPolicy.nextCheckDelayMs(0L, 1_000L))
        assertEquals(SleepTimerPolicy.CHECK_INTERVAL_MS, SleepTimerPolicy.nextCheckDelayMs(10 * 60_000L, 0L))
        assertEquals(5_000L, SleepTimerPolicy.nextCheckDelayMs(5_000L, 0L))
        assertEquals(0L, SleepTimerPolicy.nextCheckDelayMs(5_000L, 9_000L))
    }

    @Test
    fun `on time while watching it pauses and locks`() {
        val o = outcome()
        assertTrue(o.pauseMonitoring)
        assertTrue(o.lockScreen)
    }

    @Test
    fun `does not lock outside the video app, with the screen off, or when turned off or unsupported`() {
        assertFalse(outcome(inTarget = false).lockScreen)
        assertFalse(outcome(screenOn = false).lockScreen)
        assertFalse(outcome(lockEnabled = false).lockScreen)
        assertFalse(outcome(lockSupported = false).lockScreen)
        // ...but still pauses
        assertTrue(outcome(inTarget = false).pauseMonitoring)
        assertTrue(outcome(screenOn = false).pauseMonitoring)
    }

    @Test
    fun `already paused still locks so the phone can sleep`() {
        val o = outcome(monitoring = false)
        assertFalse(o.pauseMonitoring)
        assertTrue(o.lockScreen)
    }

    @Test
    fun `a late check pauses but never locks a phone the user just picked up`() {
        val o = outcome(overdueMs = SleepTimerPolicy.LOCK_GRACE_MS + 1)
        assertTrue(o.pauseMonitoring)
        assertFalse(o.lockScreen)
    }

    @Test
    fun `a timer found long after it ran out is just cleared`() {
        val o = outcome(overdueMs = SleepTimerPolicy.STALE_AFTER_MS + 1)
        assertFalse(o.pauseMonitoring)
        assertFalse(o.lockScreen)
    }

    @Test
    fun `formats remaining time and preset labels`() {
        assertEquals("45 s left", SleepTimerPolicy.formatRemaining(44_100L))
        assertEquals("1 min left", SleepTimerPolicy.formatRemaining(60_000L))
        assertEquals("32 min left", SleepTimerPolicy.formatRemaining(31 * 60_000L + 5_000L))
        assertEquals("1 h left", SleepTimerPolicy.formatRemaining(60 * 60_000L))
        assertEquals("1 h 30 min left", SleepTimerPolicy.formatRemaining(90 * 60_000L))
        assertEquals("32m", SleepTimerPolicy.formatShort(31 * 60_000L + 5_000L))
        assertEquals("1h5m", SleepTimerPolicy.formatShort(65 * 60_000L))
        assertEquals("15 min", SleepTimerPolicy.presetLabel(15))
        assertEquals("1 h", SleepTimerPolicy.presetLabel(60))
        assertEquals("90 min", SleepTimerPolicy.presetLabel(90))
    }
}
