package com.chero.autoswipe.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.PendingVisualCapture
import com.chero.autoswipe.engine.AutoHeatmapAnalyzer
import com.chero.autoswipe.engine.TapHeatPoint
import com.chero.autoswipe.engine.VisualCropPreset
import com.chero.autoswipe.engine.VisualTargetAction
import com.chero.autoswipe.engine.VisualTargetRule
import com.chero.autoswipe.engine.VisualTemplateMath
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VisualTargetEditorSheet(
    capture: PendingVisualCapture,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialCandidate = capture.heatmap.candidates.firstOrNull()
    val aspect = (capture.bitmap.width.toFloat() / capture.bitmap.height.toFloat().coerceAtLeast(1f))
        .coerceIn(0.38f, 1.8f)

    var centerX by remember(capture.capturedAtMs) {
        mutableFloatStateOf(initialCandidate?.centerXFrac ?: 0.88f)
    }
    var centerY by remember(capture.capturedAtMs) {
        mutableFloatStateOf(initialCandidate?.centerYFrac ?: 0.10f)
    }
    var cropPreset by remember(capture.capturedAtMs) {
        mutableStateOf(VisualCropPreset.MEDIUM)
    }
    var showHeatmap by remember(capture.capturedAtMs) { mutableStateOf(true) }
    var targetLabel by remember(capture.capturedAtMs) {
        mutableStateOf(initialCandidate?.reason ?: "Ad skip button")
    }
    var selectedAction by remember(capture.capturedAtMs) {
        mutableStateOf(VisualTargetAction.TAP_TARGET)
    }
    val hasAppPackage = capture.packageName.isNotBlank()
    var applyToAllApps by remember(capture.capturedAtMs) {
        mutableStateOf(!hasAppPackage)
    }
    var mirrorTopCorners by remember(capture.capturedAtMs) {
        mutableStateOf((initialCandidate?.centerYFrac ?: 0.10f) <= 0.35f)
    }

    val boxWFrac = cropPreset.widthFrac
    val boxHFrac = (boxWFrac * aspect).coerceIn(0.045f, 0.22f)

    val screenshotImage = remember(capture.bitmap) { capture.bitmap.asImageBitmap() }
    val zoomedPreview = remember(capture.bitmap, centerX, centerY, boxWFrac, boxHFrac) {
        cropZoomPreview(capture.bitmap, centerX, centerY, boxWFrac, boxHFrac)?.asImageBitmap()
    }

    val xPct = (centerX * 100f).roundToInt()
    val yPct = (centerY * 100f).roundToInt()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetCornerShape,
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
        scrimColor = semantic.scrim,
        tonalElevation = 0.dp,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Visual button target",
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Tap a highlighted hotspot or drag the finger marker onto the ad button.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_x),
                        contentDescription = "Close",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                CheroTonalGroup(contentPadding = PaddingValues(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.surfaceContainerHighest)
                                .border(1.dp, scheme.outline, RoundedCornerShape(8.dp))
                        ) {
                            if (zoomedPreview != null) {
                                Image(
                                    bitmap = zoomedPreview,
                                    contentDescription = "Cropped target preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Finger target crop",
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "X ${xPct}% · Y ${yPct}% · ${cropPreset.label}",
                                style = TabularNumberMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            onClick = { showHeatmap = !showHeatmap },
                            shape = ChipCornerShape,
                            color = if (showHeatmap) scheme.primary else scheme.surface,
                            border = if (showHeatmap) null else BorderStroke(1.dp, scheme.outline),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (showHeatmap) "Heatmap On" else "Heatmap Off",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (showHeatmap) scheme.onPrimary else scheme.onSurface
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .aspectRatio(aspect)
                            .clip(ContainerCornerShape)
                            .background(scheme.surfaceContainerHighest)
                            .border(1.dp, scheme.outline, ContainerCornerShape)
                            .pointerInput(capture.capturedAtMs) {
                                detectTapGestures { offset ->
                                    val tapX = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0.04f, 0.96f)
                                    val tapY = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0.04f, 0.96f)
                                    val snapped = capture.heatmap.candidates.firstOrNull { cand ->
                                        abs(cand.centerXFrac - tapX) < 0.08f && abs(cand.centerYFrac - tapY) < 0.05f
                                    }
                                    if (snapped != null) {
                                        centerX = snapped.centerXFrac
                                        centerY = snapped.centerYFrac
                                        targetLabel = snapped.reason
                                    } else {
                                        centerX = tapX
                                        centerY = tapY
                                    }
                                }
                            }
                            .pointerInput(capture.capturedAtMs) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    val pos = change.position
                                    centerX = (pos.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0.04f, 0.96f)
                                    centerY = (pos.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0.04f, 0.96f)
                                }
                            }
                    ) {
                        Image(
                            bitmap = screenshotImage,
                            contentDescription = "Captured ad screenshot",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height

                            // 1. Auto-heatmap density cells
                            if (showHeatmap) {
                                val cols = capture.heatmap.gridCols
                                val rows = capture.heatmap.gridRows
                                val cellW = w / cols.toFloat()
                                val cellH = h / rows.toFloat()
                                for (r in 0 until rows) {
                                    for (c in 0 until cols) {
                                        val intensity = capture.heatmap.heatGrid[r * cols + c]
                                        if (intensity < 0.20f) continue
                                        val heatColor = heatCellColor(intensity)
                                        drawRect(
                                            color = heatColor,
                                            topLeft = Offset(c * cellW, r * cellH),
                                            size = Size(cellW + 0.5f, cellH + 0.5f)
                                        )
                                    }
                                }

                                // Candidate hotspot outlines
                                for (cand in capture.heatmap.candidates) {
                                    val cw = cand.boxWidthFrac * w
                                    val ch = cand.boxHeightFrac * h
                                    val cx = cand.centerXFrac * w
                                    val cy = cand.centerYFrac * h
                                    drawRoundRect(
                                        color = Color(0xE6F59E0B),
                                        topLeft = Offset(cx - cw * 0.5f, cy - ch * 0.5f),
                                        size = Size(cw, ch),
                                        cornerRadius = CornerRadius(6.dp.toPx()),
                                        style = Stroke(width = 1.5.dp.toPx())
                                    )
                                }
                            }

                            // 2. Draggable Finger Target Reticle + Crop Box
                            val tx = centerX * w
                            val ty = centerY * h
                            val bw = boxWFrac * w
                            val bh = boxHFrac * h

                            // Outer dark contrast stroke + inner bright crop box
                            drawRoundRect(
                                color = Color(0xCC14161A),
                                topLeft = Offset(tx - bw * 0.5f, ty - bh * 0.5f),
                                size = Size(bw, bh),
                                cornerRadius = CornerRadius(6.dp.toPx()),
                                style = Stroke(width = 3.5.dp.toPx())
                            )
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(tx - bw * 0.5f, ty - bh * 0.5f),
                                size = Size(bw, bh),
                                cornerRadius = CornerRadius(6.dp.toPx()),
                                style = Stroke(
                                    width = 1.6.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                                )
                            )

                            // Finger-tip center crosshair
                            val ringR = 11.dp.toPx()
                            drawCircle(
                                color = Color(0xCC14161A),
                                radius = ringR + 1.5.dp.toPx(),
                                center = Offset(tx, ty),
                                style = Stroke(width = 3.dp.toPx())
                            )
                            drawCircle(
                                color = Color.White,
                                radius = ringR,
                                center = Offset(tx, ty),
                                style = Stroke(width = 1.8.dp.toPx())
                            )
                            drawCircle(
                                color = Color(0xFFF59E0B),
                                radius = 3.5.dp.toPx(),
                                center = Offset(tx, ty)
                            )
                        }
                    }
                }

                if (capture.heatmap.candidates.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Auto-detected hotspots (tap to snap)",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        capture.heatmap.candidates.forEachIndexed { idx, cand ->
                            val isSelected = abs(cand.centerXFrac - centerX) < 0.03f &&
                                abs(cand.centerYFrac - centerY) < 0.03f
                            Surface(
                                onClick = {
                                    centerX = cand.centerXFrac
                                    centerY = cand.centerYFrac
                                    targetLabel = cand.reason
                                },
                                shape = ChipCornerShape,
                                color = if (isSelected) scheme.primary else scheme.surfaceContainerLow,
                                border = if (isSelected) null else BorderStroke(1.dp, scheme.outlineVariant),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${cand.reason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isSelected) scheme.onPrimary else scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Target box size",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                CheroSegmentedControl(
                    options = VisualCropPreset.entries.map { it.label },
                    selectedIndex = VisualCropPreset.entries.indexOf(cropPreset).coerceAtLeast(0),
                    onSelect = { idx -> cropPreset = VisualCropPreset.entries[idx] }
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "When Chero sees this image",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                CheroSegmentedControl(
                    options = listOf(
                        VisualTargetAction.TAP_TARGET.label,
                        VisualTargetAction.SWIPE_UP.label
                    ),
                    selectedIndex = if (selectedAction == VisualTargetAction.TAP_TARGET) 0 else 1,
                    onSelect = { idx ->
                        selectedAction = if (idx == 0) VisualTargetAction.TAP_TARGET else VisualTargetAction.SWIPE_UP
                    }
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (hasAppPackage) {
                    Text(
                        text = "Where to match",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    CheroSegmentedControl(
                        options = listOf("${capture.appLabel} only", "All apps"),
                        selectedIndex = if (applyToAllApps) 1 else 0,
                        onSelect = { idx -> applyToAllApps = idx == 1 }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                if (centerY <= 0.35f) {
                    CheroTonalGroup {
                        CheroSwitchRow(
                            title = "Check both top corners",
                            subtitle = "Also matches if this icon flips between top-right and top-left",
                            checked = mirrorTopCorners,
                            onCheckedChange = { mirrorTopCorners = it }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                OutlinedTextField(
                    value = targetLabel,
                    onValueChange = { targetLabel = it },
                    label = { Text("Target name") },
                    singleLine = true,
                    shape = ControlCornerShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = scheme.surface,
                        unfocusedContainerColor = scheme.surface,
                        focusedBorderColor = scheme.primary,
                        unfocusedBorderColor = scheme.outline,
                        focusedTextColor = scheme.onSurface,
                        unfocusedTextColor = scheme.onSurface,
                        cursorColor = scheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            CheroPrimaryButton(
                text = "Save Visual Target",
                leadingIconRes = R.drawable.ic_lucide_check,
                onClick = {
                    val (lumaTpl, edgeTpl) = VisualTemplateMath.extractTemplate(
                        source = capture.grayscale,
                        centerXFrac = centerX,
                        centerYFrac = centerY,
                        boxWidthFrac = boxWFrac,
                        boxHeightFrac = boxHFrac
                    )
                    val rule = VisualTargetRule(
                        id = UUID.randomUUID().toString().take(12),
                        label = targetLabel.trim().ifEmpty { "Visual ad button" },
                        packageName = if (applyToAllApps || !hasAppPackage) null else capture.packageName,
                        action = selectedAction,
                        centerXFrac = centerX,
                        centerYFrac = centerY,
                        boxWidthFrac = boxWFrac,
                        boxHeightFrac = boxHFrac,
                        mirrorTopCorners = centerY <= 0.35f && mirrorTopCorners,
                        lumaTemplate = lumaTpl,
                        edgeTemplate = edgeTpl,
                        createdAtMs = System.currentTimeMillis()
                    )
                    CheroRepository.addVisualTarget(rule, sourceBitmap = capture.bitmap)
                    CheroRepository.clearPendingVisualCapture()
                    onSaved()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            )
        }
    }
}

@Composable
fun TapHeatmapSummaryCard(
    tapHeatPoints: List<TapHeatPoint>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val grid = remember(tapHeatPoints) {
        AutoHeatmapAnalyzer.buildTapHistoryHeatmap(tapHeatPoints)
    }
    CheroTonalGroup(
        contentPadding = PaddingValues(16.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tap heatmap",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (tapHeatPoints.isEmpty()) {
                        "No button taps recorded yet. Real tap spots appear here automatically."
                    } else {
                        "${tapHeatPoints.size} verified button taps plotted on screen"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            if (tapHeatPoints.isNotEmpty()) {
                TextButton(
                    onClick = onClear,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }

        if (tapHeatPoints.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val dotColor = scheme.onSurface.copy(alpha = 0.8f)
                Box(
                    modifier = Modifier
                        .width(86.dp)
                        .height(152.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surface)
                        .border(1.dp, scheme.outline, RoundedCornerShape(10.dp))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cols = AutoHeatmapAnalyzer.DEFAULT_GRID_COLS
                        val rows = AutoHeatmapAnalyzer.DEFAULT_GRID_ROWS
                        val cw = size.width / cols.toFloat()
                        val ch = size.height / rows.toFloat()
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                val v = grid[r * cols + c]
                                if (v < 0.12f) continue
                                drawRect(
                                    color = heatCellColor(v),
                                    topLeft = Offset(c * cw, r * ch),
                                    size = Size(cw + 0.5f, ch + 0.5f)
                                )
                            }
                        }
                        for (pt in tapHeatPoints.takeLast(40)) {
                            drawCircle(
                                color = dotColor,
                                radius = 2.dp.toPx(),
                                center = Offset(pt.xFrac * size.width, pt.yFrac * size.height)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    val topCornerHits = tapHeatPoints.count { it.yFrac <= 0.25f }
                    val lowerHits = tapHeatPoints.count { it.yFrac > 0.55f }
                    Text(
                        text = "Top corners: $topCornerHits",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Lower screen: $lowerHits",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Warmer cells show where ad Skip and Close buttons appear most often.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun heatCellColor(intensity: Float): Color {
    val v = intensity.coerceIn(0f, 1f)
    return when {
        v >= 0.72f -> Color(0xFFDC2626).copy(alpha = 0.22f + (v - 0.72f) * 0.78f)
        v >= 0.42f -> Color(0xFFD97706).copy(alpha = 0.14f + (v - 0.42f) * 0.45f)
        else -> Color(0xFFF59E0B).copy(alpha = 0.08f + v * 0.22f)
    }
}

private fun cropZoomPreview(
    source: Bitmap,
    centerXFrac: Float,
    centerYFrac: Float,
    boxWFrac: Float,
    boxHFrac: Float
): Bitmap? {
    return try {
        val bw = (boxWFrac * source.width).toInt().coerceIn(12, source.width)
        val bh = (boxHFrac * source.height).toInt().coerceIn(12, source.height)
        val left = ((centerXFrac * source.width) - bw * 0.5f).toInt().coerceIn(0, source.width - bw)
        val top = ((centerYFrac * source.height) - bh * 0.5f).toInt().coerceIn(0, source.height - bh)
        Bitmap.createBitmap(source, left, top, bw, bh)
    } catch (_: Throwable) {
        null
    }
}
