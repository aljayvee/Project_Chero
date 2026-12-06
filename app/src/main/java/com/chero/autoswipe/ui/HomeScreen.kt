package com.chero.autoswipe.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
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
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroOutlineStrong
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroSurface
import com.chero.autoswipe.ui.theme.StatusActive
import com.chero.autoswipe.ui.theme.StatusCooldown
import com.chero.autoswipe.ui.theme.StatusOff
import com.chero.autoswipe.ui.theme.StatusTimer
import com.chero.autoswipe.ui.theme.TabularNumberLarge

@Composable
fun HomeScreen(
    context: Context,
    settings: CheroSettings,
    runtime: CheroRuntimeState,
    listState: LazyListState = rememberLazyListState(),
    targetRegistry: OnboardingTargetRegistry? = null,
    sleepTimerEndsAtMs: Long = 0L,
    onOpenBreakdown: () -> Unit = {}
) {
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

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Open borderless white status band (Approved Comp A)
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
                modifier = Modifier.onboardingTarget(OnboardingTarget.HOME_STATUS, targetRegistry)
            )
        }

        // Conditional Android 13+ sideload setup guidance when accessibility is off
        if (!runtime.serviceConnected) {
            item {
                Spacer(modifier = Modifier.height(16.dp))
                AccessibilitySetupSection(context = context)
            }
        }

        // Borderless inline 3-column telemetry strip directly on white (tap to open 7-day breakdown)
        item {
            Spacer(modifier = Modifier.height(24.dp))
            InlineTelemetryStrip(
                runtime = runtime,
                onClick = onOpenBreakdown
            )
        }

        // Hands-free toggles inside one flat tonal container (zero row dividers)
        item {
            CheroSectionHeader(
                title = "Hands-free options",
                topSpacing = 28.dp,
                bottomSpacing = 12.dp
            )
            ChoresTogglesGroup(
                context = context,
                settings = settings,
                modifier = Modifier.onboardingTarget(OnboardingTarget.HOME_OPTIONS, targetRegistry)
            )
        }

        // Kept after the options item so the onboarding tour's scroll indexes stay the same
        item {
            CheroSectionHeader(
                title = "Sleep timer",
                topSpacing = 28.dp,
                bottomSpacing = 12.dp
            )
            SleepTimerGroup(
                context = context,
                settings = settings,
                sleepTimerEndsAtMs = sleepTimerEndsAtMs,
                nowMs = nowMs
            )
        }
    }
}

