package com.chero.autoswipe.service

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickTilePolicyTest {

    @Test
    fun `service off shows a dim tile that opens Chero`() {
        val m = QuickTilePolicy.model(serviceRunning = false, monitoringEnabled = true, sleepTimerRemainingMs = null)
        assertEquals(QuickTileState.INACTIVE, m.state)
        assertEquals("Turned off", m.subtitle)
        assertEquals(QuickTileClick.OPEN_APP, m.click)
    }

    @Test
    fun `monitoring shows a lit tile that pauses`() {
        val m = QuickTilePolicy.model(serviceRunning = true, monitoringEnabled = true, sleepTimerRemainingMs = null)
        assertEquals(QuickTileState.ACTIVE, m.state)
        assertEquals("On", m.subtitle)
        assertEquals(QuickTileClick.TOGGLE_MONITORING, m.click)
    }

    @Test
    fun `paused shows a dim tile that resumes`() {
        val m = QuickTilePolicy.model(serviceRunning = true, monitoringEnabled = false, sleepTimerRemainingMs = 10 * 60_000L)
        assertEquals(QuickTileState.INACTIVE, m.state)
        assertEquals("Paused", m.subtitle)
        assertEquals(QuickTileClick.TOGGLE_MONITORING, m.click)
    }

    @Test
    fun `running sleep timer shows its countdown`() {
        val m = QuickTilePolicy.model(serviceRunning = true, monitoringEnabled = true, sleepTimerRemainingMs = 31 * 60_000L + 5_000L)
        assertEquals("On · Sleep 32m", m.subtitle)
        val ended = QuickTilePolicy.model(serviceRunning = true, monitoringEnabled = true, sleepTimerRemainingMs = 0L)
        assertEquals("On", ended.subtitle)
    }
}
