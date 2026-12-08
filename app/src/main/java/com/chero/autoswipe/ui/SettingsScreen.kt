package com.chero.autoswipe.ui

import android.Manifest
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chero.autoswipe.BuildConfig
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppThemeMode
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroRuntimeState
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.HandGestureSensitivity
import com.chero.autoswipe.data.HeadMotionSensitivity
import com.chero.autoswipe.data.SwitchAction
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.data.WaveSensorMode
import com.chero.autoswipe.service.CheroAccessibilityService
import com.chero.autoswipe.service.CheroTileService
import com.chero.autoswipe.service.DeviceMemoryProfile
import com.chero.autoswipe.service.HandGestureTracker
import com.chero.autoswipe.service.HeadMotionTracker
import com.chero.autoswipe.service.ProximityWaveController
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import com.chero.autoswipe.ui.theme.supportsDynamicColor
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** Top level of the Settings sidebar hierarchy. */
enum class SettingsGroup(val title: String) {
    WATCHING("Watching"),
    HANDS_FREE("Hands-free"),
    LOOK_AND_SOUND("Look & sound"),
    APP("App")
}

/**
 * Settings pages shown in the sidebar, in order, under their [group].
 *
 * [sections] are the page's section headers. Each page's LazyColumn emits exactly one `item {}`
 * per section in this order, so a section's index here is also its list index, which is how the
 * sidebar jumps straight to a section. Keep the two in step when adding or moving a section.
 */
enum class SettingsCategory(
    val title: String,
    val group: SettingsGroup,
    @DrawableRes val iconRes: Int,
    val sections: List<String>
) {
    DETECTION_TIMING(
        "Detection & timing",
        SettingsGroup.WATCHING,
        R.drawable.ic_lucide_clock,
        listOf("Detection mode", "Ad & button detection", "Timing & swipe gesture")
    ),
    WAVE_FLOATING(
        "Wave & floating button",
        SettingsGroup.HANDS_FREE,
        R.drawable.ic_lucide_hand,
        listOf("Wave & interaction safety", "Floating button behavior")
    ),
    ASSISTIVE_CONTROLS(
        "Assistive controls",
        SettingsGroup.HANDS_FREE,
        R.drawable.ic_lucide_accessibility,
        listOf(
            "Hardware keys & adaptive switches",
            "Phone volume buttons",
            "External switches & remotes",
            "Hand-gesture control",
            "Head-motion control",
            "Tremor-safe touch & wave"
        )
    ),
    APPEARANCE(
        "Appearance",
        SettingsGroup.LOOK_AND_SOUND,
        R.drawable.ic_lucide_palette,
        listOf("Theme", "Color palette", "Active palette preview")
    ),
    AUDIO_FEEDBACK(
        "Audio & feedback",
        SettingsGroup.LOOK_AND_SOUND,
        R.drawable.ic_lucide_volume_2,
        listOf("Action feedback")
    ),
    SYSTEM_SETUP(
        "System & setup",
        SettingsGroup.APP,
        R.drawable.ic_lucide_shield,
        listOf("System & reliability")
    ),
    ABOUT_LEGAL(
        "About & legal",
        SettingsGroup.APP,
        R.drawable.ic_lucide_circle_help,
        listOf("Developer", "Legal & privacy", "Help & reset")
    );

    companion object {
        val Default = DETECTION_TIMING
    }
}

/** A request from the sidebar to scroll [category]'s page to one of its sections. */
data class SettingsSectionJump(
    val category: SettingsCategory,
    val sectionIndex: Int,
    val requestId: Long
)

private val SwitchDebouncePresets = listOf(
    "0.2s" to 200L,
    "0.35s" to 350L,
    "0.6s" to 600L,
    "0.9s" to 900L
)

private val TremorTouchDebouncePresets = listOf(
    "Off" to 0L,
    "0.35s" to 350L,
    "0.6s" to 600L,
    "1.0s" to 1000L
)

private val TremorTouchHoldPresets = listOf(
    "Off" to 0L,
    "0.25s" to 250L,
    "0.45s" to 450L
)

private val NoCountdownDelayPresets = listOf(
    "0.3s" to 300L,
    "0.5s" to 500L,
    "1.0s" to 1000L,
    "2.0s" to 2000L,
    "3.0s" to 3000L
)

private val SwipeFeelPresets = listOf(
    FeelPresetOption(title = "Fast", detail = "200 ms", durationMs = 200L),
    FeelPresetOption(title = "Normal", detail = "320 ms", durationMs = 320L),
    FeelPresetOption(title = "Gentle", detail = "440 ms", durationMs = 440L),
    FeelPresetOption(title = "Slow", detail = "560 ms", durationMs = 560L)
)

/** What the settings menu shows under "Target apps" and under each page. */
data class SettingsMenuInfo(
    val targetAppsSummary: String,
    val categorySummaries: Map<SettingsCategory, String>
)

/** Live summaries for the settings menu; battery status refreshes when the app resumes. */
@Composable
fun rememberSettingsMenuInfo(settings: CheroSettings): SettingsMenuInfo {
    val context = LocalContext.current
    val isIgnoringBatteryOpt = rememberIgnoringBatteryOptimizations()
    val hasProximitySensor = remember { ProximityWaveController.isSensorAvailable(context) }
    val targetAppsSummary = remember(settings.targetPackages) {
        TargetAppCatalog.summarizeSelectedApps(context, settings)
    }
    return SettingsMenuInfo(
        targetAppsSummary = targetAppsSummary,
        categorySummaries = settingsCategorySummaries(
            settings = settings,
            hasProximitySensor = hasProximitySensor,
            isIgnoringBatteryOpt = isIgnoringBatteryOpt
        )
    )
}

