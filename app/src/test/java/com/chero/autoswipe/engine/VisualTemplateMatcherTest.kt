package com.chero.autoswipe.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VisualTemplateMatcherTest {

    private fun makeCanvas(w: Int = 180, h: Int = 360, bg: Int = 32): ByteArray {
        return ByteArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            // Subtle background gradient so canvas has real scene variation (not flat zero-variance)
            (bg + ((x * 20) / w) + ((y * 25) / h)).coerceIn(0, 255).toByte()
        }
    }

    /**
     * Draws a crisp circular badge with an X close icon centered at (cx, cy).
     */
    private fun drawCloseXIcon(
        buf: ByteArray,
        w: Int,
        h: Int,
        cx: Int,
        cy: Int,
        radius: Int = 12,
        circleLuma: Int = 20,
        strokeLuma: Int = 245
    ) {
        for (y in (cy - radius)..(cy + radius)) {
            if (y !in 0 until h) continue
            for (x in (cx - radius)..(cx + radius)) {
                if (x !in 0 until w) continue
                val dx = x - cx
                val dy = y - cy
                val distSq = dx * dx + dy * dy
                if (distSq <= radius * radius) {
                    val onRing = distSq >= (radius - 2) * (radius - 2)
                    val arm = radius - 4
                    val onDiag = abs(dx) <= arm && abs(dy) <= arm && (abs(dx - dy) <= 1 || abs(dx + dy) <= 1)
                    buf[y * w + x] = (if (onDiag || onRing) strokeLuma else circleLuma).toByte()
                }
            }
        }
    }

    private fun makeRuleFromCanvas(
        canvas: GrayscaleImage,
        centerXFrac: Float,
        centerYFrac: Float,
        boxWFrac: Float = 0.16f,
        boxHFrac: Float = 0.08f,
        mirrorTopCorners: Boolean = false
    ): VisualTargetRule {
        val (lumaTpl, edgeTpl) = VisualTemplateMath.extractTemplate(
            source = canvas,
            centerXFrac = centerXFrac,
            centerYFrac = centerYFrac,
            boxWidthFrac = boxWFrac,
            boxHeightFrac = boxHFrac
        )
        return VisualTargetRule(
            id = "tpl_x_1",
            label = "Top-right X",
            packageName = "com.storymatrix.drama",
            action = VisualTargetAction.TAP_TARGET,
            centerXFrac = centerXFrac,
            centerYFrac = centerYFrac,
            boxWidthFrac = boxWFrac,
            boxHeightFrac = boxHFrac,
            mirrorTopCorners = mirrorTopCorners,
            lumaTemplate = lumaTpl,
            edgeTemplate = edgeTpl
        )
    }

    @Test
    fun `matches identical and shifted close X icon within nearby search region`() {
        val w = 180
        val h = 360
        val refBuf = makeCanvas(w, h)
        drawCloseXIcon(refBuf, w, h, cx = 158, cy = 32)
        val refImg = GrayscaleImage(w, h, refBuf)

        val rule = makeRuleFromCanvas(refImg, centerXFrac = 158f / w, centerYFrac = 32f / h)

        // Exact match
        val exact = VisualTemplateMatcher.findBestMatch(refImg, listOf(rule))
        assertNotNull(exact)
        assertTrue("Expected > 0.95 score, got ${exact!!.score}", exact.score > 0.95f)

        // Shifted by (-10px, +14px) (~5.5% X, ~3.9% Y) -> still inside +/-12% search radius!
        val shiftedBuf = makeCanvas(w, h, bg = 90) // brighter background too!
        drawCloseXIcon(shiftedBuf, w, h, cx = 148, cy = 46)
        val shiftedImg = GrayscaleImage(w, h, shiftedBuf)

        val shifted = VisualTemplateMatcher.findBestMatch(shiftedImg, listOf(rule))
        assertNotNull("Expected shifted icon to match", shifted)
        assertEquals(148f / w, shifted!!.matchedXFrac, 0.025f)
        assertEquals(46f / h, shifted.matchedYFrac, 0.025f)
    }

    @Test
    fun `handles inverted polarity background and rejects solid black FLAG_SECURE frames`() {
        val w = 180
        val h = 360
        val refBuf = makeCanvas(w, h, bg = 24)
        drawCloseXIcon(refBuf, w, h, cx = 158, cy = 32, circleLuma = 18, strokeLuma = 245)
        val rule = makeRuleFromCanvas(GrayscaleImage(w, h, refBuf), 158f / w, 32f / h)

        // Inverted polarity: dark X on bright white badge
        val invBuf = makeCanvas(w, h, bg = 210)
        drawCloseXIcon(invBuf, w, h, cx = 158, cy = 32, circleLuma = 245, strokeLuma = 18)
        val invMatch = VisualTemplateMatcher.findBestMatch(GrayscaleImage(w, h, invBuf), listOf(rule))
        assertNotNull("Expected inverted-polarity icon to match via Sobel edge ZNCC", invMatch)

        // Blank FLAG_SECURE all-black frame -> MUST return null
        val blackFrame = GrayscaleImage(w, h, ByteArray(w * h) { 0 })
        assertNull(VisualTemplateMatcher.findBestMatch(blackFrame, listOf(rule)))
    }

    @Test
    fun `mirrorTopCorners finds top-right X when it moves to top-left, but ignores screen center`() {
        val w = 180
        val h = 360
        val refBuf = makeCanvas(w, h)
        drawCloseXIcon(refBuf, w, h, cx = 158, cy = 32)
        val rule = makeRuleFromCanvas(GrayscaleImage(w, h, refBuf), 158f / w, 32f / h, mirrorTopCorners = true)

        // Icon moved to top-left (x = 22, y = 32)
        val leftBuf = makeCanvas(w, h)
        drawCloseXIcon(leftBuf, w, h, cx = 22, cy = 32)
        val mirrorMatch = VisualTemplateMatcher.findBestMatch(GrayscaleImage(w, h, leftBuf), listOf(rule))
        assertNotNull("Expected mirrored top-left icon to match", mirrorMatch)
        assertTrue(mirrorMatch!!.matchedXFrac < 0.25f)

        // Icon placed in center of video (x = 90, y = 180) -> MUST NOT match top-corner rule
        val centerBuf = makeCanvas(w, h)
        drawCloseXIcon(centerBuf, w, h, cx = 90, cy = 180)
        assertNull(VisualTemplateMatcher.findBestMatch(GrayscaleImage(w, h, centerBuf), listOf(rule)))
    }

    @Test
    fun `VisualMatchConfirmTracker requires 2 consecutive moderate hits or 1 ultra-high hit`() {
        val w = 180
        val h = 360
        val refBuf = makeCanvas(w, h)
        drawCloseXIcon(refBuf, w, h, cx = 158, cy = 32)
        val rule = makeRuleFromCanvas(GrayscaleImage(w, h, refBuf), 158f / w, 32f / h)
        val tracker = VisualTemplateMatcher.VisualMatchConfirmTracker(confirmWindowMs = 2_500L)

        val moderate = VisualMatchResult(rule, 0.88f, 0.09f, 0.84f)
        // First hit -> waits for confirmation
        assertNull(tracker.onCandidate(moderate, 1_000L))
        // Second consecutive hit within window -> confirmed!
        val confirmed = tracker.onCandidate(moderate, 2_200L)
        assertNotNull(confirmed)

        // Stale gap (> 2500ms) -> resets instead of firing
        assertNull(tracker.onCandidate(moderate, 5_000L))
        assertNull(tracker.onCandidate(moderate, 8_500L))

        // Ultra-high confidence (>= 0.92) -> fires immediately
        val ultra = VisualMatchResult(rule, 0.88f, 0.09f, 0.95f)
        assertNotNull(tracker.onCandidate(ultra, 9_000L))
    }

    @Test
    fun `AutoHeatmapAnalyzer surfaces top-right X icon and clickable Skip node as top candidates`() {
        val w = 180
        val h = 360
        val buf = makeCanvas(w, h, bg = 24)
        drawCloseXIcon(buf, w, h, cx = 158, cy = 34)
        val skipNode = ScreenNodeInfo(
            text = "Skip",
            isClickable = true,
            centerX = 920,
            centerY = 1850,
            width = 180,
            height = 75
        )

        val result = AutoHeatmapAnalyzer.analyze(
            screenshot = GrayscaleImage(w, h, buf),
            capturedNodes = listOf(skipNode),
            screenWidthPx = 1080,
            screenHeightPx = 2400
        )

        assertTrue("Expected at least 1 hotspot candidate", result.candidates.isNotEmpty())
        assertTrue(
            "Expected clickable Skip candidate near lower-right",
            result.candidates.any { it.centerXFrac > 0.75f && it.centerYFrac > 0.70f }
        )
        assertTrue(
            "Expected non-zero heat in top-right cell",
            result.heatGrid[1 * result.gridCols + (result.gridCols - 2)] > 0.2f ||
                result.heatGrid[2 * result.gridCols + (result.gridCols - 2)] > 0.2f
        )
    }
}
