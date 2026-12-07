package com.chero.autoswipe.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class HotspotCandidate(
    val centerXFrac: Float,
    val centerYFrac: Float,
    val boxWidthFrac: Float,
    val boxHeightFrac: Float,
    val score: Float,
    val reason: String
)

data class AutoHeatmapResult(
    val gridCols: Int = AutoHeatmapAnalyzer.DEFAULT_GRID_COLS,
    val gridRows: Int = AutoHeatmapAnalyzer.DEFAULT_GRID_ROWS,
    val heatGrid: FloatArray,
    val candidates: List<HotspotCandidate>
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AutoHeatmapResult) return false
        return gridCols == other.gridCols &&
            gridRows == other.gridRows &&
            heatGrid.contentEquals(other.heatGrid) &&
            candidates == other.candidates
    }

    override fun hashCode(): Int {
        var result = gridCols
        result = 31 * result + gridRows
        result = 31 * result + heatGrid.contentHashCode()
        result = 31 * result + candidates.hashCode()
        return result
    }
}

/**
 * Pure-Kotlin screenshot analyzer that builds a 12x22 candidate ad-button heatmap and ranks
 * snappable hotspot boxes by combining:
 * 1. Compact high-contrast edge blobs in common ad-button zones (top corners, skip-pill bands).
 * 2. Live Accessibility clickable button bounds captured at screenshot time (when available).
 * 3. Historical verified tap-hit density for the same app.
 */
object AutoHeatmapAnalyzer {

    const val DEFAULT_GRID_COLS = 12
    const val DEFAULT_GRID_ROWS = 22
    private const val MAX_CANDIDATES = 5

    private val adButtonHintTokens = listOf(
        "skip", "close", "dismiss", "ad", "next", "cancel", "no thanks", "x"
    )