@Composable
private fun rememberIgnoringBatteryOptimizations(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isIgnoring by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoring = isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return isIgnoring
}

/**
 * One settings page, opened as a sub-screen from the settings menu. [pendingJump] scrolls the
 * page to one of its sections; [onJumpHandled] is called once it has.
 */
@Composable
fun SettingsScreen(
    settings: CheroSettings,
    runtime: CheroRuntimeState = CheroRuntimeState(),
    category: SettingsCategory = SettingsCategory.Default,
    pendingJump: SettingsSectionJump? = null,
    onJumpHandled: (SettingsSectionJump) -> Unit = {},
    onReplayTour: () -> Unit = {},
    onShowSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val reducedMotion = rememberReducedMotionEnabled()

    var showResetConfirm by remember { mutableStateOf(false) }
    var showSwipeCalibration by remember { mutableStateOf(false) }
    var showWaveSensorTest by remember { mutableStateOf(false) }
    var showModeSheet by remember { mutableStateOf(false) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }
    val isIgnoringBatteryOpt = rememberIgnoringBatteryOptimizations()
    val hasProximitySensor = remember { ProximityWaveController.isSensorAvailable(context) }

    activeLegalDoc?.let { doc ->
        LegalDocumentSheet(
            initialDocument = doc,
            onDismiss = { activeLegalDoc = null }
        )
    }

    if (showModeSheet) {
        DetectionModeSheet(
            settings = settings,
            onDismiss = { showModeSheet = false },
            onModeChanged = { mode ->
                onShowSnackbar("Mode set to ${mode.label}", null, null)
            }
        )
    }

    if (showSwipeCalibration) {
        SwipeCalibrationSheet(
            settings = settings,
            onDismiss = { showSwipeCalibration = false }
        )
    }

    if (showWaveSensorTest) {
        WaveSensorTestSheet(
            settings = settings,
            onDismiss = { showWaveSensorTest = false }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = scheme.surfaceContainerHigh,
            title = {
                Text(
                    text = "Restore default settings?",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface
                )
            },
            text = {
                Text(
                    text = "This puts all timing options, appearance preferences, and saved ad words back to their original defaults.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        CheroRepository.resetDefaults()
                        onShowSnackbar("Default settings restored", null, null)
                    }
                ) {
                    Text(
                        text = "Restore",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = semantic.off
                    )
                }
            }
        )
    }

    AnimatedContent(
        targetState = category,
        transitionSpec = {
            val duration = if (reducedMotion) 0 else 180
            fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
        },
        label = "settings_category_transition",
        modifier = Modifier.fillMaxSize()
    ) { page ->
        val listState = rememberLazyListState()
        val jump = pendingJump
        LaunchedEffect(jump) {
            if (jump == null || jump.category != page) return@LaunchedEffect
            // Wait for the page's first layout so the section's item exists, then scroll to it
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            val index = jump.sectionIndex.coerceIn(0, listState.layoutInfo.totalItemsCount - 1)
            if (reducedMotion) {
                listState.scrollToItem(index)
            } else {
                listState.animateScrollToItem(index)
            }
            onJumpHandled(jump)
        }

        when (page) {
            SettingsCategory.APPEARANCE -> AppearanceSubScreen(settings = settings, listState = listState)
            SettingsCategory.DETECTION_TIMING -> DetectionTimingSubScreen(
                settings = settings,
                listState = listState,
                onOpenModeSheet = { showModeSheet = true },
                onOpenSwipeCalibration = { showSwipeCalibration = true },
                onTestSwipeFailed = {
                    onShowSnackbar("Turn on Auto-Swipe first so Chero can test a swipe.", null, null)
                }
            )
            SettingsCategory.WAVE_FLOATING -> WaveFloatingSubScreen(
                settings = settings,
                listState = listState,
                runtime = runtime,
                hasProximitySensor = hasProximitySensor,
                onOpenWaveSensorTest = { showWaveSensorTest = true }
            )
            SettingsCategory.ASSISTIVE_CONTROLS -> AssistiveControlsSubScreen(
                settings = settings,
                listState = listState,
                runtime = runtime,
                onShowMessage = { msg -> onShowSnackbar(msg, null, null) }
            )
            SettingsCategory.AUDIO_FEEDBACK -> AudioFeedbackSubScreen(settings = settings, listState = listState)
            SettingsCategory.SYSTEM_SETUP -> SystemSetupSubScreen(
                context = context,
                settings = settings,
                listState = listState,
                isIgnoringBatteryOpt = isIgnoringBatteryOpt,
                onShowMessage = { msg -> onShowSnackbar(msg, null, null) }
            )
            SettingsCategory.ABOUT_LEGAL -> AboutLegalSubScreen(
                listState = listState,
                onContactDeveloper = {
                    if (!openDeveloperEmail(context)) {
                        onShowSnackbar("No email app found. Email address copied.", null, null)
                    }
                },
                onOpenLegalDoc = { activeLegalDoc = it },
                onReplayTour = onReplayTour,
                onRequestReset = { showResetConfirm = true }
            )
        }
    }
}

