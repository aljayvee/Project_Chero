package com.chero.autoswipe.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.WaveSensorMode
import com.chero.autoswipe.engine.WaveAction
import com.chero.autoswipe.engine.WaveRejectionReason
import com.chero.autoswipe.service.ProximityWaveController
import com.chero.autoswipe.service.SwipeGestureExecutor
import com.chero.autoswipe.service.WaveInputSource
import com.chero.autoswipe.service.WaveSensorTelemetry
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaveSensorTestSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var cameraPermissionGranted by remember {
        mutableStateOf(ProximityWaveController.hasCameraPermission(context))
    }

    var telemetry by remember {
        mutableStateOf(
            WaveSensorTelemetry(
                mode = settings.waveSensorMode,
                doubleWaveEnabled = settings.waveDoubleSwipeBackEnabled,
                hasProximitySensor = ProximityWaveController.hasProximitySensor(context),
                hasLightSensor = ProximityWaveController.hasLightSensor(context),
                hasFrontCamera = ProximityWaveController.hasFrontCamera(context),
                hasCameraPermission = cameraPermissionGranted
            )
        )
    }
    var lastEventHeadline by remember { mutableStateOf("Waiting for a wave") }
    var lastEventDetail by remember {
        mutableStateOf(
            if (settings.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL) {
                "Wave your hand UP for next video, or DOWN for previous video."
            } else if (settings.waveDoubleSwipeBackEnabled) {
                "Wave once for next, twice quickly for previous, or hold 1.2s to pause."
            } else {
                "Wave quickly over the top bezel for next, or hold 1.2s and lift to pause."
            }
        )
    }
    var detectedUpWaves by remember { mutableIntStateOf(0) }
    var detectedDownWaves by remember { mutableIntStateOf(0) }
    var detectedHolds by remember { mutableIntStateOf(0) }
    var holdCueActive by remember { mutableStateOf(false) }

    val controller = remember(context) {
        ProximityWaveController(
            context = context,
            onWaveSwipe = {
                holdCueActive = false
                detectedUpWaves += 1
                lastEventHeadline = "Wave Up -> Next video"
                lastEventDetail = if (CheroRepository.settings.value.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL) {
                    "Upward hand motion recognized by front camera."
                } else {
                    "Single wave recognized. Would swipe up to the next video."
                }
            },
            onWaveSwipeDown = {
                holdCueActive = false
                detectedDownWaves += 1
                lastEventHeadline = "Wave Down -> Previous video"
                lastEventDetail = if (CheroRepository.settings.value.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL) {
                    "Downward hand motion recognized by front camera."
                } else {
                    "Double wave recognized. Would swipe down to the previous video."
                }
            },
            onHoldReady = {
                holdCueActive = true
                lastEventHeadline = "Hold ready - lift your hand"
                lastEventDetail = "Release before 3.0s to toggle pause or resume."
                SwipeGestureExecutor.triggerHoldReadyCue(context, CheroRepository.settings.value)
            },
            onHoldTogglePause = {
                holdCueActive = false
                detectedHolds += 1
                lastEventHeadline = "Hold pause/resume detected"
                lastEventDetail = "Would pause or resume Chero inside a target app."
            },
            onHoldCancelled = {
                holdCueActive = false
                lastEventHeadline = "Cover ignored (> 3.0s)"
                lastEventDetail = "Protected against pocket or face-down triggers."
            },
            onTelemetry = { snapshot ->
                telemetry = snapshot
                if (snapshot.lastAction == WaveAction.NONE && snapshot.lastRejectionReason != null) {
                    when (snapshot.lastRejectionReason) {
                        WaveRejectionReason.TOO_FAST -> {
                            val minMs = if (CheroRepository.settings.value.tremorSafeWaveEnabled) 120 else 30
                            lastEventHeadline = "Too brief (${snapshot.lastHoldDurationMs ?: 0} ms)"
                            lastEventDetail = "Waves under $minMs ms are ignored as sensor noise or hand tremor."
                        }
                        WaveRejectionReason.HELD_TOO_LONG -> {
                            holdCueActive = false
                            lastEventHeadline = "Cover ignored (> 3.0s)"
                            lastEventDetail = "Protected against pocket or face-down triggers."
                        }
                        WaveRejectionReason.COOLDOWN -> {
                            lastEventHeadline = "Cooldown active"
                            lastEventDetail = "Wait briefly between wave actions."
                        }
                    }
                }
            }
        )
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraPermissionGranted = granted
        if (granted) {
            val latest = CheroRepository.settings.value
            controller.setActive(
                true,
                latest.waveSensorMode,
                latest.waveDoubleSwipeBackEnabled,
                latest.tremorSafeWaveEnabled
            )
        }
    }

    LaunchedEffect(
        controller,
        settings.waveSensorMode,
        settings.waveDoubleSwipeBackEnabled,
        settings.tremorSafeWaveEnabled,
        cameraPermissionGranted
    ) {
        controller.setActive(
            true,
            settings.waveSensorMode,
            settings.waveDoubleSwipeBackEnabled,
            settings.tremorSafeWaveEnabled
        )
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    cameraPermissionGranted = ProximityWaveController.hasCameraPermission(context)
                    val latest = CheroRepository.settings.value
                    controller.setActive(
                        true,
                        latest.waveSensorMode,
                        latest.waveDoubleSwipeBackEnabled,
                        latest.tremorSafeWaveEnabled
                    )
                }
                Lifecycle.Event.ON_PAUSE -> controller.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.stop()
        }
    }

    val modes = WaveSensorMode.entries
    val selectedModeIndex = modes.indexOf(settings.waveSensorMode).coerceAtLeast(0)
    val isCameraMode = settings.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL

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
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Test wave sensor",
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Check live wave up, wave down, and hold detection.",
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
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live gesture result banner
                val indicatorColor = when {
                    holdCueActive -> semantic.timer
                    telemetry.proximityNear || telemetry.lightShadowActive || telemetry.cameraActive -> semantic.active
                    detectedUpWaves > 0 || detectedDownWaves > 0 || detectedHolds > 0 -> semantic.active
                    else -> scheme.onSurfaceVariant
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContainerCornerShape)
                        .background(scheme.surfaceContainerLow)
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(indicatorColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = lastEventHeadline,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = lastEventDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    if (detectedUpWaves > 0 || detectedDownWaves > 0 || detectedHolds > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "Up: $detectedUpWaves",
                                style = TabularNumberMedium,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Down: $detectedDownWaves",
                                style = TabularNumberMedium,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Holds: $detectedHolds",
                                style = TabularNumberMedium,
                                color = scheme.onSurface
                            )
                        }
                    }
                }

                // Inline Camera Permission prompt when Camera mode is picked without permission
                if (isCameraMode && !cameraPermissionGranted) {
                    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            text = "Camera permission needed",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Front camera mode reads tiny low-res frames 100% on-device to recognize physical Wave Up and Wave Down. Nothing is recorded or saved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        CheroPrimaryButton(
                            text = "Grant Camera Permission",
                            onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Live hardware readouts
                val liveDist = telemetry.proximityDistanceCm
                val liveLux = telemetry.lightLux
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContainerCornerShape)
                        .background(scheme.surfaceContainerLow)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isCameraMode) {
                        SensorReadoutRow(
                            label = "Front camera motion",
                            detail = telemetry.cameraUnavailableReason
                                ?: if (!telemetry.hasFrontCamera) {
                                    "Front camera not available on this phone"
                                } else {
                                    telemetry.cameraDetail
                                },
                            value = when {
                                !telemetry.hasFrontCamera -> "None"
                                !cameraPermissionGranted -> "Permission"
                                !telemetry.cameraActive -> "Standby"
                                else -> "${(telemetry.cameraMotionCoverage * 100f).roundToInt()}% move"
                            },
                            isActive = telemetry.cameraActive && telemetry.cameraMotionCoverage >= 0.05f
                        )
                    } else {
                        SensorReadoutRow(
                            label = "Proximity sensor",
                            detail = if (telemetry.hasProximitySensor) {
                                telemetry.proximitySensorName.ifBlank { "Available" }
                            } else {
                                "Not available on this phone"
                            },
                            value = when {
                                !telemetry.hasProximitySensor -> "None"
                                settings.waveSensorMode == WaveSensorMode.LIGHT_ONLY -> "Off"
                                liveDist == null -> "Waiting"
                                else -> {
                                    val stateText = if (telemetry.proximityNear) "Near" else "Far"
                                    val dist = String.format(Locale.US, "%.1f", liveDist)
                                    val max = String.format(Locale.US, "%.1f", telemetry.proximityMaxRangeCm)
                                    "$stateText ($dist / $max cm)"
                                }
                            },
                            isActive = telemetry.proximityNear
                        )

                        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

                        SensorReadoutRow(
                            label = "Ambient light shadow",
                            detail = when {
                                !telemetry.hasLightSensor -> "Not available on this phone"
                                settings.waveSensorMode == WaveSensorMode.PROXIMITY_ONLY -> "Disabled in Proximity-only mode"
                                liveLux != null && telemetry.lightBaselineLux < 20f -> "Room is too dim for shadow detection (using proximity)"
                                else -> "Backup for phones with virtual or call-only proximity"
                            },
                            value = when {
                                !telemetry.hasLightSensor -> "None"
                                settings.waveSensorMode == WaveSensorMode.PROXIMITY_ONLY -> "Off"
                                liveLux == null -> "Waiting"
                                else -> {
                                    val stateText = if (telemetry.lightShadowActive) "Shadow" else "Clear"
                                    "$stateText (${liveLux.roundToInt()} lux)"
                                }
                            },
                            isActive = telemetry.lightShadowActive
                        )
                    }
                }

                if (!isCameraMode &&
                    !telemetry.proximityEverTriggered &&
                    telemetry.lastTriggeredSource == WaveInputSource.LIGHT &&
                    (detectedUpWaves > 0 || detectedDownWaves > 0 || detectedHolds > 0)
                ) {
                    Text(
                        text = "Proximity did not respond on this phone. Ambient light shadow assist handled the wave automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }

                // Sensor mode selector (4 modes: Auto, Proximity, Light, Camera)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Wave sensor mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    CheroSegmentedControl(
                        options = modes.map { it.shortLabel },
                        selectedIndex = selectedModeIndex,
                        onSelect = { idx ->
                            val picked = modes[idx]
                            CheroRepository.updateSettings { it.copy(waveSensorMode = picked) }
                        }
                    )
                    Text(
                        text = when (settings.waveSensorMode) {
                            WaveSensorMode.AUTO -> "Uses proximity first and falls back to light shadow. Works in the dark with zero camera use."
                            WaveSensorMode.PROXIMITY_ONLY -> "Uses only the proximity sensor. Works in dark rooms on phones with a hardware IR sensor."
                            WaveSensorMode.LIGHT_ONLY -> "Uses only ambient light shadows. Works well in lit rooms if your proximity sensor is unreliable."
                            WaveSensorMode.CAMERA_DIRECTIONAL -> "Tracks true Wave Up (next) and Wave Down (previous) on-device via the front camera. Needs room light and Camera permission."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }

                // Double-wave swipe-down option for scalar sensors
                if (!isCameraMode) {
                    CheroTonalGroup {
                        CheroSwitchRow(
                            title = "Double-wave to go back",
                            subtitle = "1 wave = next video · 2 quick waves = previous video. Turn off for instant 0ms single-wave.",
                            checked = settings.waveDoubleSwipeBackEnabled,
                            onCheckedChange = { v ->
                                CheroRepository.updateSettings { it.copy(waveDoubleSwipeBackEnabled = v) }
                            }
                        )
                    }
                }

                CheroPrimaryButton(
                    text = "Done",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SensorReadoutRow(
    label: String,
    detail: String,
    value: String,
    isActive: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isActive) semantic.active else scheme.outlineVariant)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = TabularNumberMedium,
                color = if (isActive) scheme.onSurface else scheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
