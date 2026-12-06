package com.chero.autoswipe.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroRuntimeState
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EpisodeSensitivity
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.service.CheroAccessibilityService
import com.chero.autoswipe.service.CheroTileService
import com.chero.autoswipe.service.ProximityWaveController
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.StatusOff
import java.util.Locale
import kotlin.math.roundToInt

private val NoCountdownDelayPresets = listOf(
    "0.3s" to 300L,
    "0.5s" to 500L,
    "1.0s" to 1000L,
    "2.0s" to 2000L,
    "3.0s" to 3000L
)

private val FixedIntervalPresets = listOf(
    "15s" to 15,
    "30s" to 30,
    "60s" to 60,
    "120s" to 120
)

private val EpisodeSensitivityPresets = listOf(
    EpisodeSensitivity.FAST.label to EpisodeSensitivity.FAST,
    EpisodeSensitivity.BALANCED.label to EpisodeSensitivity.BALANCED,
    EpisodeSensitivity.SAFE.label to EpisodeSensitivity.SAFE
)

private val SwipeFeelPresets = listOf(
    FeelPresetOption(title = "Fast", detail = "200 ms", durationMs = 200L),
    FeelPresetOption(title = "Normal", detail = "320 ms", durationMs = 320L),
    FeelPresetOption(title = "Gentle", detail = "440 ms", durationMs = 440L),
    FeelPresetOption(title = "Slow", detail = "560 ms", durationMs = 560L)
)