@Composable
private fun SleepTimerGroup(
    context: Context,
    settings: CheroSettings,
    sleepTimerEndsAtMs: Long,
    nowMs: Long
) {
    val active = SleepTimerPolicy.isActive(sleepTimerEndsAtMs, nowMs)
    val lockSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    CheroTonalGroup(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)) {
        Text(
            text = if (active) {
                "Pauses at ${formatClockTime(context, sleepTimerEndsAtMs)}"
            } else {
                "Off"
            },
            style = MaterialTheme.typography.titleSmall,
            color = CheroInkPrimary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = if (active) {
                SleepTimerPolicy.formatRemaining(SleepTimerPolicy.remainingMs(sleepTimerEndsAtMs, nowMs)) +
                    ". Tap a time to restart it."
            } else {
                "Pick a time and Chero pauses itself, so it stops skipping once you fall asleep."
            },
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SleepTimerPresetChip(
                label = "Off",
                selected = !active,
                onClick = { CheroRepository.cancelSleepTimer() },
                modifier = Modifier.weight(1f)
            )
            for (minutes in SleepTimerPolicy.PRESET_MINUTES) {
                SleepTimerPresetChip(
                    label = SleepTimerPolicy.presetLabel(minutes),
                    selected = false,
                    onClick = {
                        CheroRepository.startSleepTimer(minutes)
                        Toast.makeText(
                            context,
                            "Chero pauses in ${SleepTimerPolicy.presetLabel(minutes)}",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        CheroSwitchRow(
            title = "Lock screen when it ends",
            subtitle = if (lockSupported) {
                "Video apps keep the screen on while playing. This lets your phone sleep."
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
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) CheroInkPrimary else CheroBg,
        border = if (selected) null else BorderStroke(1.dp, CheroOutlineStrong),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) CheroBg else CheroInkPrimary,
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
    modifier: Modifier = Modifier
) {
    val dotColor = when {
        !runtime.serviceConnected -> StatusOff
        !settings.monitoringEnabled || runtime.phase == EnginePhase.PAUSED -> CheroInkMuted
        runtime.phase == EnginePhase.USER_INTERACTING -> CheroInkMuted
        runtime.phase == EnginePhase.COUNTDOWN_ACTIVE -> StatusTimer
        runtime.phase == EnginePhase.SETTLING -> StatusTimer
        runtime.phase == EnginePhase.COOLDOWN -> StatusCooldown
        else -> StatusActive
    }

    val isTimedSwipeMode = settings.detectionMode == DetectionMode.FIXED_TIMER
    val isEpisodeMode = settings.detectionMode == DetectionMode.ADS_AND_EPISODES

    val isTapOnlyActive = runtime.activeAppProfile == AppActionProfile.TAP_ONLY

    val capsuleLabel = when {
        !runtime.serviceConnected -> "TURNED OFF"
        !settings.monitoringEnabled || runtime.phase == EnginePhase.PAUSED -> "PAUSED"
        runtime.phase == EnginePhase.USER_INTERACTING -> "HOLDING"
        runtime.phase == EnginePhase.WATCHING && runtime.isAdMuted -> "AD MUTED"
        runtime.phase == EnginePhase.WATCHING && isTapOnlyActive -> "TAP SKIP ONLY"
        runtime.phase == EnginePhase.WATCHING -> if (isEpisodeMode) "ADS + EPISODES" else "WATCHING"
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
        runtime.phase == EnginePhase.WATCHING -> if (isEpisodeMode) {
            "Watching ads & episodes"
        } else {
            "Watching for ads"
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
        // Compact semantic live status capsule (only color on the screen)
        Surface(
            shape = CircleShape,
            color = CheroSurface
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
                    color = CheroInkPrimary
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = headline,
            style = MaterialTheme.typography.headlineLarge,
            color = CheroInkPrimary
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = runtime.statusDetail,
            style = MaterialTheme.typography.bodyMedium,
            color = CheroInkSecondary
        )

        if (sleepTimerLine != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = sleepTimerLine,
                style = MaterialTheme.typography.bodySmall,
                color = CheroInkSecondary
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        if (runtime.serviceConnected) {
            // Asymmetric 2-tier action hierarchy: 1 solid primary CTA + 1 quiet outlined secondary CTA
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CheroPrimaryButton(
                    text = openButtonLabel,
                    trailingIconRes = R.drawable.ic_lucide_arrow_up_right,
                    onClick = { launchPreferredTarget(context, settings) },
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
                onClick = { openAccessibilitySettings(context) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Quick 1-tap mode switch for chores (Ads only vs Ads + Auto-Next Episode vs Timed)
        val modeIndex = when (settings.detectionMode) {
            DetectionMode.SMART_AD_COUNTDOWN -> 0
            DetectionMode.ADS_AND_EPISODES -> 1
            DetectionMode.FIXED_TIMER -> 2
        }
        CheroSegmentedControl(
            options = listOf("Ads only", "Ads + Ep", "Timed"),
            selectedIndex = modeIndex,
            onSelect = { idx ->
                val chosen = when (idx) {
                    1 -> DetectionMode.ADS_AND_EPISODES
                    2 -> DetectionMode.FIXED_TIMER
                    else -> DetectionMode.SMART_AD_COUNTDOWN
                }
                if (chosen != settings.detectionMode) {
                    CheroRepository.updateSettings { it.copy(detectionMode = chosen) }
                }
            }
        )
    }
}

@Composable
private fun AccessibilitySetupSection(context: Context) {
    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        Text(
            text = "First-time setup help",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = CheroInkPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "1. Tap Turn On Auto-Swipe above, open Installed apps, tap Chero Auto-Swipe, and switch it on.\n" +
                "2. If your phone blocks the switch as restricted, tap Open App Permissions below, open the top-right menu, pick Allow restricted settings, then go back and switch it on.",
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary
        )
        Spacer(modifier = Modifier.height(12.dp))
        CheroSecondaryButton(
            text = "Open App Permissions",
            leadingIconRes = R.drawable.ic_lucide_external_link,
            onClick = { openAppInfoSettings(context) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun InlineTelemetryStrip(
    runtime: CheroRuntimeState,
    onClick: () -> Unit
) {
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
            .padding(vertical = 6.dp)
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
                .background(CheroOutline)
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
                .background(CheroOutline)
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
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 6.dp)
    ) {
        Text(
            text = value,
            style = TabularNumberLarge,
            color = CheroInkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ChoresTogglesGroup(
    context: Context,
    settings: CheroSettings,
    modifier: Modifier = Modifier
) {
    val ocrSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val hasProximitySensor = remember { ProximityWaveController.isSensorAvailable(context) }
    CheroTonalGroup(modifier = modifier) {
        CheroSwitchRow(
            title = "Skip regular ads right away",
            subtitle = "Swipes past normal Sponsored ads that have no timer",
            checked = settings.autoSwipeNoCountdownAds,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(autoSwipeNoCountdownAds = v) }
            }
        )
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
            subtitle = if (hasProximitySensor) {
                "Single wave over top sensor swipes up; double wave pauses"
            } else {
                "Proximity sensor is not available on this phone"
            },
            checked = settings.proximityWaveEnabled && hasProximitySensor,
            enabled = hasProximitySensor,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(proximityWaveEnabled = v) }
            }
        )
        CheroSwitchRow(
            title = "Read timer on video",
            subtitle = if (ocrSupported) {
                "Extra backup that reads ad timers directly from the screen"
            } else {
                "Needs Android 11 or newer. Standard ad detection still works."
            },
            checked = settings.ocrFallbackEnabled && ocrSupported,
            enabled = ocrSupported,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(ocrFallbackEnabled = v) }
            }
        )
        CheroSwitchRow(
            title = "Mute video ads",
            subtitle = "Temporarily mutes media audio while waiting for Skip on YouTube and streaming apps",
            checked = settings.muteVideoAds,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(muteVideoAds = v) }
            }
        )
        CheroSwitchRow(
            title = "Play sound when skipping",
            subtitle = "Plays a soft beep each time Chero skips an ad for you",
            checked = settings.soundOnSwipe,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(soundOnSwipe = v) }
            }
        )
        CheroSwitchRow(
            title = "Show floating button",
            subtitle = "Small movable button over video apps to pause or skip anytime",
            checked = settings.showFloatingPill,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(showFloatingPill = v) }
            }
        )
    }
}

private fun openAccessibilitySettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        Toast.makeText(context, "Could not open Accessibility Settings", Toast.LENGTH_SHORT).show()
    }
}

private fun openAppInfoSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        Toast.makeText(context, "Could not open App Info", Toast.LENGTH_SHORT).show()
    }
}

private fun launchPreferredTarget(context: Context, settings: CheroSettings) {
    val launched = TargetAppCatalog.launchTargetApp(context, settings)
    if (launched == null) {
        Toast.makeText(context, "No selected target app installed on this device", Toast.LENGTH_SHORT).show()
    }
}
