package com.chero.autoswipe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroLogEntry
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.SkipBreakdownSnapshot
import com.chero.autoswipe.engine.TapHeatPoint
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.TabularTimestampStyle
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun ActivityScreen(
    logs: List<CheroLogEntry>,
    skipBreakdown: SkipBreakdownSnapshot,
    tapHeatPoints: List<TapHeatPoint>,
    listState: LazyListState = rememberLazyListState(),
    onShowSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit = { _, _, _ -> }
) {
    val scheme = MaterialTheme.colorScheme
    val nowMs = remember(logs) { System.currentTimeMillis() }
    val visibleLogs = logs.take(50)
    val firstEarlierLogId = visibleLogs.firstOrNull { it.isFromEarlierSession }?.id

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Real 7-day & trigger-type skip breakdown
        item {
            SkipBreakdownSection(breakdown = skipBreakdown)
        }

        // 2. Real recorded tap heatmap
        item {
            Spacer(modifier = Modifier.height(16.dp))
            TapHeatmapSummaryCard(
                tapHeatPoints = tapHeatPoints,
                onClear = {
                    val snapshot = tapHeatPoints.toList()
                    CheroRepository.clearTapHeatPoints()
                    onShowSnackbar("Cleared tap heatmap history", "Undo") {
                        CheroRepository.restoreTapHeatPoints(snapshot)
                    }
                }
            )
        }

        // 3. Live Detection Activity Log
        item {
            CheroSectionHeader(
                title = "Recent activity",
                topSpacing = 24.dp,
                bottomSpacing = 10.dp,
                trailing = if (logs.isNotEmpty()) {
                    {
                        TextButton(
                            onClick = {
                                val snapshot = logs.toList()
                                CheroRepository.clearLogs()
                                onShowSnackbar("Cleared activity log", "Undo") {
                                    CheroRepository.restoreLogs(snapshot)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_trash_2),
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    null
                }
            )
        }

        if (logs.isEmpty()) {
            item {
                CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = "No activity logged yet",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Skipped ads, episode advances, and status updates appear here automatically while you watch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(visibleLogs, key = { it.id }) { entry ->
                if (entry.id == firstEarlierLogId) {
                    Text(
                        text = "Before Chero restarted",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            top = if (entry == visibleLogs.first()) 0.dp else 10.dp,
                            bottom = 8.dp,
                            start = 4.dp
                        )
                    )
                }
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(ControlCornerShape)
                        .background(if (entry.isSwipeEvent) scheme.surfaceContainerLow else scheme.background)
                        .padding(
                            horizontal = if (entry.isSwipeEvent) 12.dp else 4.dp,
                            vertical = if (entry.isSwipeEvent) 10.dp else 6.dp
                        )
                ) {
                    if (entry.isSwipeEvent) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp, end = 8.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(scheme.primary)
                        )
                    }
                    Text(
                        text = LogTimeFormat.format(entry.timestampMs, nowMs),
                        style = TabularTimestampStyle,
                        color = if (entry.isSwipeEvent) scheme.onSurface else scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = entry.message,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (entry.isSwipeEvent) FontWeight.Medium else FontWeight.Normal,
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SkipBreakdownSection(breakdown: SkipBreakdownSnapshot) {
    val scheme = MaterialTheme.colorScheme
    val weekTotal = breakdown.last7Days.sumOf { it.count }
    val maxDayCount = (breakdown.last7Days.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    val todayIso = remember { LocalDate.now().toString() }

    CheroSectionHeader(
        title = "Skip breakdown",
        topSpacing = 8.dp,
        bottomSpacing = 10.dp,
        trailing = {
            Text(
                text = "$weekTotal this week",
                style = TabularNumberMedium,
                color = scheme.onSurfaceVariant
            )
        }
    )

    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth()
        ) {
            breakdown.last7Days.forEach { day ->
                val dayLabel = remember(day.dateIso, todayIso) {
                    if (day.dateIso == todayIso) {
                        "Today"
                    } else {
                        try {
                            LocalDate.parse(day.dateIso)
                                .dayOfWeek
                                .getDisplayName(TextStyle.SHORT, Locale.getDefault())
                                .take(3)
                        } catch (_: Throwable) {
                            day.dateIso.takeLast(2)
                        }
                    }
                }
                val fillFraction = if (day.count == 0) 0f else (day.count.toFloat() / maxDayCount.toFloat()).coerceIn(0.14f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = day.count.toString(),
                        style = TabularTimestampStyle,
                        color = if (day.count > 0) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(scheme.surfaceContainerHigh)
                    ) {
                        if (day.count > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((54f * fillFraction).dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(scheme.primary)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (day.dateIso == todayIso) scheme.onSurface else scheme.onSurfaceVariant,
                        fontWeight = if (day.dateIso == todayIso) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.outlineVariant)
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TriggerStatItem("Timer", breakdown.countdownCount, Modifier.weight(1f))
            TriggerStatItem("Instant", breakdown.instantAdCount, Modifier.weight(1f))
            TriggerStatItem("Skip tap", breakdown.skipButtonCount + breakdown.visualTargetCount, Modifier.weight(1f))
            TriggerStatItem("Episode", breakdown.episodeEndCount, Modifier.weight(1f))
            TriggerStatItem("Other", breakdown.manualOrWaveCount + breakdown.fixedTimerCount, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TriggerStatItem(
    label: String,
    count: Int,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Text(
            text = count.toString(),
            style = TabularNumberMedium,
            color = scheme.onSurface,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