@Composable
fun SettingsScreen(
    settings: CheroSettings,
    runtime: CheroRuntimeState = CheroRuntimeState(),
    listState: LazyListState = rememberLazyListState(),
    targetRegistry: OnboardingTargetRegistry? = null,
    onReplayTour: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showResetConfirm by remember { mutableStateOf(false) }
    var showSwipeCalibration by remember { mutableStateOf(false) }
    var showTargetAppPicker by remember { mutableStateOf(false) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }
    var isIgnoringBatteryOpt by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    val hasProximitySensor = remember { ProximityWaveController.isSensorAvailable(context) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    activeLegalDoc?.let { doc ->
        LegalDocumentSheet(
            initialDocument = doc,
            onDismiss = { activeLegalDoc = null }
        )
    }

    if (showSwipeCalibration) {
        SwipeCalibrationSheet(
            settings = settings,
            onDismiss = { showSwipeCalibration = false }
        )
    }

    if (showTargetAppPicker) {
        TargetAppPickerSheet(
            settings = settings,
            onDismiss = { showTargetAppPicker = false }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = CheroBg,
            title = {
                Text(
                    text = "Restore default settings?",
                    style = MaterialTheme.typography.titleMedium,
                    color = CheroInkPrimary
                )
            },
            text = {
                Text(
                    text = "This puts all timing options and saved ad words back to their original defaults.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CheroInkSecondary
                )
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = CheroInkSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        CheroRepository.resetDefaults()
                        Toast.makeText(context, "Default settings restored", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(
                        text = "Restore",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = StatusOff
                    )
                }
            }
        )
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // How Chero works
        item {
            val visualBackupSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            CheroSectionHeader(
                title = "How Chero works",
                topSpacing = 6.dp,
                bottomSpacing = 10.dp
            )
            val modeOptions = listOf(
                CheroDropdownOption(
                    value = DetectionMode.SMART_AD_COUNTDOWN,
                    label = DetectionMode.SMART_AD_COUNTDOWN.label,
                    subtitle = "Only skips ads and timers; never interrupts normal videos"
                ),
                CheroDropdownOption(
                    value = DetectionMode.ADS_AND_EPISODES,
                    label = DetectionMode.ADS_AND_EPISODES.label,
                    subtitle = "Skips ads and auto-swipes when a drama episode finishes or loops"
                ),
                CheroDropdownOption(
                    value = DetectionMode.FIXED_TIMER,
                    label = DetectionMode.FIXED_TIMER.label,
                    subtitle = "Swipes up automatically every ${settings.fixedIntervalSeconds}s on all videos"
                )
            )
            CheroDropdownField(
                options = modeOptions,
                selectedValue = settings.detectionMode,
                showSelectedSubtitle = true,
                onSelect = { chosen ->
                    CheroRepository.updateSettings { it.copy(detectionMode = chosen.value) }
                    val message = when (chosen.value) {
                        DetectionMode.SMART_AD_COUNTDOWN -> "Using Auto-Detect Ads: skips ads only"
                        DetectionMode.ADS_AND_EPISODES -> "Using Ads + Auto-Next Episode: skips ads and advances finished episodes"
                        DetectionMode.FIXED_TIMER -> "Using Timed Swipe: swipes every ${settings.fixedIntervalSeconds}s"
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            )
            if (settings.detectionMode == DetectionMode.ADS_AND_EPISODES) {
                Spacer(modifier = Modifier.height(10.dp))
                CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    CheroPresetOptionRow(
                        title = "Episode detection speed",
                        subtitle = settings.episodeSensitivity.summary,
                        valueText = settings.episodeSensitivity.label,
                        options = EpisodeSensitivityPresets,
                        selectedValue = settings.episodeSensitivity,
                        onSelect = { chosen ->
                            CheroRepository.updateSettings { it.copy(episodeSensitivity = chosen) }
                        }
                    )
                    CheroSwitchRow(
                        title = "Tap Next Episode buttons",
                        subtitle = "Taps clickable Next Episode buttons when shown, otherwise swipes up",
                        checked = settings.tapNextEpisodeButtons,
                        onCheckedChange = { v ->
                            CheroRepository.updateSettings { it.copy(tapNextEpisodeButtons = v) }
                        }
                    )
                    CheroSwitchRow(
                        title = "Visual loop & freeze backup",
                        subtitle = if (visualBackupSupported) {
                            "Detects frozen end frames and silent loops when an app hides its progress bar"
                        } else {
                            "Needs Android 11 or newer. SeekBar and Next Episode button detection still work."
                        },
                        checked = settings.episodeVisualBackupEnabled && visualBackupSupported,
                        enabled = visualBackupSupported,
                        onCheckedChange = { v ->
                            CheroRepository.updateSettings { it.copy(episodeVisualBackupEnabled = v) }
                        }
                    )
                }
            }
            if (settings.detectionMode == DetectionMode.FIXED_TIMER) {
                Spacer(modifier = Modifier.height(10.dp))
                CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    CheroPresetOptionRow(
                        title = "Swipe every",
                        subtitle = "Pick a time or adjust in 5-second steps below",
                        valueText = "${settings.fixedIntervalSeconds}s",
                        options = FixedIntervalPresets,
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

        // Timing & speed: 4 distinct purpose-built controls
        item {
            CheroSectionHeader(
                title = "Timing & speed",
                topSpacing = 26.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.onboardingTarget(OnboardingTarget.SETTINGS_TIMING, targetRegistry)
            ) {
                // 1. Quick Preset Chip Row
                CheroPresetOptionRow(
                    title = "Wait before skipping normal ads",
                    subtitle = "How long to wait before swiping past Sponsored ads",
                    valueText = String.format(Locale.US, "%.1fs", settings.noCountdownSwipeDelayMs / 1000f),
                    options = NoCountdownDelayPresets,
                    selectedValue = settings.noCountdownSwipeDelayMs,
                    onSelect = { ms ->
                        CheroRepository.updateSettings { it.copy(noCountdownSwipeDelayMs = ms) }
                    }
                )

                Spacer(modifier = Modifier.height(6.dp))

                // 2. Inline Precision Stepper
                CheroStepperRow(
                    title = "Wait after timer ends",
                    subtitle = "Short pause after an ad countdown hits zero",
                    valueText = String.format(Locale.US, "%.1fs", settings.postCountdownDelayMs / 1000f),
                    canDecrement = settings.postCountdownDelayMs > 0L,
                    canIncrement = settings.postCountdownDelayMs < 3000L,
                    onDecrement = {
                        CheroRepository.updateSettings {
                            it.copy(postCountdownDelayMs = (it.postCountdownDelayMs - 100L).coerceAtLeast(0L))
                        }
                    },
                    onIncrement = {
                        CheroRepository.updateSettings {
                            it.copy(postCountdownDelayMs = (it.postCountdownDelayMs + 100L).coerceAtMost(3000L))
                        }
                    }
                )

                Spacer(modifier = Modifier.height(6.dp))

                // 3. Slim Custom Monochrome Scrubber
                CheroSlimScrubberRow(
                    title = "Pause between skips",
                    subtitle = "Stops Chero from accidentally skipping your next episode",
                    valueText = String.format(Locale.US, "%.1fs", settings.swipeCooldownMs / 1000f),
                    minLabel = "2.0s",
                    maxLabel = "10.0s",
                    value = settings.swipeCooldownMs.toFloat(),
                    range = 2000f..10000f,
                    onValueChange = { v ->
                        val snapped = (v / 500f).roundToInt() * 500L
                        CheroRepository.updateSettings { it.copy(swipeCooldownMs = snapped) }
                    }
                )

                Spacer(modifier = Modifier.height(6.dp))

                // 4. Tactile 4-Tier Speed Picker
                CheroFeelSelectorRow(
                    title = "Swipe speed",
                    subtitle = "How fast Chero swipes up to the next video",
                    options = SwipeFeelPresets,
                    selectedDurationMs = settings.swipeDurationMs,
                    onSelect = { ms ->
                        CheroRepository.updateSettings { it.copy(swipeDurationMs = ms) }
                    }
                )

                Spacer(modifier = Modifier.height(6.dp))

                // 5. Visual Swipe Path Calibration launcher
                val startPct = (settings.swipeStartYFraction * 100f).roundToInt()
                val endPct = (settings.swipeEndYFraction * 100f).roundToInt()
                CheroActionRow(
                    title = "Swipe path",
                    subtitle = "Start ${startPct}% to End ${endPct}% - drag handles to calibrate",
                    onClick = { showSwipeCalibration = true }
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            CheroSecondaryButton(
                text = "Try a Test Swipe",
                leadingIconRes = R.drawable.ic_lucide_chevrons_up,
                onClick = {
                    val ok = CheroAccessibilityService.requestManualSwipe()
                    if (!ok) {
                        Toast.makeText(context, "Turn on Auto-Swipe first so Chero can test a swipe.", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Extra controls
        item {
            CheroSectionHeader(
                title = "Extra controls",
                topSpacing = 26.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                val targetSummary = remember(settings.targetPackages) {
                    TargetAppCatalog.summarizeSelectedApps(context, settings)
                }
                CheroActionRow(
                    title = "Target apps",
                    subtitle = targetSummary,
                    onClick = { showTargetAppPicker = true }
                )
                CheroSwitchRow(
                    title = "Pause while interacting",
                    subtitle = "Holds swipes while typing, reading comments, or searching",
                    checked = settings.autoPauseWhileInteracting,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(autoPauseWhileInteracting = v) }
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
                    title = "Tap Skip & Close buttons",
                    subtitle = "Automatically taps Skip Ad or Close on pop-up ads",
                    checked = settings.tapSkipButtons,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(tapSkipButtons = v) }
                    }
                )
                CheroSwitchRow(
                    title = "Mute video ads",
                    subtitle = "Temporarily mutes media audio during unskippable ads in Tap-Skip apps",
                    checked = settings.muteVideoAds,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(muteVideoAds = v) }
                    }
                )
                val pillControlsAvailable = settings.showFloatingPill && !runtime.accessibilityButtonActive
                val onlyInTargetSubtitle = when {
                    !settings.showFloatingPill -> "Turn on Show floating button on Home to use this option"
                    runtime.accessibilityButtonActive -> "Android's Accessibility shortcut is active, so the status pill only appears during ads"
                    else -> "Hides the floating button when you leave your selected apps"
                }
                val dimPillSubtitle = when {
                    !settings.showFloatingPill -> "Turn on Show floating button on Home to use this option"
                    runtime.accessibilityButtonActive -> "Android's Accessibility shortcut is active, so the status pill stays hidden while watching"
                    else -> "Dims the floating button during episodes so it stays out of the way"
                }
                CheroSwitchRow(
                    title = "Only show button in target apps",
                    subtitle = onlyInTargetSubtitle,
                    checked = settings.onlyShowPillInTargetApp,
                    enabled = pillControlsAvailable,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(onlyShowPillInTargetApp = v) }
                    }
                )
                CheroSwitchRow(
                    title = "Fade button while watching",
                    subtitle = dimPillSubtitle,
                    checked = settings.dimPillWhileWatching,
                    enabled = pillControlsAvailable,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(dimPillWhileWatching = v) }
                    }
                )
                CheroSwitchRow(
                    title = "Vibrate when skipping",
                    subtitle = "Gives a light vibration each time Chero skips an ad",
                    checked = settings.vibrateOnSwipe,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(vibrateOnSwipe = v) }
                    }
                )
                CheroSwitchRow(
                    title = "Work in other apps too",
                    subtitle = "Turn on if you watch dramas outside TikTok or want to test",
                    checked = settings.allowAnyAppForTesting,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(allowAnyAppForTesting = v) }
                    }
                )
                CheroActionRow(
                    title = "Keep running in background",
                    subtitle = if (isIgnoringBatteryOpt) {
                        "Unrestricted - protected from background battery kills"
                    } else {
                        "Open phone battery settings so Chero is not stopped while watching"
                    },
                    onClick = { openBatteryOptimizationSettings(context) }
                )
                CheroActionRow(
                    title = "Add to Quick Settings",
                    subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        "Pause or resume Chero from the notification shade"
                    } else {
                        "Swipe down twice, tap the edit (pencil) button, and drag Chero into your tiles"
                    },
                    onClick = { requestAddQuickSettingsTile(context) }
                )
            }
        }

        // Legal
        item {
            CheroSectionHeader(
                title = "Legal",
                topSpacing = 26.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                LegalDocumentRow(
                    title = LegalDocumentType.TERMS.title,
                    subtitle = "App usage rules, Accessibility disclosure, and third-party terms",
                    onClick = { activeLegalDoc = LegalDocumentType.TERMS }
                )
                LegalDocumentRow(
                    title = LegalDocumentType.PRIVACY.title,
                    subtitle = "Offline design, on-device OCR, and local storage details",
                    onClick = { activeLegalDoc = LegalDocumentType.PRIVACY }
                )
            }
        }

        // Replay app tour & restore defaults
        item {
            Spacer(modifier = Modifier.height(24.dp))
            CheroSecondaryButton(
                text = "Replay App Tour",
                leadingIconRes = R.drawable.ic_lucide_circle_help,
                onClick = onReplayTour,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            CheroSecondaryButton(
                text = "Restore Default Settings",
                leadingIconRes = R.drawable.ic_lucide_rotate_ccw,
                onClick = { showResetConfirm = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Android 13+ shows a system prompt to add the tile in one tap. Older versions have no API for
 * that, so explain how to add it by hand.
 */
private fun requestAddQuickSettingsTile(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(
            context,
            "Swipe down twice, tap the edit (pencil) button, and drag Chero into your tiles",
            Toast.LENGTH_LONG
        ).show()
        return
    }
    try {
        val statusBar = context.getSystemService(StatusBarManager::class.java) ?: return
        statusBar.requestAddTileService(
            ComponentName(context, CheroTileService::class.java),
            context.getString(R.string.quick_settings_tile_label),
            Icon.createWithResource(context, R.drawable.ic_lucide_chevrons_up),
            context.mainExecutor
        ) { result ->
            val message = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Chero added to Quick Settings"
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Chero is already in Quick Settings"
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> null
                else -> "Couldn't add the tile. Add Chero from the Quick Settings edit menu."
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
    } catch (_: Throwable) {
        Toast.makeText(context, "Couldn't add the tile. Add Chero from the Quick Settings edit menu.", Toast.LENGTH_SHORT).show()
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    return try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    } catch (_: Throwable) {
        false
    }
}

private fun openBatteryOptimizationSettings(context: Context) {
    val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(batteryIntent)
        return
    } catch (_: Throwable) {
    }

    try {
        val appInfoIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(appInfoIntent)
    } catch (_: Throwable) {
        Toast.makeText(context, "Could not open Battery Settings", Toast.LENGTH_SHORT).show()
    }
}