    fun analyze(
        screenshot: GrayscaleImage,
        capturedNodes: List<ScreenNodeInfo> = emptyList(),
        screenWidthPx: Int = screenshot.width,
        screenHeightPx: Int = screenshot.height,
        historicalTaps: List<TapHeatPoint> = emptyList(),
        gridCols: Int = DEFAULT_GRID_COLS,
        gridRows: Int = DEFAULT_GRID_ROWS
    ): AutoHeatmapResult {
        val grid = FloatArray(gridCols * gridRows)
        val rawCandidates = ArrayList<HotspotCandidate>()

        val edges = VisualTemplateMath.computeSobelEdgeMap(screenshot.luma, screenshot.width, screenshot.height)

        // 1. Visual edge-density & contrast-isolation scoring per cell
        val cellEdgeScores = FloatArray(gridCols * gridRows)
        for (r in 0 until gridRows) {
            val y0 = (r * screenshot.height) / gridRows
            val y1 = (((r + 1) * screenshot.height) / gridRows).coerceAtMost(screenshot.height)
            for (c in 0 until gridCols) {
                val x0 = (c * screenshot.width) / gridCols
                val x1 = (((c + 1) * screenshot.width) / gridCols).coerceAtMost(screenshot.width)
                var edgeSum = 0L
                var strongEdgePixels = 0
                var count = 0
                for (y in y0 until y1) {
                    val rowOff = y * screenshot.width
                    for (x in x0 until x1) {
                        val e = edges[rowOff + x].toInt() and 0xFF
                        edgeSum += e
                        if (e >= 55) strongEdgePixels++
                        count++
                    }
                }
                if (count > 0) {
                    val meanEdge = (edgeSum.toFloat() / (count * 255f)).coerceIn(0f, 1f)
                    val strongRatio = (strongEdgePixels.toFloat() / count.toFloat()).coerceIn(0f, 1f)
                    // Buttons/icons have crisp strokes (moderate-to-high strong edge ratio, not flat empty space)
                    val visualScore = (meanEdge * 1.8f + strongRatio * 1.1f).coerceIn(0f, 1f)
                    cellEdgeScores[r * gridCols + c] = visualScore
                }
            }
        }

        // Apply ad-button zone prior (top corners & lower-right Skip band score higher than central video)
        for (r in 0 until gridRows) {
            val yFrac = (r + 0.5f) / gridRows.toFloat()
            for (c in 0 until gridCols) {
                val xFrac = (c + 0.5f) / gridCols.toFloat()
                val zonePrior = adZonePrior(xFrac, yFrac)
                val edgeScore = cellEdgeScores[r * gridCols + c]
                // Boost compact local peaks (where an icon stands out from calmer neighbors)
                val neighborMean = neighborAverage(cellEdgeScores, gridCols, gridRows, c, r)
                val isolationBoost = (edgeScore - neighborMean * 0.65f).coerceIn(0f, 0.45f)
                val combined = ((edgeScore * 0.65f + isolationBoost) * zonePrior).coerceIn(0f, 1f)
                grid[r * gridCols + c] = combined

                if (combined >= 0.34f && zonePrior >= 0.72f) {
                    val reason = describeZone(xFrac, yFrac, fromNode = false)
                    val boxW = if (yFrac >= 0.62f && xFrac >= 0.62f) 0.19f else 0.11f
                    val boxH = (boxW * (screenshot.width.toFloat() / screenshot.height.toFloat())).coerceIn(0.045f, 0.10f)
                    rawCandidates.add(
                        HotspotCandidate(
                            centerXFrac = xFrac,
                            centerYFrac = yFrac,
                            boxWidthFrac = boxW,
                            boxHeightFrac = boxH,
                            score = combined,
                            reason = reason
                        )
                    )
                }
            }
        }

        // 2. Boost from live Accessibility clickable button bounds (when captured simultaneously)
        val safeW = max(1, screenWidthPx).toFloat()
        val safeH = max(1, screenHeightPx).toFloat()
        for (node in capturedNodes) {
            if (!node.isClickable || !node.hasValidBounds) continue
            val wFrac = (node.width / safeW).coerceIn(0.03f, 0.6f)
            val hFrac = (node.height / safeH).coerceIn(0.02f, 0.25f)
            // Ignore huge full-width banners or tiny noise
            if (wFrac > 0.45f || hFrac > 0.14f) continue

            val cxFrac = (node.centerX / safeW).coerceIn(0.02f, 0.98f)
            val cyFrac = (node.centerY / safeH).coerceIn(0.02f, 0.98f)
            val lowerText = node.text.trim().lowercase()
            val lowerId = node.viewId?.trim()?.lowercase().orEmpty()
            val hasAdHint = adButtonHintTokens.any { lowerText.contains(it) || lowerId.contains(it) }
            val isCornerIcon = (cyFrac <= 0.24f && (cxFrac <= 0.24f || cxFrac >= 0.76f)) ||
                (cyFrac in 0.64f..0.88f && cxFrac >= 0.62f)

            val nodeScore = when {
                hasAdHint -> 0.96f
                isCornerIcon -> 0.86f
                else -> 0.62f * adZonePrior(cxFrac, cyFrac)
            }.coerceIn(0f, 1f)

            if (nodeScore >= 0.48f) {
                stampHeat(grid, gridCols, gridRows, cxFrac, cyFrac, nodeScore)
                val labelHint = when {
                    node.text.isNotBlank() && node.text.length <= 18 -> "Button: ${node.text}"
                    else -> describeZone(cxFrac, cyFrac, fromNode = true)
                }
                rawCandidates.add(
                    HotspotCandidate(
                        centerXFrac = cxFrac,
                        centerYFrac = cyFrac,
                        boxWidthFrac = wFrac.coerceIn(0.085f, 0.24f),
                        boxHeightFrac = hFrac.coerceIn(0.045f, 0.11f),
                        score = nodeScore,
                        reason = labelHint
                    )
                )
            }
        }

        // 3. Overlay historical verified tap heat (gentle boost so past hits light up on the heatmap)
        if (historicalTaps.isNotEmpty()) {
            val tapGrid = buildTapHistoryHeatmap(historicalTaps, gridCols, gridRows)
            for (i in grid.indices) {
                if (tapGrid[i] > 0f) {
                    grid[i] = max(grid[i], (tapGrid[i] * 0.82f).coerceIn(0f, 1f))
                }
            }
        }

        // Normalize grid smoothly to [0..1]
        var maxHeat = 0f
        for (v in grid) if (v > maxHeat) maxHeat = v
        if (maxHeat > 0.01f) {
            for (i in grid.indices) {
                grid[i] = (grid[i] / maxHeat).coerceIn(0f, 1f)
            }
        }

        // Non-maximum suppression to keep up to MAX_CANDIDATES spatially distinct hotspots
        val picked = ArrayList<HotspotCandidate>(MAX_CANDIDATES)
        for (cand in rawCandidates.sortedByDescending { it.score }) {
            if (picked.size >= MAX_CANDIDATES) break
            val tooClose = picked.any { existing ->
                abs(existing.centerXFrac - cand.centerXFrac) < 0.14f &&
                    abs(existing.centerYFrac - cand.centerYFrac) < 0.08f
            }
            if (!tooClose) {
                picked.add(cand)
            }
        }

        return AutoHeatmapResult(
            gridCols = gridCols,
            gridRows = gridRows,
            heatGrid = grid,
            candidates = picked
        )
    }