/** One-line state summaries shown under each page in the Settings sidebar. */
private fun settingsCategorySummaries(
    settings: CheroSettings,
    hasProximitySensor: Boolean,
    isIgnoringBatteryOpt: Boolean
): Map<SettingsCategory, String> {
    val appearance = buildString {
        append(settings.themeMode.label)
        if (supportsDynamicColor()) {
            append(if (settings.dynamicColorEnabled) " · Material You on" else " · Monochrome")
        }
    }

    val swipeSpeedLabel = SwipeFeelPresets
        .minByOrNull { kotlin.math.abs(it.durationMs - settings.swipeDurationMs) }
        ?.title ?: "Normal"
    val detection = "${settings.detectionMode.label} · " +
        "${String.format(Locale.US, "%.1fs", settings.swipeCooldownMs / 1000f)} cooldown · $swipeSpeedLabel"

    val waveFloating = buildString {
        if (hasProximitySensor) {
            append(if (settings.proximityWaveEnabled) "Wave on (${settings.waveSensorMode.shortLabel})" else "Wave off")
        } else {
            append("No wave sensor")
        }
        append(" · ")
        append(if (settings.showFloatingPill) "Floating button on" else "Floating button off")
    }

    val assistive = buildString {
        val parts = ArrayList<String>(4)
        if (settings.hardwareKeysEnabled) {
            parts.add(if (settings.volumeKeysControlEnabled) "Switches + Volume" else "Switches on")
        }
        if (settings.handGestureEnabled) {
            parts.add("Hand gestures")
        } else if (settings.headMotionEnabled) {
            parts.add("Head motion")
        }
        val tremorAny = settings.assistiveTouchDockEnabled ||
            settings.tremorSafeWaveEnabled ||
            settings.lockOverlayPosition ||
            settings.tremorTouchDebounceMs > 0L ||
            settings.tremorTouchHoldMs > 0L
        if (tremorAny) {
            parts.add(if (settings.assistiveTouchDockEnabled) "Assistive dock" else "Tremor-safe on")
        }
        append(if (parts.isEmpty()) "Switches, hand gestures & head motion off" else parts.joinToString(" · "))
    }

    val audio = (if (settings.soundOnSwipe) "Sound on" else "Sound off") + " · " +
        (if (settings.vibrateOnSwipe) "Vibrate on" else "Vibrate off")

    val system = buildString {
        append(if (isIgnoringBatteryOpt) "Battery unrestricted" else "Battery check recommended")
        if (settings.allowAnyAppForTesting) append(" · Any app mode")
    }

    return mapOf(
        SettingsCategory.DETECTION_TIMING to detection,
        SettingsCategory.WAVE_FLOATING to waveFloating,
        SettingsCategory.ASSISTIVE_CONTROLS to assistive,
        SettingsCategory.APPEARANCE to appearance,
        SettingsCategory.AUDIO_FEEDBACK to audio,
        SettingsCategory.SYSTEM_SETUP to system,
        SettingsCategory.ABOUT_LEGAL to "Developer, Terms, Privacy, and app tour"
    )
}

