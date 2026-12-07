package com.chero.autoswipe.engine

import kotlin.math.roundToInt

/**
 * Pure-Kotlin live visual template matcher using nearby (+/-12%) 2-stage coarse-to-fine
 * search and combined Luma + Sobel Edge Zero-Mean Normalized Cross-Correlation (ZNCC).
 */
object VisualTemplateMatcher {

    const val SEARCH_RADIUS_FRAC = 0.12f
    private const val COARSE_STEP_PX = 3
    private const val ULTRA_HIGH_CONFIDENCE = 0.92f

    fun findBestMatch(
        frame: GrayscaleImage,
        rules: List<VisualTargetRule>
    ): VisualMatchResult? {
        if (rules.isEmpty() || !frame.hasUsefulDetail()) return null

        var best: VisualMatchResult? = null
        for (rule in rules) {
            val match = matchRule(frame, rule) ?: continue
            if (best == null || match.score > best.score) {
                best = match
            }
        }
        return best
    }

    private fun matchRule(
        frame: GrayscaleImage,
        rule: VisualTargetRule
    ): VisualMatchResult? {
        var best = searchAroundCenter(frame, rule, rule.centerXFrac, rule.centerYFrac)

        // Optional top-corner mirror check (handles ads whose X switches between top-right and top-left)
        if (rule.mirrorTopCorners && rule.centerYFrac <= 0.35f) {
            val mirroredX = (1f - rule.centerXFrac).coerceIn(0.04f, 0.96f)
            if (kotlin.math.abs(mirroredX - rule.centerXFrac) >= 0.18f) {
                val mirrorMatch = searchAroundCenter(frame, rule, mirroredX, rule.centerYFrac)
                if (mirrorMatch != null && (best == null || mirrorMatch.score > best.score)) {
                    best = mirrorMatch
                }
            }
        }
        return best
    }

