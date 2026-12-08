package com.chero.autoswipe.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.CustomHandPose
import com.chero.autoswipe.data.HandGesture
import com.chero.autoswipe.data.HandGestureSensitivity
import com.chero.autoswipe.data.SwitchAction
import com.chero.autoswipe.engine.HandGestureDetector
import com.chero.autoswipe.engine.HandGestureTrigger
import com.chero.autoswipe.engine.HandLandmarkPoint
import com.chero.autoswipe.service.CapturedCustomPose
import com.chero.autoswipe.service.CustomPoseCaptureResult
import com.chero.autoswipe.service.DeviceMemoryProfile
import com.chero.autoswipe.service.HandGestureStatus
import com.chero.autoswipe.service.HandGestureTracker
import com.chero.autoswipe.service.SwipeGestureExecutor
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import kotlinx.coroutines.delay
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HandGestureCalibrationSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val customPoses by CheroRepository.customHandPoses.collectAsState()

    var hasCameraPermission by remember {
        mutableStateOf(HandGestureTracker.hasCameraPermission(context))
    }
    var status by remember {
        mutableStateOf(
            HandGestureStatus(
                hasPermission = hasCameraPermission,
                detail = if (hasCameraPermission) "Starting hand-gesture camera..." else "Camera permission required"
            )
        )
    }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var triggerCount by remember { mutableIntStateOf(0) }
    var lockedTrigger by remember { mutableStateOf<HandGestureTrigger?>(null) }

    // Custom pose recording state
    var isCapturingCustomPose by remember { mutableStateOf(false) }
    var captureCountdownRemainingMs by remember { mutableIntStateOf(0) }
    var pendingCapturedPose by remember { mutableStateOf<CapturedCustomPose?>(null) }
    var customPoseName by remember { mutableStateOf("") }
    var customPoseAction by remember { mutableStateOf(SwitchAction.NEXT_VIDEO) }
    var editingCustomPose by remember { mutableStateOf<CustomHandPose?>(null) }

    val tracker = remember(context) {
        HandGestureTracker(
            context = context,
            onGestureTriggered = { trigger ->
                triggerCount++
                lockedTrigger = trigger
                SwipeGestureExecutor.triggerHoldReadyCue(context, CheroRepository.settings.value)
            },
            onStatusChanged = { next ->
                status = next
                val cand = next.activeCandidate
                if (cand != null && pendingCapturedPose == null && !isCapturingCustomPose) {
                    lockedTrigger = cand
                }
            }
        ).apply {
            setLowMemoryMode(DeviceMemoryProfile.forContext(context) == DeviceMemoryProfile.BUDGET_4GB)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted || HandGestureTracker.hasCameraPermission(context)
    }

    LaunchedEffect(settings.handGestureSensitivity, customPoses) {
        tracker.updateConfig(
            sensitivity = settings.handGestureSensitivity,
            enabledBuiltIns = HandGesture.entries.toSet(),
            customPoses = customPoses,
            allowDisabledInCalibration = true
        )
    }

    LaunchedEffect(isCapturingCustomPose) {
        if (!isCapturingCustomPose) return@LaunchedEffect
        tracker.clearPoseCaptureBuffer()
        val totalMs = 1_500
        val stepMs = 100
        var remaining = totalMs
        captureCountdownRemainingMs = remaining
        while (remaining > 0) {
            delay(stepMs.toLong())
            remaining = (remaining - stepMs).coerceAtLeast(0)
            captureCountdownRemainingMs = remaining
        }
        isCapturingCustomPose = false
        when (val result = tracker.captureCurrentPose(existingPoses = CheroRepository.customHandPoses.value)) {
            is CustomPoseCaptureResult.Success -> {
                pendingCapturedPose = result.pose
                customPoseName = "Custom pose ${CheroRepository.customHandPoses.value.size + 1}"
                customPoseAction = SwitchAction.NEXT_VIDEO
                SwipeGestureExecutor.triggerHoldReadyCue(context, CheroRepository.settings.value)
            }
            CustomPoseCaptureResult.NotEnoughFrames -> {
                onShowMessage("Keep your hand clearly in view during the 1.5s countdown")
            }
            CustomPoseCaptureResult.UnsteadyHand -> {
                onShowMessage("Hand moved too much. Hold your pose still during the countdown")
            }
            is CustomPoseCaptureResult.TooSimilarToExisting -> {
                onShowMessage("Too similar to '${result.existingName}'. Try a more distinct pose")
            }
        }
    }

    DisposableEffect(lifecycleOwner, hasCameraPermission, previewViewRef) {
        val pv = previewViewRef
        if (hasCameraPermission && pv != null) {
            tracker.startWithPreview(
                lifecycleOwner = lifecycleOwner,
                previewSurfaceProvider = pv.surfaceProvider,
                sensitivity = settings.handGestureSensitivity,
                enabledBuiltIns = HandGesture.entries.toSet(),
                customPoses = customPoses
            )
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val granted = HandGestureTracker.hasCameraPermission(context)
                    hasCameraPermission = granted
                    val currentPv = previewViewRef
                    if (granted && currentPv != null) {
                        tracker.startWithPreview(
                            lifecycleOwner = lifecycleOwner,
                            previewSurfaceProvider = currentPv.surfaceProvider,
                            sensitivity = CheroRepository.settings.value.handGestureSensitivity,
                            enabledBuiltIns = HandGesture.entries.toSet(),
                            customPoses = CheroRepository.customHandPoses.value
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

    editingCustomPose?.let { pose ->
        SwitchActionPickerSheet(
            title = pose.name,
            subtitle = "Choose what showing this custom pose does inside your video apps",
            selectedAction = pose.action,
            onSelect = { chosen ->
                CheroRepository.updateCustomHandPoseAction(pose.id, chosen)
                onShowMessage("${pose.name} set to ${chosen.shortLabel}")
            },
            onDismiss = { editingCustomPose = null }
        )
    }

    val statusDotColor = when {
        !hasCameraPermission || status.unavailableReason != null -> semantic.off
        status.handDetected && status.holdProgress >= 1f -> semantic.active
        status.handDetected -> semantic.timer
        else -> scheme.outline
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
                        text = "Camera preview & hand gestures",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Show a hand gesture to customize its action, or save your own custom pose.",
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
                        text = "Hand-Gesture Control runs 100% offline using MediaPipe on your front camera. No photos or video are saved or sent anywhere.",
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
                // Live mirrored CameraX PreviewView + real-time 21-point skeleton overlay
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(ContainerCornerShape)
                        .background(Color(0xFF14161A))
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                previewViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (status.landmarks.size >= HandGestureDetector.LANDMARK_COUNT &&
                        status.frameWidth > 0 &&
                        status.frameHeight > 0
                    ) {
                        HandSkeletonOverlay(
                            landmarks = status.landmarks,
                            frameWidth = status.frameWidth,
                            frameHeight = status.frameHeight,
                            boneColor = if (status.holdProgress >= 1f) semantic.active else Color.White,
                            jointColor = if (status.holdProgress >= 1f) semantic.active else scheme.primary,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Matte dark status capsule at top of preview
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(Color(0xD914161A))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = status.detail,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFF8FAFC),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Live hit counter badge at top-right
                    Surface(
                        shape = CircleShape,
                        color = Color(0xD914161A),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "$triggerCount hits",
                            style = TabularNumberMedium,
                            color = Color(0xFFF8FAFC),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { status.holdProgress.coerceIn(0f, 1f) },
                    color = if (status.holdProgress >= 1f) semantic.active else scheme.primary,
                    trackColor = scheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )

                status.unavailableReason?.let { reason ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.off
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Customize action directly through camera
                val activeTarget = lockedTrigger
                Surface(
                    shape = ContainerCornerShape,
                    color = scheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (activeTarget != null) scheme.primary else scheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        if (activeTarget != null) {
                            val currentAction = resolveTriggerAction(activeTarget, settings, customPoses)
                            Text(
                                text = "Detected on camera: ${activeTarget.label}",
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Currently assigned: ${currentAction.label}. Tap an action below to change it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                SwitchAction.entries.forEach { action ->
                                    val selected = action == currentAction
                                    Surface(
                                        onClick = {
                                            applyHandTriggerAction(activeTarget, action)
                                            onShowMessage("${activeTarget.label} set to ${action.shortLabel}")
                                        },
                                        shape = ChipCornerShape,
                                        color = if (selected) scheme.primary else scheme.surface,
                                        border = if (selected) null else BorderStroke(1.dp, scheme.outline),
                                        modifier = Modifier.heightIn(min = 40.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = action.shortLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) scheme.onPrimary else scheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Show any gesture to customize it",
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Hold Palm Open, Peace Sign, 3-Finger Sign, Closed Palm, Thumb Up, Thumb Down, Pinch-In, or Pinch-Out in the camera view above to assign its action in one tap.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Teach a custom hand pose via camera (accessibility for limited finger mobility)
                val capturedPose = pendingCapturedPose
                if (isCapturingCustomPose) {
                    val progress = (1f - (captureCountdownRemainingMs / 1_500f)).coerceIn(0f, 1f)
                    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            text = "Hold your pose still (${"%.1f".format(captureCountdownRemainingMs / 1_000f)}s)",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Lower your tapping hand and hold the pose steady in view so Chero records its exact shape and angle.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            color = scheme.primary,
                            trackColor = scheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        CheroSecondaryButton(
                            text = "Cancel",
                            onClick = {
                                isCapturingCustomPose = false
                                captureCountdownRemainingMs = 0
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else if (capturedPose == null) {
                    CheroSecondaryButton(
                        text = if (status.active) {
                            "Record custom pose (1.5s countdown)"
                        } else {
                            "Starting camera..."
                        },
                        leadingIconRes = R.drawable.ic_lucide_hand,
                        enabled = status.active,
                        onClick = {
                            isCapturingCustomPose = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            text = "Save custom hand pose",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "3D hand shape and angle captured. Name this pose and pick its action.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = customPoseName,
                            onValueChange = { if (it.length <= 28) customPoseName = it },
                            label = { Text("Pose name") },
                            singleLine = true,
                            shape = ControlCornerShape,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SwitchAction.entries.filter { it != SwitchAction.NONE }.forEach { action ->
                                val selected = action == customPoseAction
                                Surface(
                                    onClick = { customPoseAction = action },
                                    shape = ChipCornerShape,
                                    color = if (selected) scheme.primary else scheme.surface,
                                    border = if (selected) null else BorderStroke(1.dp, scheme.outline),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = action.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) scheme.onPrimary else scheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            CheroSecondaryButton(
                                text = "Cancel",
                                onClick = { pendingCapturedPose = null },
                                modifier = Modifier.weight(1f)
                            )
                            CheroPrimaryButton(
                                text = "Save pose",
                                enabled = customPoseName.trim().isNotEmpty(),
                                onClick = {
                                    val trimmed = customPoseName.trim()
                                    val pose = CustomHandPose(
                                        id = UUID.randomUUID().toString(),
                                        name = trimmed,
                                        action = customPoseAction,
                                        signature = capturedPose.signature,
                                        createdAtMs = System.currentTimeMillis(),
                                        orientationDx = capturedPose.orientationDx,
                                        orientationDy = capturedPose.orientationDy
                                    )
                                    CheroRepository.addCustomHandPose(pose)
                                    lockedTrigger = HandGestureTrigger.Custom(pose)
                                    pendingCapturedPose = null
                                    onShowMessage("Saved '$trimmed' -> ${customPoseAction.shortLabel}")
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (customPoses.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Saved custom poses",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "${customPoses.size}",
                        style = TabularNumberMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                CheroTonalGroup(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    customPoses.forEachIndexed { idx, pose ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clickable { editingCustomPose = pose }
                                .padding(vertical = 8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = pose.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = pose.action.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = ChipCornerShape,
                                color = scheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = pose.action.shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(
                                onClick = {
                                    CheroRepository.removeCustomHandPose(pose.id)
                                    if ((lockedTrigger as? HandGestureTrigger.Custom)?.pose?.id == pose.id) {
                                        lockedTrigger = null
                                    }
                                    onShowMessage("Removed '${pose.name}'")
                                }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_trash_2),
                                    contentDescription = "Remove ${pose.name}",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        if (idx < customPoses.lastIndex) {
                            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Hold & response speed",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            val sensitivities = HandGestureSensitivity.entries
            CheroSegmentedControl(
                options = sensitivities.map { it.label },
                selectedIndex = sensitivities.indexOf(settings.handGestureSensitivity).coerceAtLeast(0),
                onSelect = { idx ->
                    val chosen = sensitivities.getOrElse(idx) { HandGestureSensitivity.BALANCED }
                    CheroRepository.updateSettings { it.copy(handGestureSensitivity = chosen) }
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = settings.handGestureSensitivity.summary,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Volume gesture mode",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            CheroSegmentedControl(
                options = listOf("1 step per raise", "Hold to slide"),
                selectedIndex = if (settings.handVolumeHoldContinuous) 1 else 0,
                onSelect = { idx ->
                    CheroRepository.updateSettings {
                        it.copy(handVolumeHoldContinuous = (idx == 1))
                    }
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (settings.handVolumeHoldContinuous) {
                    "Default: hold your Volume Up or Down gesture to slide volume slowly; lower your hand when you reach the level you want."
                } else {
                    "Adjusts 1 volume step each time you raise your Volume Up or Down gesture."
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Powered 100% offline by MediaPipe GestureRecognizer & Jetpack CameraX. No photos or video are ever saved or uploaded.",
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

@Composable
private fun HandSkeletonOverlay(
    landmarks: List<HandLandmarkPoint>,
    frameWidth: Int,
    frameHeight: Int,
    boneColor: Color,
    jointColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (landmarks.size < HandGestureDetector.LANDMARK_COUNT || frameWidth <= 0 || frameHeight <= 0) {
            return@Canvas
        }
        // Match PreviewView ScaleType.FILL_CENTER aspect-fill mapping
        val scale = maxOf(size.width / frameWidth.toFloat(), size.height / frameHeight.toFloat())
        val drawnW = frameWidth * scale
        val drawnH = frameHeight * scale
        val offsetX = (size.width - drawnW) * 0.5f
        val offsetY = (size.height - drawnH) * 0.5f

        fun toOffset(p: HandLandmarkPoint): Offset =
            Offset(x = offsetX + p.x * drawnW, y = offsetY + p.y * drawnH)

        val strokePx = 2.5.dp.toPx()
        for ((startIdx, endIdx) in HandGestureDetector.HAND_CONNECTIONS) {
            drawLine(
                color = boneColor.copy(alpha = 0.88f),
                start = toOffset(landmarks[startIdx]),
                end = toOffset(landmarks[endIdx]),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }

        val tipIndices = setOf(4, 8, 12, 16, 20)
        val dotRadius = 3.5.dp.toPx()
        val tipRadius = 5.5.dp.toPx()
        landmarks.forEachIndexed { idx, lm ->
            drawCircle(
                color = if (idx in tipIndices) jointColor else boneColor,
                radius = if (idx in tipIndices) tipRadius else dotRadius,
                center = toOffset(lm)
            )
        }
    }
}

private fun resolveTriggerAction(
    trigger: HandGestureTrigger,
    settings: CheroSettings,
    customPoses: List<CustomHandPose>
): SwitchAction = when (trigger) {
    is HandGestureTrigger.Custom -> customPoses.firstOrNull { it.id == trigger.pose.id }?.action ?: trigger.pose.action
    is HandGestureTrigger.BuiltIn -> when (trigger.gesture) {
        HandGesture.PALM_OPEN -> settings.handPalmOpenAction
        HandGesture.PEACE_SIGN -> settings.handPeaceSignAction
        HandGesture.THREE_FINGER -> settings.handThreeFingerAction
        HandGesture.CLOSED_PALM -> settings.handClosedPalmAction
        HandGesture.THUMB_UP -> settings.handThumbUpAction
        HandGesture.THUMB_DOWN -> settings.handThumbDownAction
        HandGesture.PINCH_IN -> settings.handPinchInAction
        HandGesture.PINCH_OUT -> settings.handPinchOutAction
    }
}

private fun applyHandTriggerAction(trigger: HandGestureTrigger, action: SwitchAction) {
    when (trigger) {
        is HandGestureTrigger.Custom -> CheroRepository.updateCustomHandPoseAction(trigger.pose.id, action)
        is HandGestureTrigger.BuiltIn -> CheroRepository.updateSettings { current ->
            when (trigger.gesture) {
                HandGesture.PALM_OPEN -> current.copy(handPalmOpenAction = action)
                HandGesture.PEACE_SIGN -> current.copy(handPeaceSignAction = action)
                HandGesture.THREE_FINGER -> current.copy(handThreeFingerAction = action)
                HandGesture.CLOSED_PALM -> current.copy(handClosedPalmAction = action)
                HandGesture.THUMB_UP -> current.copy(handThumbUpAction = action)
                HandGesture.THUMB_DOWN -> current.copy(handThumbDownAction = action)
                HandGesture.PINCH_IN -> current.copy(handPinchInAction = action)
                HandGesture.PINCH_OUT -> current.copy(handPinchOutAction = action)
            }
        }
    }
}
