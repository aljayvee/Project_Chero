package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.chero.autoswipe.engine.CountdownParser
import com.chero.autoswipe.engine.ScreenNodeInfo

data class ExtractedTreeResult(
    val activePackage: String,
    val texts: List<String>,
    val nodes: List<ScreenNodeInfo> = emptyList(),
    val isKeyboardVisible: Boolean = false,
    val hasFocusedEditableNode: Boolean = false,
    val durationMs: Long = 0L,
    val visitedNodes: Int = 0
)

/**
 * Safely traverses active application windows to extract visible text, content descriptions,
 * View IDs, clickability, and screen bounds—strictly excluding Chero's own overlay window.
 *
 * Bounded by both visited-node count and a wall-clock IPC budget so sluggish ad WebViews/Lynx trees
 * can never stall scanning for seconds.
 */
object AccessibilityTreeExtractor {

    private const val MAX_TEXTS = 180
    private const val MAX_NODES = 180
    private const val MAX_VISITED_NODES = 320
    private const val MAX_DEPTH = 22
    private const val DEFAULT_BUDGET_MS = 220L
    private const val CAPTURE_BUDGET_MS = 600L

    fun extract(
        service: AccessibilityService,
        forCapture: Boolean = false
    ): ExtractedTreeResult {
        val startMs = SystemClock.uptimeMillis()
        val deadlineMs = startMs + if (forCapture) CAPTURE_BUDGET_MS else DEFAULT_BUDGET_MS
        val ownPackage = service.packageName
        val dm = service.resources.displayMetrics
        val maxButtonW = (dm.widthPixels * 0.72f).toInt().coerceAtLeast(360)
        val maxButtonH = (dm.heightPixels * 0.25f).toInt().coerceAtLeast(220)

        val collected = LinkedHashSet<String>()
        val collectedNodes = ArrayList<ScreenNodeInfo>(32)
        val visitedWindowIds = HashSet<Int>()
        val state = TraversalState(
            deadlineMs = deadlineMs,
            maxVisitedNodes = if (forCapture) MAX_VISITED_NODES * 2 else MAX_VISITED_NODES,
            maxButtonW = maxButtonW,
            maxButtonH = maxButtonH
        )
        var detectedPackage = ""

        val root = try {
            service.rootInActiveWindow
        } catch (_: Exception) {
            null
        }
        if (root != null) {
            try {
                val rootPkg = root.packageName?.toString().orEmpty()
                if (rootPkg.isNotEmpty() && rootPkg != ownPackage) {
                    detectedPackage = rootPkg
                    visitedWindowIds.add(root.windowId)
                    traverse(root, ownPackage, collected, collectedNodes, 0, ancestorClickable = false, state = state)
                }
            } finally {
                recycleNodeIfNeeded(root)
            }
        }

        var isKeyboardVisible = false
        // Inspect other visible application/overlay windows belonging to the active app
        // (TikTok sometimes puts rewarded ad countdown badges in a separate sub-window),
        // and check whether an IME (soft keyboard) window is currently open.
        val allWindows = try {
            service.windows
        } catch (_: Exception) {
            emptyList()
        }

        val imeRect = Rect()
        for (window in allWindows) {
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                try {
                    window.getBoundsInScreen(imeRect)
                    if (imeRect.width() > 0 && imeRect.height() > 0) {
                        isKeyboardVisible = true
                    }
                } catch (_: Exception) {
                }
                continue
            }
            if (state.isBudgetExceeded()) continue
            if (window.id in visitedWindowIds) continue
            if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
                window.type == AccessibilityWindowInfo.TYPE_SYSTEM
            ) {
                continue
            }
            val wRoot = try {
                window.root
            } catch (_: Exception) {
                null
            } ?: continue

