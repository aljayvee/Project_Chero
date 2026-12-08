package com.chero.autoswipe.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.BuildConfig
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroLogEntry
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.SkipBreakdownSnapshot
import com.chero.autoswipe.engine.HandGestureRejection
import com.chero.autoswipe.engine.HandGestureSessionStats
import com.chero.autoswipe.engine.HandGestureStatsTotals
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
    handGestureEnabled: Boolean = false,
    handGestureSessions: List<HandGestureSessionStats> = emptyList(),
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

        // 3. Hand-gesture field-test stats (why gestures were missed), copyable for sharing
        if (handGestureEnabled || handGestureSessions.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(16.dp))
                GestureStatsCard(
                    sessions = handGestureSessions,
                    onCopied = { onShowSnackbar("Copied gesture stats", null, null) },
                    onClear = {
                        val snapshot = handGestureSessions.toList()
                        CheroRepository.clearHandGestureSessions()
                        onShowSnackbar("Cleared gesture stats", "Undo") {
                            CheroRepository.restoreHandGestureSessions(snapshot)
                        }
                    }
                )
            }
        }

        // 4. Live Detection Activity Log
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
private fun GestureStatsCard(
    sessions: List<HandGestureSessionStats>,
    onCopied: () -> Unit,
    onClear: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val totals = remember(sessions) { HandGestureStatsTotals.of(sessions) }

    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Hand gestures",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        sessions.isEmpty() -> "No camera sessions yet"
                        sessions.size == 1 -> "Last camera session"
                        else -> "Last ${sessions.size} camera sessions, up to 7 days"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            if (sessions.isNotEmpty()) {
                TextButton(
                    onClick = {
                        val text = totals.toShareText(BuildConfig.VERSION_NAME) { ms -> gestureStatsDate(ms) }
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Chero gesture stats", text))
                        onCopied()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(text = "Copy", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                }
                TextButton(
                    onClick = onClear,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(text = "Clear", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }
            }
        }

        if (sessions.isEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Use hand gestures in a target app, then come back here to see how many worked " +
                    "and why missed ones did not count.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            return@CheroTonalGroup
        }

        Spacer(modifier = Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            GestureStatItem(totals.triggers.toString(), "Gestures", Modifier.weight(1f))
            GestureStatItem(totals.handFrames.toString(), "Hand seen", Modifier.weight(1f))
            GestureStatItem(totals.missedPercent?.let { "$it%" } ?: "-", "Missed", Modifier.weight(1f))
            GestureStatItem(totals.avgFrameMs?.let { "$it ms" } ?: "-", "Per frame", Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.outlineVariant)
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (totals.handFrames == 0) {
            Text(
                text = "The camera ran but never saw a hand. Hold your hand in front of the screen, " +
                    "about an arm's length or closer.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        } else if (totals.missReasons.isEmpty()) {
            Text(
                text = "Every hand the camera saw counted toward a gesture.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        } else {
            Text(
                text = "Why hands were missed",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            val top = totals.missReasons.take(4)
            val maxCount = (top.firstOrNull()?.second ?: 1).coerceAtLeast(1)
            top.forEach { (reason, count) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = gestureMissLabel(reason),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = count.toString(),
                        style = TabularTimestampStyle,
                        color = scheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(scheme.surfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((count.toFloat() / maxCount.toFloat()).coerceIn(0.04f, 1f))
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(scheme.primary)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
            Text(
                text = gestureMissTip(totals.missReasons.first().first),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GestureStatItem(value: String, label: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(text = value, style = TabularNumberMedium, color = scheme.onSurface, maxLines = 1)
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

private fun gestureMissLabel(reason: HandGestureRejection): String = when (reason) {
    HandGestureRejection.HAND_TOO_FAR -> "Too far from the camera"
    HandGestureRejection.HAND_OUT_OF_FRAME -> "Partly out of view"
    HandGestureRejection.KNUCKLES_CLIPPED -> "Cut off at the edge"
    HandGestureRejection.MISSING_LANDMARKS -> "Hand points missing"
    HandGestureRejection.PALM_ANGLE -> "Palm turned sideways"
    HandGestureRejection.NOT_UPRIGHT -> "Fingers not pointing up"
    HandGestureRejection.NO_POSE_MATCH -> "Shape not recognized"
    HandGestureRejection.HOLD_RESET_MOVED -> "Moved while holding"
    HandGestureRejection.HOLD_RESET_GAP -> "Lost while holding"
    HandGestureRejection.LOW_HANDEDNESS -> "Not sure it was a hand"
    HandGestureRejection.COOLDOWN -> "Right after a gesture"
}

/** One practical tip for the most common miss reason. */
private fun gestureMissTip(reason: HandGestureRejection): String = when (reason) {
    HandGestureRejection.HAND_TOO_FAR -> "Tip: bring your hand closer to the phone."
    HandGestureRejection.HAND_OUT_OF_FRAME, HandGestureRejection.KNUCKLES_CLIPPED ->
        "Tip: keep your whole hand inside the camera view, away from the edges."
    HandGestureRejection.NOT_UPRIGHT -> "Tip: point your fingers up toward the top of the phone."
    HandGestureRejection.PALM_ANGLE -> "Tip: face your palm or the back of your hand toward the camera."
    HandGestureRejection.NO_POSE_MATCH -> "Tip: make the shape clearly, or record it as a custom pose."
    HandGestureRejection.HOLD_RESET_MOVED, HandGestureRejection.HOLD_RESET_GAP ->
        "Tip: hold the pose still until it triggers, or try the Steady speed in Settings."
    HandGestureRejection.LOW_HANDEDNESS, HandGestureRejection.MISSING_LANDMARKS ->
        "Tip: add light and keep your hand clearly in front of the camera."
    HandGestureRejection.COOLDOWN -> "Tip: wait a moment between gestures."
}

private fun gestureStatsDate(ms: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        .format(java.util.Date(ms))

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
