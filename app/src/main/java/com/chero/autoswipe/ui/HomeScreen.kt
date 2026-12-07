package com.chero.autoswipe.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroRuntimeState
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.engine.SleepTimerPolicy
import com.chero.autoswipe.service.ProximityWaveController
import com.chero.autoswipe.ui.theme.TabularNumberLarge
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    context: Context,
    settings: CheroSettings,
    runtime: CheroRuntimeState,
    listState: LazyListState = rememberLazyListState(),
    targetRegistry: OnboardingTargetRegistry? = null,
    sleepTimerEndsAtMs: Long = 0L,
    sleepTimerPresetMinutes: Int? = null,
    onOpenActivity: () -> Unit = {},
    onShowMessage: (String) -> Unit = {}
) {
    var showModeSheet by remember { mutableStateOf(false) }
    var showTargetAppPicker by remember { mutableStateOf(false) }
    var showWaveSensorTest by remember { mutableStateOf(false) }

    // Ticking clock for the sleep timer countdown (every second in the last minute, else every 15s)
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleepTimerEndsAtMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            if (!SleepTimerPolicy.isActive(sleepTimerEndsAtMs, nowMs)) break
            val left = SleepTimerPolicy.remainingMs(sleepTimerEndsAtMs, nowMs)
            delay(if (left <= 60_000L) 1_000L else 15_000L)
        }
    }
    val sleepTimerActive = SleepTimerPolicy.isActive(sleepTimerEndsAtMs, nowMs)

    if (showModeSheet) {
        DetectionModeSheet(
            settings = settings,
            onDismiss = { showModeSheet = false },
            onModeChanged = { mode ->
                onShowMessage("Mode set to ${mode.label}")
            }
        )
    }

    if (showTargetAppPicker) {
        TargetAppPickerSheet(
            settings = settings,
            onDismiss = { showTargetAppPicker = false }
        )
    }

    if (showWaveSensorTest) {
        WaveSensorTestSheet(
            settings = settings,
            onDismiss = { showWaveSensorTest = false }
        )
    }

    val targetSummary = remember(settings.targetPackages) {
        TargetAppCatalog.summarizeSelectedApps(context, settings)
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Glanceable live status & primary launch / pause actions
        item {
            OpenStatusBand(
                context = context,
                settings = settings,
                runtime = runtime,
                sleepTimerLine = if (sleepTimerActive) {
                    "Sleep timer: pauses at ${formatClockTime(context, sleepTimerEndsAtMs)} " +
                        "(${SleepTimerPolicy.formatRemaining(SleepTimerPolicy.remainingMs(sleepTimerEndsAtMs, nowMs))})"
                } else {
                    null
                },
                onLaunchFailed = {
                    onShowMessage("No selected target app installed on this phone")
                },
                onOpenAccessibilityFailed = {
                    onShowMessage("Could not open Accessibility Settings")
                },
                modifier = Modifier.onboardingTarget(OnboardingTarget.HOME_STATUS, targetRegistry)
            )
        }

        // Conditional Android 13+ sideload setup guidance when accessibility is off
        if (!runtime.serviceConnected) {
            item {
                Spacer(modifier = Modifier.height(16.dp))
                AccessibilitySetupSection(
                    context = context,
                    onOpenAppInfoFailed = { onShowMessage("Could not open App Info") }
                )
            }
        }

        // 2. Quick Setup Strip: Target Apps & Detection Mode (no cramped abbreviations)
        item {
            Spacer(modifier = Modifier.height(18.dp))
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                CheroCategoryRow(
                    iconRes = R.drawable.ic_lucide_smartphone,
                    title = "Target apps",
                    subtitle = targetSummary,
                    onClick = { showTargetAppPicker = true }
                )
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                CheroCategoryRow(
                    iconRes = R.drawable.ic_lucide_clock,
                    title = settings.detectionMode.label,
                    subtitle = detectionModeShortSummary(settings),
                    onClick = { showModeSheet = true }
                )
            }
        }

        // 3. Borderless inline 3-column telemetry strip (tap opens Activity tab)
        item {
            Spacer(modifier = Modifier.height(22.dp))
            InlineTelemetryStrip(
                runtime = runtime,
                onClick = onOpenActivity
            )
        }

        // 4. Focused Everyday Quick Toggles (4 controls only, zero duplication in Settings)
        item {
            CheroSectionHeader(
                title = "Quick controls",
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            QuickControlsGroup(
                context = context,
                settings = settings,
                onTestWaveSensor = { showWaveSensorTest = true },
                modifier = Modifier.onboardingTarget(OnboardingTarget.HOME_OPTIONS, targetRegistry)
            )
        }

        // 5. Compact Sleep Timer with highlighted active preset
        item {
            CheroSectionHeader(
                title = "Sleep timer",
                topSpacing = 24.dp,
                bottomSpacing = 10.dp,
                trailing = if (sleepTimerActive) {
                    {
                        Text(
                            text = SleepTimerPolicy.formatRemaining(
                                SleepTimerPolicy.remainingMs(sleepTimerEndsAtMs, nowMs)
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    null
                }
            )
            SleepTimerGroup(
                context = context,
                settings = settings,
                sleepTimerEndsAtMs = sleepTimerEndsAtMs,
                activePresetMinutes = sleepTimerPresetMinutes,
                nowMs = nowMs,
                onPresetSelected = { minutes ->
                    CheroRepository.startSleepTimer(minutes)
                    onShowMessage("Chero will pause in ${SleepTimerPolicy.presetLabel(minutes)}")
                },
                onCancelled = {
                    CheroRepository.cancelSleepTimer()
                    onShowMessage("Sleep timer turned off")
                }
            )
        }
    }
}

@Composable
private fun SleepTimerGroup(
    context: Context,
    settings: CheroSettings,
    sleepTimerEndsAtMs: Long,
    activePresetMinutes: Int?,
    nowMs: Long,
    onPresetSelected: (Int) -> Unit,
    onCancelled: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val active = SleepTimerPolicy.isActive(sleepTimerEndsAtMs, nowMs)
    val lockSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    CheroTonalGroup(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)) {
        Text(
            text = if (active) {
                "Pauses at ${formatClockTime(context, sleepTimerEndsAtMs)}"
            } else {
                "Pause automatically after a set time"
            },
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = if (active) {
                "Tap any time to restart the timer, or Off to cancel."
            } else {
                "Great for watching in bed so Chero stops skipping once you fall asleep."
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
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
        Spacer(modifier = Modifier.height(6.dp))
        CheroSwitchRow(
            title = "Lock screen when it ends",
            subtitle = if (lockSupported) {
                "Lets your phone sleep instead of staying awake on video apps"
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

private fun formatClockTime(context: Context, epochMs: Long): String {
    return android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(epochMs))
}

@Composable
private fun OpenStatusBand(
    context: Context,
    settings: CheroSettings,
    runtime: CheroRuntimeState,
    sleepTimerLine: String? = null,
    onLaunchFailed: () -> Unit = {},
    onOpenAccessibilityFailed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors

    val dotColor = when {
        !runtime.serviceConnected -> semantic.off
        !settings.monitoringEnabled || runtime.phase == EnginePhase.PAUSED -> scheme.onSurfaceVariant
        runtime.phase == EnginePhase.USER_INTERACTING -> scheme.onSurfaceVariant
        runtime.phase == EnginePhase.COUNTDOWN_ACTIVE -> semantic.timer
        runtime.phase == EnginePhase.SETTLING -> semantic.timer
        runtime.phase == EnginePhase.COOLDOWN -> semantic.cooldown
        else -> semantic.active
    }

    val isTimedSwipeMode = settings.detectionMode == DetectionMode.FIXED_TIMER
    val isEpisodeMode = settings.detectionMode.isAutoNext
    val isShortsMode = settings.detectionMode == DetectionMode.ADS_EPISODES_SHORTS
    val isTapOnlyActive = runtime.activeAppProfile == AppActionProfile.TAP_ONLY

    val capsuleLabel = when {
        !runtime.serviceConnected -> "TURNED OFF"
        !settings.monitoringEnabled || runtime.phase == EnginePhase.PAUSED -> "PAUSED"
        runtime.phase == EnginePhase.USER_INTERACTING -> "HOLDING"
        runtime.phase == EnginePhase.WATCHING && runtime.isAdMuted -> "AD MUTED"
        runtime.phase == EnginePhase.WATCHING && isTapOnlyActive -> "TAP SKIP ONLY"
        runtime.phase == EnginePhase.WATCHING -> when {
            isShortsMode -> "ADS + EP + SHORTS"
            isEpisodeMode -> "ADS + EPISODES"
            else -> "WATCHING"
        }
        runtime.phase == EnginePhase.COUNTDOWN_ACTIVE -> if (isTimedSwipeMode) {
            "SWIPE · ${runtime.remainingSeconds ?: 0}s"
        } else {
            "AD · ${runtime.remainingSeconds ?: 0}s LEFT"
        }
        runtime.phase == EnginePhase.SETTLING -> if (runtime.isEpisodeActionPending) "NEXT EPISODE" else "SKIPPING AD"
        runtime.phase == EnginePhase.COOLDOWN -> "WAITING · ${runtime.remainingSeconds ?: 0}s"
        else -> "READY"
    }

    val headline = when {
        !runtime.serviceConnected -> "Turn on Auto-Swipe"
        !settings.monitoringEnabled -> "Auto-Swipe is paused"
        runtime.phase == EnginePhase.USER_INTERACTING -> "Holding swipes"
        runtime.phase == EnginePhase.WATCHING && isTapOnlyActive -> "Tap-skip active"
        runtime.phase == EnginePhase.WATCHING -> when {
            isShortsMode -> "Watching ads, episodes & Shorts"
            isEpisodeMode -> "Watching ads & episodes"
            else -> "Watching for ads"
        }
        runtime.phase == EnginePhase.COUNTDOWN_ACTIVE -> if (isTimedSwipeMode) {
            "Timed swipe active"
        } else {
            "Waiting for ad to finish"
        }
        else -> if (isEpisodeMode) "Ready for hands-free viewing" else "Ready to skip ads"
    }

    val primaryTarget = remember(settings.targetPackages, settings.lastActiveTargetPackage) {
        TargetAppCatalog.resolvePrimaryTargetApp(context, settings)
    }
    val openButtonLabel = if (primaryTarget != null) {
        "Open ${primaryTarget.label}"
    } else {
        "Open Target App"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Compact live status capsule (CircleShape reserved for live status indicator)
        Surface(
            shape = CircleShape,
            color = scheme.surfaceContainerLow
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = capsuleLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = headline,
            style = MaterialTheme.typography.headlineLarge,
            color = scheme.onSurface
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = runtime.statusDetail,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )

        if (sleepTimerLine != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = sleepTimerLine,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.primary
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        if (runtime.serviceConnected) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CheroPrimaryButton(
                    text = openButtonLabel,
                    trailingIconRes = R.drawable.ic_lucide_arrow_up_right,
                    onClick = {
                        val launched = TargetAppCatalog.launchTargetApp(context, settings)
                        if (launched == null) onLaunchFailed()
                    },
                    modifier = Modifier.weight(1.35f)
                )
                CheroSecondaryButton(
                    text = if (settings.monitoringEnabled) "Pause" else "Resume",
                    leadingIconRes = if (settings.monitoringEnabled) {
                        R.drawable.ic_lucide_pause
                    } else {
                        R.drawable.ic_lucide_play
                    },
                    onClick = { CheroRepository.toggleMonitoring() },
                    modifier = Modifier.weight(0.95f)
                )
            }
        } else {
            CheroPrimaryButton(
                text = "Turn On Auto-Swipe",
                leadingIconRes = R.drawable.ic_lucide_accessibility,
                onClick = {
                    if (!openAccessibilitySettings(context)) onOpenAccessibilityFailed()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AccessibilitySetupSection(
    context: Context,
    onOpenAppInfoFailed: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        Text(
            text = "First-time setup help",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "1. Tap Turn On Auto-Swipe above, open Installed apps, tap Chero Auto-Swipe, and switch it on.\n" +
                "2. If your phone blocks the switch as restricted, tap Open App Permissions below, open the top-right menu, pick Allow restricted settings, then go back and switch it on.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        CheroSecondaryButton(
            text = "Open App Permissions",
            leadingIconRes = R.drawable.ic_lucide_external_link,
            onClick = {
                if (!openAppInfoSettings(context)) onOpenAppInfoFailed()
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun InlineTelemetryStrip(
    runtime: CheroRuntimeState,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val detectionLabel = when (runtime.lastScanSource) {
        "Accessibility" -> "Standard"
        "OCR" -> "Visual"
        "Idle" -> "Standby"
        else -> runtime.lastScanSource
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlCornerShape)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        TelemetryColumn(
            value = runtime.swipesToday.toString(),
            label = "Skipped today",
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(34.dp)
                .background(scheme.outlineVariant)
        )
        TelemetryColumn(
            value = runtime.totalSwipes.toString(),
            label = "Total skipped",
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(34.dp)
                .background(scheme.outlineVariant)
        )
        TelemetryColumn(
            value = detectionLabel,
            label = "Detection",
            modifier = Modifier.weight(1.1f)
        )
    }
}

@Composable
private fun TelemetryColumn(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 6.dp)
    ) {
        Text(
            text = value,
            style = TabularNumberLarge,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun QuickControlsGroup(
    context: Context,
    settings: CheroSettings,
    onTestWaveSensor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasProximitySensor = remember { ProximityWaveController.isSensorAvailable(context) }
    CheroTonalGroup(modifier = modifier) {
        CheroSwitchRow(
            title = "Keep screen on",
            subtitle = "Stops your phone screen from turning off while watching",
            checked = settings.keepScreenAwake,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(keepScreenAwake = v) }
            }
        )
        CheroSwitchRow(
            title = "Wave hand to swipe",
            subtitle = when {
                !hasProximitySensor -> "Proximity, light, and front camera sensors are not available on this phone"
                settings.waveSensorMode == com.chero.autoswipe.data.WaveSensorMode.CAMERA_DIRECTIONAL ->
                    "Wave up for next, wave down for previous (front camera)"
                settings.waveDoubleSwipeBackEnabled ->
                    "1 wave = next · 2 waves = previous · hold 1.2s = pause"
                else ->
                    "Wave over top sensor for next; hold 1.2s to pause"
            },
            checked = settings.proximityWaveEnabled && hasProximitySensor,
            enabled = hasProximitySensor,
            inlineActionLabel = if (hasProximitySensor && settings.proximityWaveEnabled) "Test" else null,
            onInlineAction = if (hasProximitySensor && settings.proximityWaveEnabled) onTestWaveSensor else null,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(proximityWaveEnabled = v) }
            }
        )
        CheroSwitchRow(
            title = "Mute video ads",
            subtitle = "Temporarily mutes audio while waiting for Skip on streaming apps",
            checked = settings.muteVideoAds,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(muteVideoAds = v) }
            }
        )
        CheroSwitchRow(
            title = "Show floating button",
            subtitle = "Small movable pill over video apps to pause, skip, or teach",
            checked = settings.showFloatingPill,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(showFloatingPill = v) }
            }
        )
    }
}

private fun openAccessibilitySettings(context: Context): Boolean {
    return try {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }
}

private fun openAppInfoSettings(context: Context): Boolean {
    return try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }
}