    /**
     * Builds a normalized 12x22 heat density grid strictly from real recorded tap coordinates.
     */
    fun buildTapHistoryHeatmap(
        points: List<TapHeatPoint>,
        gridCols: Int = DEFAULT_GRID_COLS,
        gridRows: Int = DEFAULT_GRID_ROWS
    ): FloatArray {
        val grid = FloatArray(gridCols * gridRows)
        if (points.isEmpty()) return grid
        for (pt in points) {
            stampHeat(grid, gridCols, gridRows, pt.xFrac, pt.yFrac, 1.0f, additive = true)
        }
        var maxVal = 0f
        for (v in grid) if (v > maxVal) maxVal = v
        if (maxVal > 0f) {
            for (i in grid.indices) {
                grid[i] = (grid[i] / maxVal).coerceIn(0f, 1f)
            }
        }
        return grid
    }

    private fun adZonePrior(xFrac: Float, yFrac: Float): Float {
        // Ignore system status bar top sliver (< 3%) and bottom gesture nav sliver (> 95%)
        if (yFrac < 0.03f || yFrac > 0.95f) return 0.12f
        // Top-right & top-left close X / ad-skip corners
        if (yFrac in 0.04f..0.22f && (xFrac >= 0.72f || xFrac <= 0.28f)) return 1.0f
        // Lower-right YouTube / streaming Skip Ad pill zone
        if (yFrac in 0.58f..0.88f && xFrac >= 0.64f) return 0.92f
        // Upper horizontal ad banner / close bar
        if (yFrac in 0.04f..0.24f) return 0.75f
        // Bottom action strip
        if (yFrac in 0.78f..0.93f) return 0.65f
        // Center video canvas (lowest prior to avoid faces/subtitles)
        return 0.25f
    }

    private fun describeZone(xFrac: Float, yFrac: Float, fromNode: Boolean): String {
        val prefix = if (fromNode) "Tappable" else "Icon"
        return when {
            yFrac <= 0.26f && xFrac >= 0.66f -> "Top-right $prefix"
            yFrac <= 0.26f && xFrac <= 0.34f -> "Top-left $prefix"
            yFrac >= 0.58f && xFrac >= 0.62f -> "Lower-right $prefix"
            yFrac >= 0.75f -> "Bottom $prefix"
            else -> "Ad $prefix"
        }
    }

    private fun neighborAverage(grid: FloatArray, cols: Int, rows: Int, cx: Int, cy: Int): Float {
        var sum = 0f
        var count = 0
        for (dy in -1..1) {
            val ny = cy + dy
            if (ny !in 0 until rows) continue
            for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = cx + dx
                if (nx !in 0 until cols) continue
                sum += grid[ny * cols + nx]
                count++
            }
        }
        return if (count > 0) sum / count else 0f
    }

    private fun stampHeat(
        grid: FloatArray,
        cols: Int,
        rows: Int,
        xFrac: Float,
        yFrac: Float,
        weight: Float,
        additive: Boolean = false
    ) {
        val col = (xFrac * cols).toInt().coerceIn(0, cols - 1)
        val row = (yFrac * rows).toInt().coerceIn(0, rows - 1)
        for (dy in -1..1) {
            val r = row + dy
            if (r !in 0 until rows) continue
            for (dx in -1..1) {
                val c = col + dx
                if (c !in 0 until cols) continue
                val falloff = if (dx == 0 && dy == 0) 1.0f else if (abs(dx) + abs(dy) == 1) 0.55f else 0.28f
                val idx = r * cols + c
                val v = weight * falloff
                grid[idx] = if (additive) grid[idx] + v else max(grid[idx], min(1f, v))
            }
        }
    }
}