            try {
                val wPkg = wRoot.packageName?.toString().orEmpty()
                if (wPkg.isEmpty() || wPkg == ownPackage) continue

                if (detectedPackage.isEmpty()) {
                    detectedPackage = wPkg
                }
                if (wPkg == detectedPackage) {
                    visitedWindowIds.add(window.id)
                    traverse(wRoot, ownPackage, collected, collectedNodes, 0, ancestorClickable = false, state = state)
                }
            } finally {
                recycleNodeIfNeeded(wRoot)
            }
        }

        return ExtractedTreeResult(
            activePackage = detectedPackage,
            texts = collected.toList(),
            nodes = collectedNodes,
            isKeyboardVisible = isKeyboardVisible,
            hasFocusedEditableNode = state.hasFocusedEditableNode,
            durationMs = (SystemClock.uptimeMillis() - startMs).coerceAtLeast(0L),
            visitedNodes = state.visitedNodes
        )
    }

    private class TraversalState(
        val deadlineMs: Long,
        val maxVisitedNodes: Int,
        val maxButtonW: Int,
        val maxButtonH: Int,
        val tempRect: Rect = Rect(),
        var visitedNodes: Int = 0,
        var hasFocusedEditableNode: Boolean = false
    ) {
        fun isBudgetExceeded(): Boolean {
            if (visitedNodes >= maxVisitedNodes) return true
            // Check clock every 16 nodes to minimize syscall overhead
            return (visitedNodes and 15) == 0 && SystemClock.uptimeMillis() >= deadlineMs
        }
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        ownPackage: String,
        outTexts: MutableSet<String>,
        outNodes: MutableList<ScreenNodeInfo>,
        depth: Int,
        ancestorClickable: Boolean,
        state: TraversalState
    ) {
        if (node == null || depth > MAX_DEPTH || outTexts.size >= MAX_TEXTS || state.isBudgetExceeded()) return
        state.visitedNodes++

        val pkg = node.packageName?.toString()
        if (pkg == ownPackage) return

        val visible = node.isVisibleToUser
        // Prune offscreen/hidden subtrees (e.g. adjacent preloaded TikTok ViewPager videos)
        if (depth > 0 && !visible) return

        var passClickableToChildren = ancestorClickable
        if (visible) {
            if (node.isEditable && (node.isFocused || node.isAccessibilityFocused)) {
                state.hasFocusedEditableNode = true
            }
            val rawText = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val rawDesc = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val viewId = node.viewIdResourceName?.trim()?.takeIf { it.isNotEmpty() }
            val className = node.className?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val selfClickable = node.isClickable

            // Player progress bars: SeekBar / ProgressBar classes, plus custom views whose ID marks
            // them as a progress bar or scrubber (YouTube Shorts' reel_progress_bar, Reels scrubbers)
            val isSeekOrProgressClass = className != null &&
                (className.contains("SeekBar", ignoreCase = true) ||
                    className.contains("ProgressBar", ignoreCase = true))
            val isProgressCandidate = isSeekOrProgressClass || CountdownParser.isPlaybackProgressViewId(viewId)
            val rangeProgress: Float? = if (isProgressCandidate) {
                try {
                    val ri = node.rangeInfo
                    if (ri != null && ri.max > ri.min) {
                        ((ri.current - ri.min) / (ri.max - ri.min)).coerceIn(0f, 1f)
                    } else {
                        // No RangeInfo: some players describe progress as "0:12 of 0:45" or "27%"
                        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            node.stateDescription?.toString()
                        } else {
                            null
                        }
                        CountdownParser.parseProgressDescription(stateDesc)
                            ?: CountdownParser.parseProgressDescription(rawDesc)
                    }
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            // Shorts / Reels feed containers have no text, but their IDs tell AUTO apps to swipe
            val isShortFeedMarker = CountdownParser.isShortFeedViewId(viewId)

            if (rawText != null) outTexts.add(rawText)
            if (rawDesc != null) outTexts.add(rawDesc)

            val needBounds = selfClickable || ancestorClickable || rawText != null || rawDesc != null || rangeProgress != null
            var isButtonSized = false
            var cx = 0
            var cy = 0
            var w = 0
            var h = 0

            if (needBounds && outNodes.size < MAX_NODES) {
                try {
                    node.getBoundsInScreen(state.tempRect)
                    w = state.tempRect.width()
                    h = state.tempRect.height()
                    cx = state.tempRect.centerX()
                    cy = state.tempRect.centerY()
                    isButtonSized = w in 16..state.maxButtonW && h in 16..state.maxButtonH
                } catch (_: Exception) {
                }
            }

            // Only keep horizontal progress bars (ignore square/circular loading spinners)
            val validProgress = if (rangeProgress != null && w > 0 && h > 0 && w >= h * 2) {
                rangeProgress
            } else {
                null
            }

            // Only propagate clickability from button-sized containers (never from full-screen video canvases)
            if (selfClickable) {
                passClickableToChildren = isButtonSized
            }

            val effectiveClickable = (selfClickable || ancestorClickable) && isButtonSized
            val label = rawText ?: rawDesc ?: ""
            if (outNodes.size < MAX_NODES &&
                (label.isNotEmpty() ||
                    (effectiveClickable && viewId != null) ||
                    validProgress != null ||
                    isShortFeedMarker)
            ) {
                outNodes.add(
                    ScreenNodeInfo(
                        text = label,
                        viewId = viewId,
                        isClickable = effectiveClickable,
                        centerX = cx,
                        centerY = cy,
                        width = w,
                        height = h,
                        className = className,
                        progressFraction = validProgress
                    )
                )
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (outTexts.size >= MAX_TEXTS || state.isBudgetExceeded()) break
            val child = try {
                node.getChild(i)
            } catch (_: Exception) {
                null
            }
            if (child != null) {
                try {
                    traverse(child, ownPackage, outTexts, outNodes, depth + 1, passClickableToChildren, state)
                } finally {
                    recycleNodeIfNeeded(child)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleNodeIfNeeded(node: AccessibilityNodeInfo) {
        // On Android 14+ (API 34+), recycle() is a deprecated no-op. On Android 8-13 (common on 4GB budget phones),
        // recycling returns nodes to Android's pool immediately and cuts GC churn during frequent tree walks.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                node.recycle()
            } catch (_: Throwable) {
            }
        }
    }
}
