package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraDirectionalWaveDetectorTest {

    private fun frameWithBandAt(
        width: Int = CameraDirectionalWaveDetector.DEFAULT_WIDTH,
        height: Int = CameraDirectionalWaveDetector.DEFAULT_HEIGHT,
        bandCenterRow: Int,
        bandHalfHeight: Int = 3,
        bg: Int = 40,
        fg: Int = 210
    ): IntArray {
        val out = IntArray(width * height) { bg }
        val rStart = (bandCenterRow - bandHalfHeight).coerceAtLeast(0)
        val rEnd = (bandCenterRow + bandHalfHeight).coerceAtMost(height - 1)
        for (r in rStart..rEnd) {
            val offset = r * width
            for (c in 3 until (width - 3)) {
                out[offset + c] = fg
            }
        }
        return out
    }

    @Test
    fun `detects physical wave UP when hand motion moves from bottom toward top`() {
        val detector = CameraDirectionalWaveDetector()
        val blank = IntArray(detector.width * detector.height) { 40 }

        detector.onFrame(blank, 0L)
        val rows = listOf(22, 19, 16, 13, 10)
        var emitted = CameraWaveDirection.NONE
        rows.forEachIndexed { idx, row ->
            val decision = detector.onFrame(frameWithBandAt(bandCenterRow = row), (idx + 1) * 75L)
            if (decision.direction != CameraWaveDirection.NONE) {
                emitted = decision.direction
            }
        }
        assertEquals(CameraWaveDirection.UP, emitted)
    }

    @Test
    fun `detects physical wave DOWN when hand motion moves from top toward bottom`() {
        val detector = CameraDirectionalWaveDetector()
        val blank = IntArray(detector.width * detector.height) { 40 }

        detector.onFrame(blank, 0L)
        val rows = listOf(10, 13, 16, 19, 22)
        var emitted = CameraWaveDirection.NONE
        rows.forEachIndexed { idx, row ->
            val decision = detector.onFrame(frameWithBandAt(bandCenterRow = row), (idx + 1) * 75L)
            if (decision.direction != CameraWaveDirection.NONE) {
                emitted = decision.direction
            }
        }
        assertEquals(CameraWaveDirection.DOWN, emitted)
    }

    @Test
    fun `detects wave DOWN accurately even when a forearm occupies the lower frame`() {
        val detector = CameraDirectionalWaveDetector()
        val w = detector.width
        val h = detector.height

        fun frameWithHandAndForearm(topEdgeRow: Int): IntArray {
            val out = IntArray(w * h) { 40 }
            for (r in topEdgeRow.coerceIn(0, h - 1) until h) {
                val offset = r * w
                // Textured palm/sleeve pattern moving down with the hand
                val shade = if ((r - topEdgeRow) % 3 == 0) 210 else 155
                for (c in 5 until (w - 5)) {
                    out[offset + c] = shade
                }
            }
            return out
        }

        detector.onFrame(frameWithHandAndForearm(6), 0L)
        var emitted = CameraWaveDirection.NONE
        listOf(9, 12, 15, 18).forEachIndexed { idx, topRow ->
            val d = detector.onFrame(frameWithHandAndForearm(topRow), (idx + 1) * 75L)
            if (d.direction != CameraWaveDirection.NONE) {
                emitted = d.direction
            }
        }
        assertEquals(CameraWaveDirection.DOWN, emitted)
    }

    @Test
    fun `suppresses return stroke during cooldown after emitting a wave`() {
        val detector = CameraDirectionalWaveDetector()
        val blank = IntArray(detector.width * detector.height) { 40 }

        detector.onFrame(blank, 0L)
        var upTime = 0L
        listOf(22, 19, 16, 13).forEachIndexed { idx, row ->
            val t = (idx + 1) * 75L
            val d = detector.onFrame(frameWithBandAt(bandCenterRow = row), t)
            if (d.direction == CameraWaveDirection.UP) upTime = t
        }
        assertTrue(upTime > 0L)

        // Immediately bring hand back down inside the 1000ms cooldown -> must NOT fire DOWN
        var falseDown = false
        listOf(13, 16, 19, 22).forEachIndexed { idx, row ->
            val d = detector.onFrame(frameWithBandAt(bandCenterRow = row), upTime + (idx + 1) * 80L)
            if (d.direction != CameraWaveDirection.NONE) falseDown = true
        }
        assertEquals(false, falseDown)
    }

    @Test
    fun `ignores uniform global lighting exposure jumps`() {
        val detector = CameraDirectionalWaveDetector()
        val dark = IntArray(detector.width * detector.height) { 50 }
        val bright = IntArray(detector.width * detector.height) { 180 }

        detector.onFrame(dark, 0L)
        val d1 = detector.onFrame(bright, 80L)
        val d2 = detector.onFrame(dark, 160L)
        val d3 = detector.onFrame(bright, 240L)

        assertEquals(CameraWaveDirection.NONE, d1.direction)
        assertEquals(CameraWaveDirection.NONE, d2.direction)
        assertEquals(CameraWaveDirection.NONE, d3.direction)
    }

    @Test
    fun `maps portrait top and bottom accurately for all sensor orientations`() {
        // 270 deg (standard Android front camera): portrait top (v=0) is srcX = width-1, bottom (v=1) is srcX = 0
        assertEquals(159 to 0, FrontCameraOrientationMapper.mapToSource(0f, 0f, 160, 120, 270))
        assertEquals(0 to 0, FrontCameraOrientationMapper.mapToSource(0f, 1f, 160, 120, 270))

        // 90 deg: portrait top (v=0) is srcX = 0, bottom (v=1) is srcX = width-1
        assertEquals(0 to 119, FrontCameraOrientationMapper.mapToSource(0f, 0f, 160, 120, 90))
        assertEquals(159 to 119, FrontCameraOrientationMapper.mapToSource(0f, 1f, 160, 120, 90))

        // 0 deg: portrait top (v=0) is srcY = 0, bottom (v=1) is srcY = height-1
        assertEquals(0 to 0, FrontCameraOrientationMapper.mapToSource(0f, 0f, 160, 120, 0))
        assertEquals(0 to 119, FrontCameraOrientationMapper.mapToSource(0f, 1f, 160, 120, 0))
    }
}
