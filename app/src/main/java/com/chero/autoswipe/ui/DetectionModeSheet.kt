package com.chero.autoswipe.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EpisodeSensitivity
import com.chero.autoswipe.ui.theme.cheroSemanticColors

private val ModeEpisodeSensitivityPresets = listOf(
    EpisodeSensitivity.FAST.label to EpisodeSensitivity.FAST,
    EpisodeSensitivity.BALANCED.label to EpisodeSensitivity.BALANCED,
    EpisodeSensitivity.SAFE.label to EpisodeSensitivity.SAFE
)

private val ModeFixedIntervalPresets = listOf(
    "15s" to 15,
    "30s" to 30,
    "60s" to 60,
    "120s" to 120
)

fun detectionModeDescription(mode: DetectionMode, fixedIntervalSeconds: Int): String = when (mode) {
    DetectionMode.SMART_AD_COUNTDOWN -> "Only skips ads and countdown timers; never interrupts regular videos."
    DetectionMode.ADS_AND_EPISODES -> "Skips ads and auto-advances finished episodes in TikTok and short-drama apps."
    DetectionMode.ADS_EPISODES_SHORTS -> "Includes Ads + Episodes, plus swipes YouTube Shorts and Facebook Reels as they finish."
    DetectionMode.FIXED_TIMER -> "Swipes up automatically every ${fixedIntervalSeconds}s on all videos."
}

fun detectionModeShortSummary(settings: CheroSettings): String = when (settings.detectionMode) {
    DetectionMode.SMART_AD_COUNTDOWN -> "Skips ads and countdown timers only"
    DetectionMode.ADS_AND_EPISODES -> "Ads + drama episodes · ${settings.episodeSensitivity.label}"
    DetectionMode.ADS_EPISODES_SHORTS -> "Ads, episodes & Shorts · ${settings.episodeSensitivity.label}"
    DetectionMode.FIXED_TIMER -> "Swipes every ${settings.fixedIntervalSeconds}s"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectionModeSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit,
    onModeChanged: (DetectionMode) -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val reducedMotion = rememberReducedMotionEnabled()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                        text = "Detection mode",
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Choose when Chero swipes or taps automatically.",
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
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                DetectionMode.entries.forEach { mode ->
                    val selected = settings.detectionMode == mode
                    Surface(
                        onClick = {
                            if (settings.detectionMode != mode) {
                                CheroRepository.updateSettings { it.copy(detectionMode = mode) }
                                onModeChanged(mode)
                            }
                        },
                        shape = ContainerCornerShape,
                        color = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
                        border = if (selected) BorderStroke(1.dp, scheme.primary) else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) scheme.primary else scheme.surface)
                            ) {
                                if (selected) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_lucide_check),
                                        contentDescription = "Selected",
                                        tint = scheme.onPrimary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(scheme.outlineVariant)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = detectionModeDescription(mode, settings.fixedIntervalSeconds),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) {
                                        scheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        scheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }

                // Inline contextual quick-tuning for Auto-Next Episode modes
                AnimatedVisibility(
                    visible = settings.detectionMode.isAutoNext,
                    enter = if (reducedMotion) fadeIn() else fadeIn() + expandVertically(),
                    exit = if (reducedMotion) fadeOut() else fadeOut() + shrinkVertically()
                ) {
                    CheroTonalGroup(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        CheroPresetOptionRow(
                            title = "Episode detection speed",
                            subtitle = settings.episodeSensitivity.summary,
                            valueText = settings.episodeSensitivity.label,
                            options = ModeEpisodeSensitivityPresets,
                            selectedValue = settings.episodeSensitivity,
                            onSelect = { chosen ->
                                CheroRepository.updateSettings { it.copy(episodeSensitivity = chosen) }
                            }
                        )
                    }
                }

                // Inline contextual quick-tuning for Timed Swipe mode
                AnimatedVisibility(
                    visible = settings.detectionMode == DetectionMode.FIXED_TIMER,
                    enter = if (reducedMotion) fadeIn() else fadeIn() + expandVertically(),
                    exit = if (reducedMotion) fadeOut() else fadeOut() + shrinkVertically()
                ) {
                    CheroTonalGroup(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        CheroPresetOptionRow(
                            title = "Swipe every",
                            subtitle = "Pick a preset or fine-tune in 5-second steps",
                            valueText = "${settings.fixedIntervalSeconds}s",
                            options = ModeFixedIntervalPresets,
                            selectedValue = settings.fixedIntervalSeconds,
                            onSelect = { sec ->
                                CheroRepository.updateSettings { it.copy(fixedIntervalSeconds = sec) }
                            }
                        )
                        CheroStepperRow(
                            title = "Adjust time",
                            subtitle = "Between 10 and 180 seconds",
                            valueText = "${settings.fixedIntervalSeconds}s",
                            canDecrement = settings.fixedIntervalSeconds > 10,
                            canIncrement = settings.fixedIntervalSeconds < 180,
                            onDecrement = {
                                CheroRepository.updateSettings {
                                    it.copy(fixedIntervalSeconds = (it.fixedIntervalSeconds - 5).coerceAtLeast(10))
                                }
                            },
                            onIncrement = {
                                CheroRepository.updateSettings {
                                    it.copy(fixedIntervalSeconds = (it.fixedIntervalSeconds + 5).coerceAtMost(180))
                                }
                            }
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            CheroPrimaryButton(
                text = "Done",
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            )
        }
    }
}
