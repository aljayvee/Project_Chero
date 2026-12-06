package com.chero.autoswipe.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrOverlayFilterTest {

    @Test
    fun `excludes OCR text overlapping Chero floating pill after bitmap downscaling`() {
        // Screen is 1080px wide, downscaled to 720px -> scale = 720/1080 = 0.6667f
        // Overlay sits at top-right: [760, 220, 1060, 320] in screen coordinates
        // Scaled overlay rect is roughly [506, 146, 706, 213]
        val scale = 720f / 1080f

        // OCR line reading "Ad · 5s" inside Chero's own pill
        val insidePill = OcrOverlayFilter.overlapsScaledExclusion(
            boxLeft = 520,
            boxTop = 160,
            boxRight = 660,
            boxBottom = 195,
            excludeLeft = 760,
            excludeTop = 220,
            excludeRight = 1060,
            excludeBottom = 320,
            scale = scale
        )
        assertTrue("OCR text inside Chero's floating pill must be excluded", insidePill)

        // Actual TikTok ad timer at top-left [40, 80, 140, 110] in scaled space
        val realTikTokTimer = OcrOverlayFilter.overlapsScaledExclusion(
            boxLeft = 40,
            boxTop = 80,
            boxRight = 140,
            boxBottom = 110,
            excludeLeft = 760,
            excludeTop = 220,
            excludeRight = 1060,
            excludeBottom = 320,
            scale = scale
        )
        assertFalse("Real TikTok ad countdown outside pill must NOT be excluded", realTikTokTimer)
    }

    @Test
    fun `ignores empty or invalid exclusion bounds`() {
        val result = OcrOverlayFilter.overlapsScaledExclusion(
            boxLeft = 10,
            boxTop = 10,
            boxRight = 100,
            boxBottom = 50,
            excludeLeft = 0,
            excludeTop = 0,
            excludeRight = 0,
            excludeBottom = 0,
            scale = 1f
        )
        assertFalse(result)
    }
}
