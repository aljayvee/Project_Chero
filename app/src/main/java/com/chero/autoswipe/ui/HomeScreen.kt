package com.chero.autoswipe.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroRuntimeState
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.data.WaveSensorMode
import com.chero.autoswipe.engine.SleepTimerPolicy
import com.chero.autoswipe.service.ProximityWaveController
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    context: Context,
    settings: CheroSettings,
    runtime: CheroRuntimeState,
    hasOpenedAppPermissions: Boolean = false,
    onPermissionsOpened: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    targetRegistry: OnboardingTargetRegistry? = null,
    sleepTimerEndsAtMs: Long = 0L,
    sleepTimerPresetMinutes: Int? = null,
    onShowMessage: (String) -> Unit = {}
) {
    var showModeSheet by remember { mutableStateOf(false) }
    var showTargetAppPicker by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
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

    if (showSleepTimerSheet) {
        SleepTimerSheet(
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
            },
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showWaveSensorTest) {
        WaveSensorTestSheet(
            settings = settings,
            onDismiss = { showWaveSensorTest = false }
        )
    }

    if (!runtime.serviceConnected) {
        val setupState = remember(hasOpenedAppPermissions) {
            HomeSetupStateResolver.resolve(
                sdkInt = Build.VERSION.SDK_INT,
                hasOpenedAppPermissions = hasOpenedAppPermissions
            )
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                HomeSetupView(
                    setupState = setupState,
                    onOpenAppPermissions = {
                        if (openAppInfoSettings(context)) {
                            onPermissionsOpened()
                        } else {
                            onShowMessage("Could not open App Info")
                        }
                    },
                    onTurnOnAutoSwipe = {
                        if (!openAccessibilitySettings(context)) {
                            onShowMessage("Could not open Accessibility Settings")
                        }
                    },
                    modifier = Modifier.onboardingTarget(OnboardingTarget.HOME_STATUS, targetRegistry)
                )
            }
        }
        return
    }

    val targetSummary = remember(settings.targetPackages) {
        TargetAppCatalog.summarizeSelectedApps(context, settings)
    }
    val sleepTimerRemaining = if (sleepTimerActive) {
        SleepTimerPolicy.formatRemaining(SleepTimerPolicy.remainingMs(sleepTimerEndsAtMs, nowMs))
    } else {
        null
    }
    val sleepTimerSubtitle = if (sleepTimerActive) {
        "Pauses at ${formatSleepClockTime(context, sleepTimerEndsAtMs)}"
    } else {
        "Off"
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Glanceable live status & primary launch / pause actions
        item {
            ActiveStatusBand(
                context = context,
                settings = settings,
                runtime = runtime,
                onLaunchFailed = {
                    onShowMessage("No selected target app installed on this phone")
                },
                modifier = Modifier.onboardingTarget(OnboardingTarget.HOME_STATUS, targetRegistry)
            )
        }

        // 2. Quick Setup: Target apps, Detection mode, and compact Sleep timer entry
        item {
            Spacer(modifier = Modifier.height(20.dp))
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
                    iconRes = R.drawable.ic_lucide_sliders_horizontal,
                    title = settings.detectionMode.label,
                    subtitle = detectionModeShortSummary(settings),
                    onClick = { showModeSheet = true }
                )
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                CheroCategoryRow(
                    iconRes = R.drawable.ic_lucide_clock,
                    title = "Sleep timer",
                    subtitle = sleepTimerSubtitle,
                    trailingBadge = sleepTimerRemaining,
                    onClick = { showSleepTimerSheet = true }
                )
            }
        }

        // 3. Focused Everyday Quick Toggles (concise 1-line subtitles, zero duplication in Settings)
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
    }
}

