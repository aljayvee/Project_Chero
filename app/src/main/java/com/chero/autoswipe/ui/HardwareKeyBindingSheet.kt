package com.chero.autoswipe.ui

import android.view.KeyEvent
import android.view.Window
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.HardwareKeyLabels
import com.chero.autoswipe.data.SwitchAction
import com.chero.autoswipe.service.CheroAccessibilityService
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors

private fun switchActionDescription(action: SwitchAction): String = when (action) {
    SwitchAction.NONE -> "Key does nothing and passes through normally"
    SwitchAction.NEXT_VIDEO -> "Swipes up to advance to the next video or episode"
    SwitchAction.PREVIOUS_VIDEO -> "Swipes down to return to the previous video"
    SwitchAction.PLAY_PAUSE_VIDEO -> "Taps the center of the video to play or pause"
    SwitchAction.VOLUME_UP -> "Raises media volume by one step"
    SwitchAction.VOLUME_DOWN -> "Lowers media volume by one step"
    SwitchAction.TOGGLE_MUTE -> "Mutes or unmutes media audio"
    SwitchAction.TOGGLE_AUTO_SWIPE -> "Pauses or resumes Chero auto-swiping"
    SwitchAction.UNDO_SKIP -> "Goes back after an automatic skip and holds"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitchActionPickerSheet(
    title: String,
    subtitle: String,
    selectedAction: SwitchAction,
    onSelect: (SwitchAction) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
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

            CheroTonalGroup(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                SwitchAction.entries.forEachIndexed { idx, action ->
                    val isSelected = action == selectedAction
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable(role = Role.RadioButton) {
                                onSelect(action)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = scheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = switchActionDescription(action),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_check),
                                contentDescription = "Selected",
                                tint = semantic.active,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (idx < SwitchAction.entries.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HardwareKeyBindingSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val captureFocusRequester = remember { FocusRequester() }

    var capturedKeyCode by remember { mutableStateOf<Int?>(null) }
    var captureNotice by remember { mutableStateOf<String?>(null) }
    var editingKeyCode by remember { mutableStateOf<Int?>(null) }

    val handleCapturedKey: (Int) -> Unit = { code ->
        if (HardwareKeyLabels.isReservedKey(code)) {
            capturedKeyCode = null
            captureNotice = "${HardwareKeyLabels.labelFor(code)} is a reserved system key and cannot be reassigned."
        } else {
            capturedKeyCode = code
            captureNotice = null
        }
    }

    LaunchedEffect(Unit) {
        runCatching { captureFocusRequester.requestFocus() }
    }

    editingKeyCode?.let { keyCode ->
        val currentAction = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            settings.volumeUpAction
        } else if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            settings.volumeDownAction
        } else {
            settings.switchBindings[keyCode] ?: SwitchAction.NONE
        }
        SwitchActionPickerSheet(
            title = HardwareKeyLabels.labelFor(keyCode),
            subtitle = "Choose what pressing this key does inside your video apps",
            selectedAction = currentAction,
            onSelect = { chosen ->
                applyKeyBinding(keyCode, chosen)
                onShowMessage("${HardwareKeyLabels.labelFor(keyCode)} set to ${chosen.shortLabel}")
            },
            onDismiss = {
                editingKeyCode = null
                runCatching { captureFocusRequester.requestFocus() }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetCornerShape,
        containerColor = scheme.surface,
        tonalElevation = 0.dp
    ) {
        // Must read LocalView INSIDE ModalBottomSheet so it resolves the sheet Dialog's own Window!
        val sheetView = LocalView.current
        DisposableEffect(sheetView) {
            val rootView = sheetView.rootView
            var dialogWindow: Window? = null
            var cursor: Any? = sheetView
            var depth = 0
            while (cursor != null && depth < 8) {
                if (cursor is DialogWindowProvider) {
                    dialogWindow = cursor.window
                    break
                }
                cursor = (cursor as? android.view.View)?.parent
                depth++
            }
            val originalCallback = dialogWindow?.callback
            if (dialogWindow != null && originalCallback != null) {
                dialogWindow.callback = object : Window.Callback by originalCallback {
                    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                        if (event != null) {
                            val code = event.keyCode
                            if (code == KeyEvent.KEYCODE_BACK) {
                                return originalCallback.dispatchKeyEvent(event)
                            }
                            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                                handleCapturedKey(code)
                            }
                            if (!HardwareKeyLabels.isReservedKey(code)) {
                                return true
                            }
                        }
                        return originalCallback.dispatchKeyEvent(event)
                    }
                }
            }
            val unhandledListener = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
                val code = event.keyCode
                if (code == KeyEvent.KEYCODE_BACK) return@OnUnhandledKeyEventListenerCompat false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    handleCapturedKey(code)
                }
                !HardwareKeyLabels.isReservedKey(code)
            }
            ViewCompat.addOnUnhandledKeyEventListener(rootView, unhandledListener)
            CheroAccessibilityService.setLiveKeyCaptureListener(handleCapturedKey)
            onDispose {
                if (dialogWindow != null && originalCallback != null) {
                    dialogWindow.callback = originalCallback
                }
                ViewCompat.removeOnUnhandledKeyEventListener(rootView, unhandledListener)
                CheroAccessibilityService.setLiveKeyCaptureListener(null)
            }
        }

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
                        text = "Switch & remote keys",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Press any Bluetooth remote, USB switch, or headset button to test or assign it.",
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

            // Live hardware key listener box
            Surface(
                shape = ContainerCornerShape,
                color = scheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (capturedKeyCode != null) scheme.primary else scheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(captureFocusRequester)
                    .focusable()
                    .clickable {
                        runCatching { captureFocusRequester.requestFocus() }
                    }
                    .onPreviewKeyEvent { keyEvent ->
                        val native = keyEvent.nativeKeyEvent
                        val code = native.keyCode
                        if (code == KeyEvent.KEYCODE_BACK) {
                            return@onPreviewKeyEvent false
                        }
                        if (keyEvent.type == KeyEventType.KeyDown && native.repeatCount == 0) {
                            if (HardwareKeyLabels.isReservedKey(code)) {
                                capturedKeyCode = null
                                captureNotice = "${HardwareKeyLabels.labelFor(code)} is a reserved system key and cannot be reassigned."
                            } else {
                                capturedKeyCode = code
                                captureNotice = null
                            }
                            true
                        } else if (keyEvent.type == KeyEventType.KeyUp && !HardwareKeyLabels.isReservedKey(code)) {
                            true
                        } else {
                            false
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (capturedKeyCode != null) semantic.active else scheme.primary)
                        )
                        Text(
                            text = if (capturedKeyCode != null) {
                                "Detected: ${HardwareKeyLabels.labelFor(capturedKeyCode!!)}"
                            } else {
                                "Listening for switch or remote press"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    val detectedCode = capturedKeyCode
                    if (detectedCode != null) {
                        val isVol = HardwareKeyLabels.isVolumeKey(detectedCode)
                        val boundAction = when (detectedCode) {
                            KeyEvent.KEYCODE_VOLUME_UP -> settings.volumeUpAction
                            KeyEvent.KEYCODE_VOLUME_DOWN -> settings.volumeDownAction
                            else -> settings.switchBindings[detectedCode] ?: SwitchAction.NONE
                        }
                        val statusLine = buildString {
                            append("Key code #")
                            append(detectedCode)
                            append(" - currently: ")
                            append(boundAction.label)
                            if (isVol && !settings.volumeKeysControlEnabled) {
                                append(" (Volume button control is currently off)")
                            }
                        }
                        Text(
                            text = statusLine,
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
                                val selected = action == boundAction
                                Surface(
                                    onClick = {
                                        applyKeyBinding(detectedCode, action)
                                        onShowMessage(
                                            "${HardwareKeyLabels.labelFor(detectedCode)} set to ${action.shortLabel}"
                                        )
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
                                            text = if (action == SwitchAction.NONE && !isVol) "Unbind" else action.shortLabel,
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
                            text = captureNotice
                                ?: "Press a button on your Bluetooth clicker, USB switch, keyboard, or phone Volume key right now to see its code and assign an action.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (captureNotice != null) semantic.off else scheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Bound external switches",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface
                )
                Text(
                    text = "${settings.switchBindings.size}",
                    style = TabularNumberMedium,
                    color = scheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (settings.switchBindings.isEmpty()) {
                CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = "No external switches bound. Press any switch above to add one, or restore the default switch layout below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            } else {
                val sortedBindings = remember(settings.switchBindings) {
                    settings.switchBindings.entries.sortedBy { HardwareKeyLabels.labelFor(it.key) }
                }
                CheroTonalGroup(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    sortedBindings.forEachIndexed { idx, (keyCode, action) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clickable { editingKeyCode = keyCode }
                                .padding(vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp)
                            ) {
                                Text(
                                    text = HardwareKeyLabels.labelFor(keyCode),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = action.label,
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
                                    text = action.shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(
                                onClick = {
                                    applyKeyBinding(keyCode, SwitchAction.NONE)
                                    onShowMessage("Removed ${HardwareKeyLabels.labelFor(keyCode)}")
                                }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_trash_2),
                                    contentDescription = "Remove ${HardwareKeyLabels.labelFor(keyCode)}",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        if (idx < sortedBindings.lastIndex) {
                            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = {
                        CheroRepository.updateSettings {
                            it.copy(switchBindings = CheroSettings.DEFAULT_EXTERNAL_SWITCH_BINDINGS)
                        }
                        onShowMessage("Default switch keys restored")
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "Restore defaults",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary
                    )
                }
                CheroPrimaryButton(
                    text = "Done",
                    onClick = onDismiss
                )
            }
        }
    }
}

private fun applyKeyBinding(keyCode: Int, action: SwitchAction) {
    if (HardwareKeyLabels.isReservedKey(keyCode)) return
    CheroRepository.updateSettings { current ->
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> current.copy(volumeUpAction = action)
            KeyEvent.KEYCODE_VOLUME_DOWN -> current.copy(volumeDownAction = action)
            else -> {
                val updated = LinkedHashMap(current.switchBindings)
                if (action == SwitchAction.NONE) {
                    updated.remove(keyCode)
                } else {
                    updated[keyCode] = action
                }
                current.copy(switchBindings = updated)
            }
        }
    }
}
