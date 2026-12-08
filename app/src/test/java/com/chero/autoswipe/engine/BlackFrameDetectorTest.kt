package com.chero.autoswipe.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackFrameDetectorTest {

    private fun grid(value: Int) = IntArray(HandMotionGatePolicy.GRID_CELLS) { value }

    @Test
    fun reportsOnceAfterThePictureStaysBlack() {
        val detector = BlackFrameDetector()
        assertFalse(detector.onFrame(grid(16), 1_000L))
        assertFalse(detector.onFrame(grid(16), 3_999L))
        assertTrue(detector.onFrame(grid(16), 4_000L))
        assertFalse(detector.onFrame(grid(16), 9_000L))
    }

    @Test
    fun aSingleBrightCellMeansThePictureIsNotBlack() {
        val detector = BlackFrameDetector()
        val dimRoom = grid(10).also { it[40] = 60 }
        assertFalse(detector.onFrame(dimRoom, 1_000L))
        assertFalse(detector.onFrame(dimRoom, 10_000L))
    }

    @Test
    fun aBrightFrameRestartsTheBlackTimer() {
        val detector = BlackFrameDetector()
        detector.onFrame(grid(0), 1_000L)
        detector.onFrame(grid(0), 3_500L)
        assertFalse(detector.onFrame(grid(120), 3_600L))
        assertFalse(detector.onFrame(grid(0), 4_000L))
        assertFalse(detector.onFrame(grid(0), 6_900L))
        assertTrue(detector.onFrame(grid(0), 7_000L))
    }

    @Test
    fun resetAllowsANewReport() {
        val detector = BlackFrameDetector()
        detector.onFrame(grid(0), 1_000L)
        assertTrue(detector.onFrame(grid(0), 4_000L))
        detector.reset()
        detector.onFrame(grid(0), 5_000L)
        assertTrue(detector.onFrame(grid(0), 8_000L))
    }

    @Test
    fun ignoresEmptyGrids() {
        val detector = BlackFrameDetector()
        assertFalse(detector.onFrame(IntArray(0), 1_000L))
    }
}