    private fun searchAroundCenter(
        frame: GrayscaleImage,
        rule: VisualTargetRule,
        centerXFrac: Float,
        centerYFrac: Float
    ): VisualMatchResult? {
        val outSize = rule.templateWidth.coerceAtLeast(8)
        val boxW = (rule.boxWidthFrac * frame.width).coerceAtLeast(8f)
        val boxH = (rule.boxHeightFrac * frame.height).coerceAtLeast(8f)
        val halfW = boxW * 0.5f
        val halfH = boxH * 0.5f

        val radiusX = (SEARCH_RADIUS_FRAC * frame.width).roundToInt().coerceAtLeast(4)
        val radiusY = (SEARCH_RADIUS_FRAC * frame.height).roundToInt().coerceAtLeast(4)
        val baseCx = (centerXFrac * frame.width).roundToInt()
        val baseCy = (centerYFrac * frame.height).roundToInt()

        val minCx = (baseCx - radiusX).coerceAtLeast(halfW.roundToInt().coerceAtLeast(1))
        val maxCx = (baseCx + radiusX).coerceAtMost((frame.width - halfW.roundToInt() - 1).coerceAtLeast(minCx))
        val minCy = (baseCy - radiusY).coerceAtLeast(halfH.roundToInt().coerceAtLeast(1))
        val maxCy = (baseCy + radiusY).coerceAtMost((frame.height - halfH.roundToInt() - 1).coerceAtLeast(minCy))

        // Extract local Sobel ROI once for this search window (fast < 0.3ms on ~90x150 pixels)
        val roiLeft = (minCx - halfW.roundToInt() - 2).coerceAtLeast(0)
        val roiTop = (minCy - halfH.roundToInt() - 2).coerceAtLeast(0)
        val roiRight = (maxCx + halfW.roundToInt() + 2).coerceAtMost(frame.width)
        val roiBottom = (maxCy + halfH.roundToInt() + 2).coerceAtMost(frame.height)
        val roiW = roiRight - roiLeft
        val roiH = roiBottom - roiTop
        if (roiW < 6 || roiH < 6) return null

        val roiLuma = ByteArray(roiW * roiH)
        for (ry in 0 until roiH) {
            System.arraycopy(frame.luma, (roiTop + ry) * frame.width + roiLeft, roiLuma, ry * roiW, roiW)
        }
        val roiImage = GrayscaleImage(roiW, roiH, roiLuma)
        val roiEdgeImage = GrayscaleImage(roiW, roiH, VisualTemplateMath.computeSobelEdgeMap(roiLuma, roiW, roiH))

        val scratchLuma = ByteArray(outSize * outSize)
        val scratchEdge = ByteArray(outSize * outSize)

        fun evaluateAt(cx: Int, cy: Int): Float {
            val relCx = (cx - roiLeft).toFloat()
            val relCy = (cy - roiTop).toFloat()
            val stepX = boxW / outSize.toFloat()
            val stepY = boxH / outSize.toFloat()
            val startX = relCx - halfW + stepX * 0.5f
            val startY = relCy - halfH + stepY * 0.5f

            for (py in 0 until outSize) {
                val sy = startY + py * stepY
                val row = py * outSize
                for (px in 0 until outSize) {
                    val sx = startX + px * stepX
                    scratchLuma[row + px] = roiImage.sampleBilinear(sx, sy).toByte()
                    scratchEdge[row + px] = roiEdgeImage.sampleBilinear(sx, sy).toByte()
                }
            }
            val lumaZncc = VisualTemplateMath.normalizedCrossCorrelation(rule.lumaTemplate, scratchLuma)
            val edgeZncc = VisualTemplateMath.normalizedCrossCorrelation(rule.edgeTemplate, scratchEdge)
            return VisualTemplateMath.combinedTemplateScore(lumaZncc, edgeZncc)
        }

        // Stage 1: Coarse scan (step = 3px)
        var bestCx = baseCx.coerceIn(minCx, maxCx)
        var bestCy = baseCy.coerceIn(minCy, maxCy)
        var bestScore = evaluateAt(bestCx, bestCy)

        var cy = minCy
        while (cy <= maxCy) {
            var cx = minCx
            while (cx <= maxCx) {
                val score = evaluateAt(cx, cy)
                if (score > bestScore) {
                    bestScore = score
                    bestCx = cx
                    bestCy = cy
                }
                cx += COARSE_STEP_PX
            }
            cy += COARSE_STEP_PX
        }

        // Stage 2: Fine 1px refinement around the coarse peak
        val fineMinX = (bestCx - COARSE_STEP_PX).coerceAtLeast(minCx)
        val fineMaxX = (bestCx + COARSE_STEP_PX).coerceAtMost(maxCx)
        val fineMinY = (bestCy - COARSE_STEP_PX).coerceAtLeast(minCy)
        val fineMaxY = (bestCy + COARSE_STEP_PX).coerceAtMost(maxCy)
        for (fy in fineMinY..fineMaxY) {
            for (fx in fineMinX..fineMaxX) {
                val score = evaluateAt(fx, fy)
                if (score > bestScore) {
                    bestScore = score
                    bestCx = fx
                    bestCy = fy
                }
            }
        }

        return if (bestScore >= rule.matchThreshold) {
            VisualMatchResult(
                rule = rule,
                matchedXFrac = (bestCx.toFloat() / frame.width.toFloat()).coerceIn(0f, 1f),
                matchedYFrac = (bestCy.toFloat() / frame.height.toFloat()).coerceIn(0f, 1f),
                score = bestScore
            )
        } else {
            null
        }
    }

    /**
     * Requires 2 consecutive matches of the same rule within [CONFIRM_WINDOW_MS]
     * (or an ultra-high confidence single-frame score >= 0.92f) so transient video motion
     * never triggers a false tap.
     */
    class VisualMatchConfirmTracker(
        private val confirmWindowMs: Long = 2_800L
    ) {
        private var lastRuleId: String? = null
        private var lastMatchMs: Long = -1L

        fun reset() {
            lastRuleId = null
            lastMatchMs = -1L
        }

        fun onCandidate(match: VisualMatchResult?, nowMs: Long): VisualMatchResult? {
            if (match == null) {
                reset()
                return null
            }
            if (match.score >= ULTRA_HIGH_CONFIDENCE) {
                reset()
                return match
            }
            val sameRule = lastRuleId == match.rule.id
            val withinWindow = lastMatchMs >= 0L && (nowMs - lastMatchMs) in 0L..confirmWindowMs
            return if (sameRule && withinWindow) {
                reset()
                match
            } else {
                lastRuleId = match.rule.id
                lastMatchMs = nowMs
                null
            }
        }
    }
}