@Composable
private fun AppearanceSubScreen(settings: CheroSettings, listState: LazyListState) {
    val scheme = MaterialTheme.colorScheme
    val dynamicSupported = supportsDynamicColor()
    val themeModes = AppThemeMode.entries
    val selectedThemeIdx = themeModes.indexOf(settings.themeMode).coerceAtLeast(0)

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.APPEARANCE.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroSegmentedControl(
                options = themeModes.map { it.label },
                selectedIndex = selectedThemeIdx,
                onSelect = { idx ->
                    val chosen = themeModes.getOrElse(idx) { AppThemeMode.SYSTEM }
                    CheroRepository.updateSettings { it.copy(themeMode = chosen) }
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Dark theme reduces glare during evening viewing and bedtime sleep timer sessions.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.APPEARANCE.sections[1],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                CheroSwitchRow(
                    title = "Material You dynamic color",
                    subtitle = if (dynamicSupported) {
                        "Adapts surfaces and controls to your Android wallpaper palette. Turn off for pure monochrome."
                    } else {
                        "Needs Android 12 or newer. Using monochrome Light and Dark palettes."
                    },
                    checked = settings.dynamicColorEnabled && dynamicSupported,
                    enabled = dynamicSupported,
                    onCheckedChange = { enabled ->
                        CheroRepository.updateSettings { it.copy(dynamicColorEnabled = enabled) }
                    }
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.APPEARANCE.sections[2],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PaletteSwatch("Primary", scheme.primary, scheme.onPrimary, Modifier.weight(1f))
                    PaletteSwatch("Accent", scheme.secondaryContainer, scheme.onSecondaryContainer, Modifier.weight(1f))
                    PaletteSwatch("Surface", scheme.surface, scheme.onSurface, Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "The floating pill over video apps stays matte dark so it never glares over full-screen playback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PaletteSwatch(
    label: String,
    fill: Color,
    ink: Color,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(52.dp)
            .clip(ControlCornerShape)
            .background(fill)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, ControlCornerShape)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = ink
        )
    }
}

@Composable
private fun DetectionTimingSubScreen(
    settings: CheroSettings,
    listState: LazyListState,
    onOpenModeSheet: () -> Unit,
    onOpenSwipeCalibration: () -> Unit,
    onTestSwipeFailed: () -> Unit
) {
    val visualBackupSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val ocrSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.DETECTION_TIMING.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                CheroActionRow(
                    title = settings.detectionMode.label,
                    subtitle = detectionModeShortSummary(settings),
                    onClick = onOpenModeSheet
                )
            }

            if (settings.detectionMode.isAutoNext) {
                Spacer(modifier = Modifier.height(12.dp))
                CheroTonalGroup {
                    CheroSwitchRow(
                        title = "Detect app auto-scroll",
                        subtitle = "After an episode ends, waits to see if the app moves on by itself and swipes only if it does not.",
                        checked = settings.episodeAutoScrollWatch,
                        onCheckedChange = { v ->
                            CheroRepository.updateSettings { it.copy(episodeAutoScrollWatch = v) }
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
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.DETECTION_TIMING.sections[1],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                CheroSwitchRow(
                    title = "Skip regular ads right away",
                    subtitle = "Swipes past normal Sponsored ads that have no countdown timer",
                    checked = settings.autoSwipeNoCountdownAds,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(autoSwipeNoCountdownAds = v) }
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
                    title = "Read timer on video (OCR)",
                    subtitle = if (ocrSupported) {
                        "On-device backup that reads ad timers rendered inside the video frame"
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
                    title = "Visual button matching",
                    subtitle = if (visualBackupSupported) {
                        "Matches saved image crops of icon-only X or Skip buttons on screen"
                    } else {
                        "Needs Android 11 or newer for live visual matching."
                    },
                    checked = settings.visualTargetingEnabled && visualBackupSupported,
                    enabled = visualBackupSupported,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(visualTargetingEnabled = v) }
                    }
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.DETECTION_TIMING.sections[2],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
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
                val startPct = (settings.swipeStartYFraction * 100f).roundToInt()
                val endPct = (settings.swipeEndYFraction * 100f).roundToInt()
                CheroActionRow(
                    title = "Swipe path",
                    subtitle = "Start ${startPct}% to End ${endPct}% - drag handles to calibrate",
                    onClick = onOpenSwipeCalibration
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            CheroSecondaryButton(
                text = "Try a Test Swipe",
                leadingIconRes = R.drawable.ic_lucide_chevrons_up,
                onClick = {
                    val ok = CheroAccessibilityService.requestManualSwipe()
                    if (!ok) onTestSwipeFailed()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun WaveFloatingSubScreen(
    settings: CheroSettings,
    listState: LazyListState,
    runtime: CheroRuntimeState,
    hasProximitySensor: Boolean,
    onOpenWaveSensorTest: () -> Unit
) {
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

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.WAVE_FLOATING.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                if (hasProximitySensor) {
                    CheroActionRow(
                        title = "Test & tune wave sensor",
                        subtitle = "${settings.waveSensorMode.label} - live test & direction setup",
                        onClick = onOpenWaveSensorTest
                    )
                    if (settings.waveSensorMode != com.chero.autoswipe.data.WaveSensorMode.CAMERA_DIRECTIONAL) {
                        CheroSwitchRow(
                            title = "Double-wave to go back",
                            subtitle = "2 quick waves swipe down to the previous video (1 wave = next)",
                            checked = settings.waveDoubleSwipeBackEnabled,
                            onCheckedChange = { v ->
                                CheroRepository.updateSettings { it.copy(waveDoubleSwipeBackEnabled = v) }
                            }
                        )
                    }
                }
                CheroSwitchRow(
                    title = "Pause while interacting",
                    subtitle = "Holds swipes while typing, reading comments, or searching",
                    checked = settings.autoPauseWhileInteracting,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(autoPauseWhileInteracting = v) }
                    }
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.WAVE_FLOATING.sections[1],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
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
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Toggle Wave hand to swipe and Show floating button anytime from Home Quick controls.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

private enum class AssistiveActionTarget(val title: String, val subtitle: String) {
    VOLUME_UP(
        title = "Volume Up button",
        subtitle = "Action when pressing Volume Up inside your video apps"
    ),
    VOLUME_DOWN(
        title = "Volume Down button",
        subtitle = "Action when pressing Volume Down inside your video apps"
    ),
    LONG_PRESS(
        title = "Single-switch hold action",
        subtitle = "Action when holding any bound switch or Volume key for 0.65s"
    ),
    HEAD_TURN_RIGHT(
        title = "Turn head right",
        subtitle = "Action when turning your head to the right"
    ),
    HEAD_TURN_LEFT(
        title = "Turn head left",
        subtitle = "Action when turning your head to the left"
    ),
    HEAD_NOD_DOWN(
        title = "Nod head down",
        subtitle = "Action when nodding your chin downward"
    ),
    HEAD_TILT_UP(
        title = "Tilt head up",
        subtitle = "Action when tilting your chin upward"
    ),
    HAND_PALM_OPEN(
        title = "Palm open",
        subtitle = "Action when holding an open palm toward the camera"
    ),
    HAND_PEACE_SIGN(
        title = "Peace sign",
        subtitle = "Action when showing a 2-finger peace sign"
    ),
    HAND_THREE_FINGER(
        title = "3-finger sign",
        subtitle = "Action when holding up 3 fingers"
    ),
    HAND_CLOSED_PALM(
        title = "Closed palm (fist)",
        subtitle = "Action when holding a closed fist toward the camera"
    ),
    HAND_THUMB_UP(
        title = "Thumb up",
        subtitle = "Action when showing a thumbs-up gesture toward the camera"
    ),
    HAND_THUMB_DOWN(
        title = "Thumb down",
        subtitle = "Action when showing a thumbs-down gesture toward the camera"
    ),
    HAND_PINCH_OUT(
        title = "Pinch-out",
        subtitle = "Action when spreading thumb and index finger wide from pinched"
    ),
    HAND_PINCH_IN(
        title = "Pinch-in",
        subtitle = "Action when pinching thumb and index finger together"
    )
}

@Composable
private fun AssistiveControlsSubScreen(
    settings: CheroSettings,
    listState: LazyListState,
    runtime: CheroRuntimeState,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val hasFrontCamera = remember { HeadMotionTracker.hasFrontCamera(context) }
    val isBudgetMemoryDevice = remember { DeviceMemoryProfile.forContext(context) == DeviceMemoryProfile.BUDGET_4GB }
    var hasCameraPermission by remember { mutableStateOf(HeadMotionTracker.hasCameraPermission(context)) }
    val customHandPoses by CheroRepository.customHandPoses.collectAsState()
    var showBindingSheet by remember { mutableStateOf(false) }
    var showHeadMotionTest by remember { mutableStateOf(false) }
    var showHandGestureCalibration by remember { mutableStateOf(false) }
    var pendingCameraFeature by remember { mutableStateOf<String?>(null) }
    var activePickerTarget by remember { mutableStateOf<AssistiveActionTarget?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val ok = granted || HeadMotionTracker.hasCameraPermission(context)
        hasCameraPermission = ok
        val pending = pendingCameraFeature
        pendingCameraFeature = null
        if (ok) {
            if (pending == "hand") {
                CheroRepository.updateSettings {
                    it.copy(handGestureEnabled = true, headMotionEnabled = false)
                }
                onShowMessage("Hand-gesture control enabled")
            } else {
                CheroRepository.updateSettings {
                    it.copy(headMotionEnabled = true, handGestureEnabled = false)
                }
                onShowMessage("Head-motion control enabled")
            }
        } else {
            onShowMessage("Camera permission is needed for camera gesture control")
        }
    }

    if (showBindingSheet) {
        HardwareKeyBindingSheet(
            settings = settings,
            onDismiss = { showBindingSheet = false },
            onShowMessage = onShowMessage
        )
    }

    if (showHeadMotionTest) {
        HeadMotionTestSheet(
            settings = settings,
            onDismiss = {
                showHeadMotionTest = false
                hasCameraPermission = HeadMotionTracker.hasCameraPermission(context)
            }
        )
    }

    if (showHandGestureCalibration) {
        HandGestureCalibrationSheet(
            settings = settings,
            onDismiss = {
                showHandGestureCalibration = false
                hasCameraPermission = HandGestureTracker.hasCameraPermission(context)
            },
            onShowMessage = onShowMessage
        )
    }

    activePickerTarget?.let { target ->
        val selected = when (target) {
            AssistiveActionTarget.VOLUME_UP -> settings.volumeUpAction
            AssistiveActionTarget.VOLUME_DOWN -> settings.volumeDownAction
            AssistiveActionTarget.LONG_PRESS -> settings.switchLongPressAction
            AssistiveActionTarget.HEAD_TURN_RIGHT -> settings.headTurnRightAction
            AssistiveActionTarget.HEAD_TURN_LEFT -> settings.headTurnLeftAction
            AssistiveActionTarget.HEAD_NOD_DOWN -> settings.headNodDownAction
            AssistiveActionTarget.HEAD_TILT_UP -> settings.headTiltUpAction
            AssistiveActionTarget.HAND_PALM_OPEN -> settings.handPalmOpenAction
            AssistiveActionTarget.HAND_PEACE_SIGN -> settings.handPeaceSignAction
            AssistiveActionTarget.HAND_THREE_FINGER -> settings.handThreeFingerAction
            AssistiveActionTarget.HAND_CLOSED_PALM -> settings.handClosedPalmAction
            AssistiveActionTarget.HAND_THUMB_UP -> settings.handThumbUpAction
            AssistiveActionTarget.HAND_THUMB_DOWN -> settings.handThumbDownAction
            AssistiveActionTarget.HAND_PINCH_OUT -> settings.handPinchOutAction
            AssistiveActionTarget.HAND_PINCH_IN -> settings.handPinchInAction
        }
        SwitchActionPickerSheet(
            title = target.title,
            subtitle = target.subtitle,
            selectedAction = selected,
            onSelect = { chosen ->
                CheroRepository.updateSettings { current ->
                    when (target) {
                        AssistiveActionTarget.VOLUME_UP -> current.copy(volumeUpAction = chosen)
                        AssistiveActionTarget.VOLUME_DOWN -> current.copy(volumeDownAction = chosen)
                        AssistiveActionTarget.LONG_PRESS -> current.copy(switchLongPressAction = chosen)
                        AssistiveActionTarget.HEAD_TURN_RIGHT -> current.copy(headTurnRightAction = chosen)
                        AssistiveActionTarget.HEAD_TURN_LEFT -> current.copy(headTurnLeftAction = chosen)
                        AssistiveActionTarget.HEAD_NOD_DOWN -> current.copy(headNodDownAction = chosen)
                        AssistiveActionTarget.HEAD_TILT_UP -> current.copy(headTiltUpAction = chosen)
                        AssistiveActionTarget.HAND_PALM_OPEN -> current.copy(handPalmOpenAction = chosen)
                        AssistiveActionTarget.HAND_PEACE_SIGN -> current.copy(handPeaceSignAction = chosen)
                        AssistiveActionTarget.HAND_THREE_FINGER -> current.copy(handThreeFingerAction = chosen)
                        AssistiveActionTarget.HAND_CLOSED_PALM -> current.copy(handClosedPalmAction = chosen)
                        AssistiveActionTarget.HAND_THUMB_UP -> current.copy(handThumbUpAction = chosen)
                        AssistiveActionTarget.HAND_THUMB_DOWN -> current.copy(handThumbDownAction = chosen)
                        AssistiveActionTarget.HAND_PINCH_OUT -> current.copy(handPinchOutAction = chosen)
                        AssistiveActionTarget.HAND_PINCH_IN -> current.copy(handPinchInAction = chosen)
                    }
                }
            },
            onDismiss = { activePickerTarget = null }
        )
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.ASSISTIVE_CONTROLS.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                CheroSwitchRow(
                    title = "Hardware key & switch control",
                    subtitle = "Control videos with Volume keys, Bluetooth remotes, headset buttons, or USB/Bluetooth adaptive switches",
                    checked = settings.hardwareKeysEnabled,
                    onCheckedChange = { enabled ->
                        CheroRepository.updateSettings { it.copy(hardwareKeysEnabled = enabled) }
                    }
                )
            }
            if (settings.hardwareKeysEnabled && !runtime.serviceConnected) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Turn on Auto-Swipe on the Home tab so Chero can receive switch presses inside your video apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ASSISTIVE_CONTROLS.sections[1],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                CheroSwitchRow(
                    title = "Use Volume buttons for video control",
                    subtitle = if (settings.volumeKeysControlEnabled) {
                        "Volume Up and Down control videos while watching selected apps"
                    } else {
                        "Off keeps Volume buttons for normal device volume"
                    },
                    checked = settings.volumeKeysControlEnabled,
                    enabled = settings.hardwareKeysEnabled,
                    onCheckedChange = { enabled ->
                        CheroRepository.updateSettings { it.copy(volumeKeysControlEnabled = enabled) }
                    }
                )
                if (settings.hardwareKeysEnabled && settings.volumeKeysControlEnabled) {
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Volume Up",
                        subtitle = settings.volumeUpAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.VOLUME_UP }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Volume Down",
                        subtitle = settings.volumeDownAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.VOLUME_DOWN }
                    )
                }
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ASSISTIVE_CONTROLS.sections[2],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                CheroSwitchRow(
                    title = "Bluetooth remotes & USB switches",
                    subtitle = "Space, Enter, D-Pad, Page Up/Down, Headset button, and custom keys",
                    checked = settings.externalSwitchesEnabled,
                    enabled = settings.hardwareKeysEnabled,
                    onCheckedChange = { enabled ->
                        CheroRepository.updateSettings { it.copy(externalSwitchesEnabled = enabled) }
                    }
                )
                if (settings.hardwareKeysEnabled) {
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Single-switch hold action",
                        subtitle = if (settings.switchLongPressAction == SwitchAction.NONE) {
                            "Off - keys fire immediately on press"
                        } else {
                            "Hold any bound key for 0.65s: ${settings.switchLongPressAction.label}"
                        },
                        onClick = { activePickerTarget = AssistiveActionTarget.LONG_PRESS }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroPresetOptionRow(
                        title = "Key repeat guard",
                        subtitle = "Ignores rapid double-presses from switch bounce or hand tremor",
                        valueText = String.format(Locale.US, "%.2fs", settings.switchDebounceMs / 1000f),
                        options = SwitchDebouncePresets,
                        selectedValue = settings.switchDebounceMs,
                        onSelect = { ms ->
                            CheroRepository.updateSettings { it.copy(switchDebounceMs = ms) }
                        }
                    )
                    if (settings.externalSwitchesEnabled) {
                        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                        CheroActionRow(
                            title = "Test & edit switch keys",
                            subtitle = "${settings.switchBindings.size} keys bound - press any remote or switch to assign",
                            onClick = { showBindingSheet = true }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Keys only trigger inside your selected video apps and automatically pass through while typing. Back, Home, and Power are never intercepted.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ASSISTIVE_CONTROLS.sections[3],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                CheroSwitchRow(
                    title = "Control videos with hand gestures",
                    subtitle = when {
                        !hasFrontCamera -> "No front camera detected on this phone"
                        !hasCameraPermission -> "Palm, Peace, 3-Finger, Fist, Pinch-In/Out + custom poses (100% offline, needs Camera)"
                        else -> "Palm, Peace, 3-Finger, Closed Palm, Pinch-In/Out + custom poses (100% offline)"
                    },
                    checked = settings.handGestureEnabled && hasFrontCamera,
                    enabled = hasFrontCamera,
                    onCheckedChange = { enabled ->
                        if (enabled && !HandGestureTracker.hasCameraPermission(context)) {
                            pendingCameraFeature = "hand"
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            val wasHeadOn = settings.headMotionEnabled
                            CheroRepository.updateSettings {
                                it.copy(
                                    handGestureEnabled = enabled,
                                    headMotionEnabled = if (enabled) false else it.headMotionEnabled
                                )
                            }
                            if (enabled && wasHeadOn) {
                                onShowMessage("Switched front camera from Head-motion to Hand-gesture control")
                            }
                        }
                    }
                )
                if (hasFrontCamera && settings.handGestureEnabled) {
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroSwitchRow(
                        title = "On-demand camera wake (Recommended)",
                        subtitle = if (settings.handGestureOnDemandWake) {
                            "Camera stays off while watching (zero lag). Pass hand near top bezel or tap Gestures (8s) on the floating button to wake."
                        } else {
                            "Off: the front camera stays on the whole time you watch. Best for phones with 6 GB+ RAM."
                        },
                        checked = settings.handGestureOnDemandWake,
                        onCheckedChange = { onDemand ->
                            CheroRepository.updateSettings { it.copy(handGestureOnDemandWake = onDemand) }
                        }
                    )
                    if (!settings.handGestureOnDemandWake && isBudgetMemoryDevice) {
                        Text(
                            text = "4 GB RAM detected: continuous camera AI can trigger Android/MIUI memory cleanup and phone lag. On-demand wake is recommended.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.cheroSemanticColors.off,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Hold & response speed",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = settings.handGestureSensitivity.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    val handSensitivities = HandGestureSensitivity.entries
                    CheroSegmentedControl(
                        options = handSensitivities.map { it.label },
                        selectedIndex = handSensitivities.indexOf(settings.handGestureSensitivity).coerceAtLeast(0),
                        onSelect = { idx ->
                            val chosen = handSensitivities.getOrElse(idx) { HandGestureSensitivity.BALANCED }
                            CheroRepository.updateSettings { it.copy(handGestureSensitivity = chosen) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Volume gesture mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (settings.handVolumeHoldContinuous) {
                            "Default: hold your Volume Up or Down gesture to slide volume slowly; lower your hand when you reach the level you want."
                        } else {
                            "Adjusts 1 volume step each time you raise your Volume Up or Down gesture."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CheroSegmentedControl(
                        options = listOf("1 step per raise", "Hold to slide"),
                        selectedIndex = if (settings.handVolumeHoldContinuous) 1 else 0,
                        onSelect = { idx ->
                            CheroRepository.updateSettings {
                                it.copy(handVolumeHoldContinuous = (idx == 1))
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Camera preview & custom gestures",
                        subtitle = if (customHandPoses.isEmpty()) {
                            "Live skeleton preview - show gestures to customize or record custom poses"
                        } else {
                            "Live skeleton preview - ${customHandPoses.size} custom pose${if (customHandPoses.size == 1) "" else "s"} saved"
                        },
                        onClick = { showHandGestureCalibration = true }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Palm open",
                        subtitle = settings.handPalmOpenAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_PALM_OPEN }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Peace sign",
                        subtitle = settings.handPeaceSignAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_PEACE_SIGN }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "3-finger sign",
                        subtitle = settings.handThreeFingerAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_THREE_FINGER }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Closed palm",
                        subtitle = settings.handClosedPalmAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_CLOSED_PALM }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Thumb up",
                        subtitle = settings.handThumbUpAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_THUMB_UP }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Thumb down",
                        subtitle = settings.handThumbDownAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_THUMB_DOWN }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Pinch-out",
                        subtitle = settings.handPinchOutAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_PINCH_OUT }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Pinch-in",
                        subtitle = settings.handPinchInAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HAND_PINCH_IN }
                    )
                }
            }
            if (hasFrontCamera && settings.handGestureEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Powered offline by MediaPipe GestureRecognizer & Jetpack CameraX. Camera preview runs only in calibration; playback tracking closes the camera automatically when leaving video apps or locking the screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ASSISTIVE_CONTROLS.sections[4],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                CheroSwitchRow(
                    title = "Control videos with head movement",
                    subtitle = when {
                        !hasFrontCamera -> "No front camera detected on this phone"
                        !hasCameraPermission -> "Uses on-device ML Kit Face Detection (100% offline, needs Camera permission)"
                        else -> "Turn or nod your head hands-free inside selected video apps (100% offline)"
                    },
                    checked = settings.headMotionEnabled && hasFrontCamera,
                    enabled = hasFrontCamera,
                    onCheckedChange = { enabled ->
                        if (enabled && !HeadMotionTracker.hasCameraPermission(context)) {
                            pendingCameraFeature = "head"
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            val wasHandOn = settings.handGestureEnabled
                            CheroRepository.updateSettings {
                                it.copy(
                                    headMotionEnabled = enabled,
                                    handGestureEnabled = if (enabled) false else it.handGestureEnabled
                                )
                            }
                            if (enabled && wasHandOn) {
                                onShowMessage("Switched front camera from Hand-gesture to Head-motion control")
                            }
                        }
                    }
                )
                if (hasFrontCamera && settings.headMotionEnabled) {
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Movement sensitivity",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = settings.headMotionSensitivity.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    val sensitivities = HeadMotionSensitivity.entries
                    CheroSegmentedControl(
                        options = sensitivities.map { it.label },
                        selectedIndex = sensitivities.indexOf(settings.headMotionSensitivity).coerceAtLeast(0),
                        onSelect = { idx ->
                            val chosen = sensitivities.getOrElse(idx) { HeadMotionSensitivity.BALANCED }
                            CheroRepository.updateSettings { it.copy(headMotionSensitivity = chosen) }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Turn head right",
                        subtitle = settings.headTurnRightAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HEAD_TURN_RIGHT }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Turn head left",
                        subtitle = settings.headTurnLeftAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HEAD_TURN_LEFT }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Nod head down",
                        subtitle = settings.headNodDownAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HEAD_NOD_DOWN }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Tilt head up",
                        subtitle = settings.headTiltUpAction.label,
                        onClick = { activePickerTarget = AssistiveActionTarget.HEAD_TILT_UP }
                    )
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    CheroActionRow(
                        title = "Test & calibrate head motion",
                        subtitle = "Live angle readout, hold meter, and neutral posture recenter",
                        onClick = { showHeadMotionTest = true }
                    )
                }
            }
            if (hasFrontCamera && settings.headMotionEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                val cameraNote = buildString {
                    append("Auto-calibrates to your sitting or reclining posture and closes the camera whenever you leave your video apps or lock the screen.")
                    if (settings.proximityWaveEnabled && settings.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL) {
                        append(" Front-camera wave automatically switches to proximity/light sensors while Head-Motion is on.")
                    }
                }
                Text(
                    text = cameraNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ASSISTIVE_CONTROLS.sections[5],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                CheroSwitchRow(
                    title = "Assistive large touch dock",
                    subtitle = "Shows large 56dp single-tap Next, Back, Play/Pause, and Pause buttons that never fade out",
                    checked = settings.assistiveTouchDockEnabled,
                    onCheckedChange = { enabled ->
                        CheroRepository.updateSettings { current ->
                            current.copy(
                                assistiveTouchDockEnabled = enabled,
                                showFloatingPill = if (enabled) true else current.showFloatingPill
                            )
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                CheroSwitchRow(
                    title = "Lock floating button position",
                    subtitle = "Prevents shaky touches from accidentally dragging the floating pill or dock",
                    checked = settings.lockOverlayPosition,
                    onCheckedChange = { locked ->
                        CheroRepository.updateSettings { it.copy(lockOverlayPosition = locked) }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                CheroSwitchRow(
                    title = "Tremor-safe wave filtering",
                    subtitle = "Requires steadier hand waves (120ms+ cover) and longer cooldown to filter out hand tremors",
                    checked = settings.tremorSafeWaveEnabled,
                    onCheckedChange = { enabled ->
                        CheroRepository.updateSettings { it.copy(tremorSafeWaveEnabled = enabled) }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                CheroPresetOptionRow(
                    title = "Tap repeat guard",
                    subtitle = "Ignores accidental rapid double-taps on floating controls",
                    valueText = if (settings.tremorTouchDebounceMs <= 0L) {
                        "Off"
                    } else {
                        String.format(Locale.US, "%.2fs", settings.tremorTouchDebounceMs / 1000f)
                    },
                    options = TremorTouchDebouncePresets,
                    selectedValue = settings.tremorTouchDebounceMs,
                    onSelect = { ms ->
                        CheroRepository.updateSettings { it.copy(tremorTouchDebounceMs = ms) }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                CheroPresetOptionRow(
                    title = "Touch hold-to-confirm",
                    subtitle = "Ignores brief accidental brushes until a floating button is held steadily",
                    valueText = if (settings.tremorTouchHoldMs <= 0L) {
                        "Off"
                    } else {
                        String.format(Locale.US, "%.2fs", settings.tremorTouchHoldMs / 1000f)
                    },
                    options = TremorTouchHoldPresets,
                    selectedValue = settings.tremorTouchHoldMs,
                    onSelect = { ms ->
                        CheroRepository.updateSettings { it.copy(tremorTouchHoldMs = ms) }
                    }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "When Touch hold-to-confirm is on, a gentle cue confirms when your hold is accepted. Position the dock first, then turn on Lock floating button position.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun AudioFeedbackSubScreen(settings: CheroSettings, listState: LazyListState) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.AUDIO_FEEDBACK.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                CheroSwitchRow(
                    title = "Play sound when skipping",
                    subtitle = "Plays a soft beep each time Chero skips an ad or advances an episode",
                    checked = settings.soundOnSwipe,
                    onCheckedChange = { v ->
                        CheroRepository.updateSettings { it.copy(soundOnSwipe = v) }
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
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Temporary video ad muting can be toggled anytime from Home Quick controls.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun SystemSetupSubScreen(
    context: Context,
    settings: CheroSettings,
    listState: LazyListState,
    isIgnoringBatteryOpt: Boolean,
    onShowMessage: (String) -> Unit
) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.SYSTEM_SETUP.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                CheroSwitchRow(
                    title = "Work in other apps too",
                    subtitle = "Turn on if you watch dramas outside your selected apps or want to test",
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
                    onClick = {
                        if (!openBatteryOptimizationSettings(context)) {
                            onShowMessage("Could not open Battery Settings")
                        }
                    }
                )
                CheroActionRow(
                    title = "Add to Quick Settings",
                    subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        "Pause or resume Chero from the notification shade"
                    } else {
                        "Swipe down twice, tap the edit (pencil) button, and drag Chero into your tiles"
                    },
                    onClick = { requestAddQuickSettingsTile(context, onShowMessage) }
                )
            }
        }
    }
}

@Composable
private fun AboutLegalSubScreen(
    listState: LazyListState,
    onContactDeveloper: () -> Unit,
    onOpenLegalDoc: (LegalDocumentType) -> Unit,
    onReplayTour: () -> Unit,
    onRequestReset: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CheroSectionHeader(
                title = SettingsCategory.ABOUT_LEGAL.sections[0],
                topSpacing = 4.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Developed by",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = LegalContent.DEVELOPER_NAME,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                CheroActionRow(
                    title = "Contact the developer",
                    subtitle = LegalContent.DEVELOPER_EMAIL,
                    onClick = onContactDeveloper
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ABOUT_LEGAL.sections[1],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
            CheroTonalGroup {
                LegalDocumentRow(
                    title = LegalDocumentType.TERMS.title,
                    subtitle = "App usage rules, Accessibility disclosure, and third-party terms",
                    onClick = { onOpenLegalDoc(LegalDocumentType.TERMS) }
                )
                LegalDocumentRow(
                    title = LegalDocumentType.PRIVACY.title,
                    subtitle = "On-device processing, what is stored, and your data controls",
                    onClick = { onOpenLegalDoc(LegalDocumentType.PRIVACY) }
                )
            }
        }

        item {
            CheroSectionHeader(
                title = SettingsCategory.ABOUT_LEGAL.sections[2],
                topSpacing = 24.dp,
                bottomSpacing = 10.dp
            )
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
                onClick = onRequestReset,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun requestAddQuickSettingsTile(
    context: Context,
    onMessage: (String) -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        onMessage("Swipe down twice, tap the edit button, and drag Chero into your tiles")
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
                else -> "Could not add the tile. Add Chero from the Quick Settings edit menu."
            }
            message?.let(onMessage)
        }
    } catch (_: Throwable) {
        onMessage("Could not add the tile. Add Chero from the Quick Settings edit menu.")
    }
}

/**
 * Opens the user's email app addressed to the developer. If no email app is installed, copies
 * the address to the clipboard instead and returns false so the caller can say so.
 */
private fun openDeveloperEmail(context: Context): Boolean {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(LegalContent.DEVELOPER_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, "Chero ${BuildConfig.VERSION_NAME} feedback")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(intent)
        true
    } catch (_: Throwable) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Chero developer email", LegalContent.DEVELOPER_EMAIL))
        } catch (_: Throwable) {
        }
        false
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

private fun openBatteryOptimizationSettings(context: Context): Boolean {
    val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(batteryIntent)
        return true
    } catch (_: Throwable) {
    }

    return try {
        val appInfoIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(appInfoIntent)
        true
    } catch (_: Throwable) {
        false
    }
}
