package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFrameFingerprintTest {

    private fun makePatternFrame(
        seed: Int,
        timestampMs: Long,
        w: Int = 24,
        h: Int = 36
    ): VideoFrameFingerprint {
        val buf = ByteArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            (((x * 17 + y * 31 + seed * 53) % 240) + 8).toByte()
        }
        return VideoFrameFingerprint(w, h, buf, timestampMs)
    }

    private fun makeSolidFrame(value: Int, timestampMs: Long, w: Int = 24, h: Int = 36): VideoFrameFingerprint {
        return VideoFrameFingerprint(w, h, ByteArray(w * h) { value.toByte() }, timestampMs)
    }

    @Test
    fun `identical frames produce zero diff and full similarity`() {
        val a = makePatternFrame(seed = 1, timestampMs = 1000L)
        val b = makePatternFrame(seed = 1, timestampMs = 2000L)
        assertEquals(0f, VideoFrameFingerprint.meanAbsDiff(a, b), 0.0001f)
        assertEquals(1f, VideoFrameFingerprint.similarity(a, b), 0.0001f)
    }

    @Test
    fun `inverted frames produce high diff and low similarity`() {
        val dark = makeSolidFrame(10, 1000L)
        val bright = makeSolidFrame(245, 2000L)
        val diff = VideoFrameFingerprint.meanAbsDiff(dark, bright)
        assertTrue("Expected large diff, got $diff", diff > 0.90f)
        assertTrue(VideoFrameFingerprint.similarity(dark, bright) < 0.10f)
    }

    @Test
    fun `solid flat frames fail useful detail check while textured frames pass`() {
        val black = makeSolidFrame(0, 1000L)
        val white = makeSolidFrame(255, 1000L)
        val textured = makePatternFrame(seed = 3, timestampMs = 1000L)

        assertFalse(VideoFrameFingerprint.hasUsefulDetail(black))
        assertFalse(VideoFrameFingerprint.hasUsefulDetail(white))
        assertTrue(VideoFrameFingerprint.hasUsefulDetail(textured))
    }
}
