package com.chero.autoswipe.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.engine.SleepTimerPolicy
import com.chero.autoswipe.ui.theme.cheroSemanticColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    context: Context,
    settings: CheroSettings,
    sleepTimerEndsAtMs: Long,
    activePresetMinutes: Int?,
    nowMs: Long,
    onPresetSelected: (Int) -> Unit,
    onCancelled: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val active = SleepTimerPolicy.isActive(sleepTimerEndsAtMs, nowMs)
    val lockSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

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
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sleep timer",
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (active) {
                            val remaining = SleepTimerPolicy.formatRemaining(
                                SleepTimerPolicy.remainingMs(sleepTimerEndsAtMs, nowMs)
                            )
                            "Pauses at ${formatSleepClockTime(context, sleepTimerEndsAtMs)} ($remaining left)"
                        } else {
                            "Pause automatically after a set time"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) scheme.primary else scheme.onSurfaceVariant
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
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SleepTimerPresetChip(
                        label = "Off",
                        selected = !active,
                        onClick = { if (active) onCancelled() },
                        modifier = Modifier.weight(1f)
                    )
                    for (minutes in SleepTimerPolicy.PRESET_MINUTES) {
                        SleepTimerPresetChip(
                            label = SleepTimerPolicy.presetLabel(minutes),
                            selected = active && activePresetMinutes == minutes,
                            onClick = { onPresetSelected(minutes) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    CheroSwitchRow(
                        title = "Lock screen when it ends",
                        subtitle = if (lockSupported) {
                            "Lets your phone sleep when the timer finishes"
                        } else {
                            "Needs Android 9 or newer. Chero will still pause."
                        },
                        checked = settings.sleepTimerLocksScreen && lockSupported,
                        enabled = lockSupported,
                        onCheckedChange = { v ->
                            CheroRepository.updateSettings { it.copy(sleepTimerLocksScreen = v) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepTimerPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) scheme.primary else scheme.surface,
        border = if (selected) null else BorderStroke(1.dp, scheme.outline),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) scheme.onPrimary else scheme.onSurface,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 12.dp)
            )
        }
    }
}

internal fun formatSleepClockTime(context: Context, epochMs: Long): String {
    return android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(epochMs))
}