@Composable
private fun HomeSetupView(
    setupState: HomeSetupUiState,
    onOpenAppPermissions: () -> Unit,
    onTurnOnAutoSwipe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors

    Column(modifier = modifier.fillMaxWidth()) {
        LiveStatusCapsule(
            dotColor = semantic.off,
            label = "SETUP NEEDED"
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Set up Auto-Swipe",
            style = MaterialTheme.typography.headlineLarge,
            color = scheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = if (setupState.requiresRestrictedSettingsStep) {
                "Complete these 2 steps in phone settings to get started."
            } else {
                "Enable Chero in Accessibility settings to get started."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(22.dp))

        if (setupState.requiresRestrictedSettingsStep) {
            HomeSetupStepBlock(
                stepNumber = 1,
                status = setupState.permissionsStepStatus,
                title = "Allow restricted settings",
                instruction = "In App Info, tap the top-right menu and choose Allow restricted settings.",
                actionLabel = if (setupState.permissionsStepStatus == SetupStepStatus.COMPLETED) {
                    "Open again"
                } else {
                    "Open App Permissions"
                },
                actionIconRes = R.drawable.ic_lucide_external_link,
                onAction = onOpenAppPermissions
            )

            Spacer(modifier = Modifier.height(14.dp))

            HomeSetupStepBlock(
                stepNumber = 2,
                status = setupState.accessibilityStepStatus,
                title = "Turn on Auto-Swipe",
                instruction = "Open Installed apps, tap Chero Auto-Swipe, and switch it on.",
                actionLabel = "Turn On Auto-Swipe",
                actionIconRes = R.drawable.ic_lucide_arrow_right,
                onAction = onTurnOnAutoSwipe
            )
        } else {
            HomeSetupStepBlock(
                stepNumber = 1,
                status = SetupStepStatus.ACTIVE,
                title = "Turn on Auto-Swipe",
                instruction = "Open Installed apps, tap Chero Auto-Swipe, and switch it on.",
                actionLabel = "Turn On Auto-Swipe",
                actionIconRes = R.drawable.ic_lucide_arrow_right,
                onAction = onTurnOnAutoSwipe
            )
        }
    }
}

@Composable
private fun HomeSetupStepBlock(
    stepNumber: Int,
    status: SetupStepStatus,
    title: String,
    instruction: String,
    actionLabel: String,
    @DrawableRes actionIconRes: Int,
    onAction: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val isActive = status == SetupStepStatus.ACTIVE
    val isCompleted = status == SetupStepStatus.COMPLETED

    Surface(
        shape = ContainerCornerShape,
        color = if (isActive) scheme.surfaceContainerLow else scheme.surface,
        border = BorderStroke(1.dp, if (isActive) scheme.outline else scheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isActive) scheme.primary else scheme.surfaceContainerHigh)
            ) {
                if (isCompleted) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_check),
                        contentDescription = "Completed",
                        tint = semantic.active,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(
                        text = stepNumber.toString(),
                        style = TabularNumberMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isActive) scheme.onPrimary else scheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = instruction,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(14.dp))
                if (isActive) {
                    CheroPrimaryButton(
                        text = actionLabel,
                        trailingIconRes = actionIconRes,
                        onClick = onAction
                    )
                } else {
                    CheroSecondaryButton(
                        text = actionLabel,
                        trailingIconRes = actionIconRes,
                        onClick = onAction
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveStatusCapsule(
    dotColor: androidx.compose.ui.graphics.Color,
    label: String
) {
    val scheme = MaterialTheme.colorScheme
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
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface
            )
        }
    }
}

@Composable
private fun ActiveStatusBand(
    context: Context,
    settings: CheroSettings,
    runtime: CheroRuntimeState,
    onLaunchFailed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors

    val dotColor = when {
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
        LiveStatusCapsule(
            dotColor = dotColor,
            label = capsuleLabel
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = headline,
            style = MaterialTheme.typography.headlineLarge,
            color = scheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = runtime.statusDetail,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(18.dp))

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
            subtitle = "Stay awake while watching",
            checked = settings.keepScreenAwake,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(keepScreenAwake = v) }
            }
        )
        CheroSwitchRow(
            title = "Wave hand to swipe",
            subtitle = when {
                !hasProximitySensor -> "Not available on this phone"
                settings.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL ->
                    "Wave up or down using front camera"
                settings.waveDoubleSwipeBackEnabled ->
                    "1 wave next · 2 waves back · hold pauses"
                else ->
                    "Wave over top sensor · hold to pause"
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
            subtitle = "Silence audio during ad countdowns",
            checked = settings.muteVideoAds,
            onCheckedChange = { v ->
                CheroRepository.updateSettings { it.copy(muteVideoAds = v) }
            }
        )
        CheroSwitchRow(
            title = "Show floating button",
            subtitle = "Movable pill to pause, skip, or teach",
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
