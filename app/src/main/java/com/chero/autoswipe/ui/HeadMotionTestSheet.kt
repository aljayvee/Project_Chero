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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.HeadGesture
import com.chero.autoswipe.data.HeadMotionSensitivity
import com.chero.autoswipe.data.SwitchAction
import com.chero.autoswipe.service.HeadMotionStatus
import com.chero.autoswipe.service.HeadMotionTracker
import com.chero.autoswipe.service.SwipeGestureExecutor
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadMotionTestSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var hasCameraPermission by remember {
        mutableStateOf(HeadMotionTracker.hasCameraPermission(context))
    }
    var status by remember {
        mutableStateOf(
            HeadMotionStatus(
                hasPermission = hasCameraPermission,
                detail = if (hasCameraPermission) "Starting front camera..." else "Camera permission required"
            )
        )
    }
    var triggerCount by remember { mutableIntStateOf(0) }
    var lastTriggeredText by remember { mutableStateOf("None yet") }

    val tracker = remember(context) {
        HeadMotionTracker(
            context = context,
            onGestureDetected = { gesture ->
                triggerCount++
                val current = CheroRepository.settings.value
                val mappedAction = when (gesture) {
                    HeadGesture.TURN_RIGHT -> current.headTurnRightAction
                    HeadGesture.TURN_LEFT -> current.headTurnLeftAction
                    HeadGesture.NOD_DOWN -> current.headNodDownAction
                    HeadGesture.TILT_UP -> current.headTiltUpAction
                }
                lastTriggeredText = "${gesture.label} -> ${mappedAction.shortLabel}"
                SwipeGestureExecutor.triggerHoldReadyCue(context, current)
            },
            onStatusChanged = { next ->
                status = next
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted || HeadMotionTracker.hasCameraPermission(context)
        if (hasCameraPermission) {
            tracker.start(
                sensitivity = settings.headMotionSensitivity,
                enabledGestures = HeadGesture.entries.toSet()
            )
        }
    }

    LaunchedEffect(settings.headMotionSensitivity) {
        tracker.updateConfig(
            sensitivity = settings.headMotionSensitivity,
            enabledGestures = HeadGesture.entries.toSet()
        )
    }

    DisposableEffect(lifecycleOwner, hasCameraPermission) {
        if (hasCameraPermission) {
            tracker.start(
                sensitivity = settings.headMotionSensitivity,
                enabledGestures = HeadGesture.entries.toSet()
            )
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val granted = HeadMotionTracker.hasCameraPermission(context)
                    hasCameraPermission = granted
                    if (granted) {
                        tracker.start(
                            sensitivity = CheroRepository.settings.value.headMotionSensitivity,
                            enabledGestures = HeadGesture.entries.toSet()
                        )
                    }
                }
                Lifecycle.Event.ON_PAUSE -> tracker.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tracker.stop()
        }
    }

    val statusDotColor = when {
        !hasCameraPermission || status.unavailableReason != null -> semantic.off
        status.faceDetected && status.baselineReady -> semantic.active
        else -> semantic.timer
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetCornerShape,
        containerColor = scheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Test & calibrate head motion",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Sit or recline naturally, then turn or nod your head to test triggers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_x),
                        contentDescription = "Close",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!hasCameraPermission) {
                CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = "Camera permission needed",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Head-Motion Control uses the front camera on-device to measure head angle. No photos or video are ever saved or sent off your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    CheroPrimaryButton(
                        text = "Grant Camera permission",
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                // Live face tracking status card
                CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = status.detail,
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface
                        )
                    }

                    status.unavailableReason?.let { reason ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.off
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val sens = settings.headMotionSensitivity
                    val cleanYaw = if (kotlin.math.abs(status.deltaYawDeg) < 0.5f) 0f else status.deltaYawDeg
                    val cleanPitch = if (kotlin.math.abs(status.deltaPitchDeg) < 0.5f) 0f else status.deltaPitchDeg
                    val yawText = if (cleanYaw == 0f) "0 deg" else String.format(Locale.US, "%+.0f deg", cleanYaw)
                    val pitchText = if (cleanPitch == 0f) "0 deg" else String.format(Locale.US, "%+.0f deg", cleanPitch)

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Left / Right (Yaw)",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = yawText,
                                style = TabularNumberMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Trigger at +/-${sens.yawThresholdDeg.roundToInt()} deg",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Down / Up (Pitch)",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = pitchText,
                                style = TabularNumberMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Trigger at +/-${sens.pitchThresholdDeg.roundToInt()} deg",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val candidate = status.activeCandidate
                    Text(
                        text = if (candidate != null) {
                            "Hold progress: ${candidate.label}"
                        } else {
                            "Hold progress: neutral"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { status.holdProgress.coerceIn(0f, 1f) },
                        color = if (status.holdProgress >= 1f) semantic.active else scheme.primary,
                        trackColor = scheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Last detected",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = lastTriggeredText,
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface
                            )
                        }
                        Text(
                            text = "$triggerCount hits",
                            style = TabularNumberMedium,
                            color = scheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                CheroSecondaryButton(
                    text = "Recenter neutral pose",
                    leadingIconRes = R.drawable.ic_lucide_rotate_ccw,
                    onClick = { tracker.recenter() },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Movement sensitivity",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            val sensitivities = HeadMotionSensitivity.entries
            CheroSegmentedControl(
                options = sensitivities.map { it.label },
                selectedIndex = sensitivities.indexOf(settings.headMotionSensitivity).coerceAtLeast(0),
                onSelect = { idx ->
                    val chosen = sensitivities.getOrElse(idx) { HeadMotionSensitivity.BALANCED }
                    CheroRepository.updateSettings { it.copy(headMotionSensitivity = chosen) }
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = settings.headMotionSensitivity.summary,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Processed 100% on-device via ML Kit Face Detection. No images or video are saved, previewed, or uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            CheroPrimaryButton(
                text = "Done",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
