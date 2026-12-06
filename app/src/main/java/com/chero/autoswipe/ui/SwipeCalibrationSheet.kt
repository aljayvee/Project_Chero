package com.chero.autoswipe.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.service.CheroAccessibilityService
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroOutlineStrong
import com.chero.autoswipe.ui.theme.CheroSurface
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class DragHandle {
    NONE,
    START,
    END
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeCalibrationSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var startY by remember(settings.swipeStartYFraction) { mutableFloatStateOf(settings.swipeStartYFraction) }
    var endY by remember(settings.swipeEndYFraction) { mutableFloatStateOf(settings.swipeEndYFraction) }
    var activeHandle by remember { mutableStateOf(DragHandle.NONE) }

    val startPct = (startY * 100f).roundToInt()
    val endPct = (endY * 100f).roundToInt()
    val travelPct = ((startY - endY) * 100f).roundToInt().coerceAtLeast(0)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = CheroBg,
        contentColor = CheroInkPrimary,
        scrimColor = Color(0x8014161A),
        tonalElevation = 0.dp,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Swipe path",
                        style = MaterialTheme.typography.headlineMedium,
                        color = CheroInkPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Drag the Start and End points to avoid bottom captions or tall screens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CheroInkSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_x),
                        contentDescription = "Close",
                        tint = CheroInkSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                // Monochrome interactive phone-screen diagram
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(204.dp)
                        .height(312.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(CheroSurface)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val heightPx = size.height.toFloat().coerceAtLeast(1f)
                                    val startPx = startY * heightPx
                                    val endPx = endY * heightPx
                                    activeHandle = if (abs(offset.y - startPx) <= abs(offset.y - endPx)) {
                                        DragHandle.START
                                    } else {
                                        DragHandle.END
                                    }
                                },
                                onDragEnd = {
                                    activeHandle = DragHandle.NONE
                                    CheroRepository.updateSwipePath(startY, endY)
                                },
                                onDragCancel = {
                                    activeHandle = DragHandle.NONE
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val heightPx = size.height.toFloat().coerceAtLeast(1f)
                                    val deltaFrac = dragAmount.y / heightPx
                                    when (activeHandle) {
                                        DragHandle.START -> {
                                            val minStart = (endY + 0.15f).coerceAtLeast(0.55f)
                                            startY = (startY + deltaFrac).coerceIn(minStart, 0.88f)
                                        }
                                        DragHandle.END -> {
                                            val maxEnd = (startY - 0.15f).coerceAtMost(0.45f)
                                            endY = (endY + deltaFrac).coerceIn(0.12f, maxEnd)
                                        }
                                        DragHandle.NONE -> Unit
                                    }
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val centerX = w * 0.49f

                        // Outer phone bezel hairline
                        drawRoundRect(
                            color = CheroOutlineStrong,
                            topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                            size = Size(w - 4.dp.toPx(), h - 4.dp.toPx()),
                            cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                            style = Stroke(width = 1.5.dp.toPx())
                        )

                        // Subtle safe-zone dashed guides (top 12% status bar, bottom 88% nav/captions)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                        drawLine(
                            color = CheroOutlineStrong,
                            start = Offset(14.dp.toPx(), h * 0.12f),
                            end = Offset(w - 14.dp.toPx(), h * 0.12f),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dash
                        )
                        drawLine(
                            color = CheroOutlineStrong,
                            start = Offset(14.dp.toPx(), h * 0.88f),
                            end = Offset(w - 14.dp.toPx(), h * 0.88f),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dash
                        )

                        val startPos = Offset(centerX, h * startY)
                        val endPos = Offset(centerX, h * endY)

                        // Vertical swipe trajectory line
                        drawLine(
                            color = CheroInkPrimary,
                            start = startPos,
                            end = endPos,
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        // Upward directional chevron near end point
                        val arrowY = endPos.y + 18.dp.toPx()
                        if (arrowY < startPos.y - 16.dp.toPx()) {
                            drawLine(
                                color = CheroInkPrimary,
                                start = Offset(centerX - 7.dp.toPx(), arrowY + 7.dp.toPx()),
                                end = Offset(centerX, arrowY),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = CheroInkPrimary,
                                start = Offset(centerX + 7.dp.toPx(), arrowY + 7.dp.toPx()),
                                end = Offset(centerX, arrowY),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }

                        // End handle (hollow ring with crisp dark stroke)
                        val endRadius = if (activeHandle == DragHandle.END) 11.dp.toPx() else 9.dp.toPx()
                        drawCircle(color = CheroBg, radius = endRadius, center = endPos)
                        drawCircle(
                            color = CheroInkPrimary,
                            radius = endRadius,
                            center = endPos,
                            style = Stroke(width = 2.5.dp.toPx())
                        )

                        // Start handle (solid primary ink circle)
                        val startRadius = if (activeHandle == DragHandle.START) 11.dp.toPx() else 9.dp.toPx()
                        drawCircle(color = CheroInkPrimary, radius = startRadius, center = startPos)
                        drawCircle(color = CheroBg, radius = 3.dp.toPx(), center = startPos)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Tabular readout strip
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CalibrationStat("Start", "${startPct}%", Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(CheroOutline)
                    )
                    CalibrationStat("End", "${endPct}%", Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(CheroOutline)
                    )
                    CalibrationStat("Travel", "${travelPct}%", Modifier.weight(1f))
                }
            }

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                CheroSecondaryButton(
                    text = "Reset",
                    leadingIconRes = R.drawable.ic_lucide_rotate_ccw,
                    onClick = {
                        CheroRepository.resetSwipePath()
                        val defaults = CheroSettings()
                        startY = defaults.swipeStartYFraction
                        endY = defaults.swipeEndYFraction
                    },
                    modifier = Modifier.weight(0.9f)
                )
                CheroPrimaryButton(
                    text = "Test Swipe",
                    leadingIconRes = R.drawable.ic_lucide_chevrons_up,
                    onClick = {
                        CheroRepository.updateSwipePath(startY, endY)
                        val ok = CheroAccessibilityService.requestManualSwipe()
                        if (!ok) {
                            Toast.makeText(
                                context,
                                "Turn on Auto-Swipe first so Chero can test this path.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1.3f)
                )
            }
        }
    }
}

@Composable
private fun CalibrationStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Text(
            text = value,
            style = TabularNumberMedium,
            color = CheroInkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkMuted,
            textAlign = TextAlign.Center
        )
    }
}
