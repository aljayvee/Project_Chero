package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightShadowWaveDetectorTest {

    @Test
    fun `detects transient hand shadow wave in indoor lighting`() {
        val detector = LightShadowWaveDetector()

        assertNull(detector.onLightChanged(120f, 1000L))
        assertNull(detector.onLightChanged(118f, 1100L))

        // Hand casts sharp shadow (120 -> 35 lux)
        assertEquals(true, detector.onLightChanged(35f, 1300L))
        assertTrue(detector.inShadow)

        // Remains in shadow until crossing 70% recovery threshold (~84 lux)
        assertNull(detector.onLightChanged(60f, 1380L))

        // Hand moves away (112 lux) -> exits shadow
        assertEquals(false, detector.onLightChanged(112f, 1480L))
        assertFalse(detector.inShadow)
    }

    @Test
    fun `detects shadow wave in lit evening room but stays silent in dim rooms`() {
        val eveningDetector = LightShadowWaveDetector()
        assertNull(eveningDetector.onLightChanged(30f, 1000L))
        assertEquals(true, eveningDetector.onLightChanged(8f, 1200L))
        assertEquals(false, eveningDetector.onLightChanged(26f, 1350L))

        val dimDetector = LightShadowWaveDetector()
        assertNull(dimDetector.onLightChanged(13f, 1000L))
        assertNull(dimDetector.onLightChanged(2f, 1200L))
        assertFalse(dimDetector.inShadow)
    }

    @Test
    fun `rebaselines cleanly when room lights are turned off and ignores gradual daylight drift`() {
        val detector = LightShadowWaveDetector()
        assertNull(detector.onLightChanged(200f, 1000L))
        assertEquals(true, detector.onLightChanged(10f, 1200L))

        // Sustained dark > 3000ms (room lights turned off) -> exits shadow and rebaselines
        assertEquals(false, detector.onLightChanged(10f, 4500L))
        assertFalse(detector.inShadow)
        assertEquals(10f, detector.baselineLux, 0.01f)

        // Also test explicit timeout rebaseline when on-change sensor emits no further events
        val timeoutDetector = LightShadowWaveDetector()
        timeoutDetector.onLightChanged(150f, 1000L)
        assertEquals(true, timeoutDetector.onLightChanged(12f, 1200L))
        timeoutDetector.onCoverTimedOut()
        assertFalse(timeoutDetector.inShadow)
        assertEquals(12f, timeoutDetector.baselineLux, 0.01f)

        // Gradual drift (200 -> 185 -> 170 -> 155 -> 140) never triggers shadow
        val driftDetector = LightShadowWaveDetector()
        var t = 1000L
        for (lux in listOf(200f, 185f, 170f, 155f, 140f, 125f, 110f)) {
            assertNull(driftDetector.onLightChanged(lux, t))
            t += 500L
        }
    }
}
