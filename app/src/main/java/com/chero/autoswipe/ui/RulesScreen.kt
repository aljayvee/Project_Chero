package com.chero.autoswipe.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppRuleProfile
import com.chero.autoswipe.data.AppRuleProfiles
import com.chero.autoswipe.data.CapturedTextItem
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.NeverSkipTeachRequest
import com.chero.autoswipe.data.PendingVisualCapture
import com.chero.autoswipe.data.RuleImportMode
import com.chero.autoswipe.data.RuleListKind
import com.chero.autoswipe.data.RulePackPayload
import com.chero.autoswipe.data.RulePackSerializer
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.data.VisualTargetStore
import com.chero.autoswipe.engine.AutoHeatmapAnalyzer
import com.chero.autoswipe.engine.NeverSkipSuggestions
import com.chero.autoswipe.engine.TapHeatPoint
import com.chero.autoswipe.engine.VisualTargetRule
import com.chero.autoswipe.service.VisualTargetScanner
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors

private enum class TeachRuleChoice {
    NONE,
    SKIP_BUTTON,
    INSTANT_SKIP,
    AD_FINISHED,
    MARK_AS_AD,
    EPISODE_END,
    NEVER_SKIP
}

@Composable
fun RulesScreen(
    settings: CheroSettings,
    capturedTexts: List<CapturedTextItem>,
    visualTargets: List<VisualTargetRule> = emptyList(),
    tapHeatPoints: List<TapHeatPoint> = emptyList(),
    pendingVisualCapture: PendingVisualCapture? = null,
    neverSkipTeachRequest: NeverSkipTeachRequest? = null,
    activeSegment: Int,
    onSegmentChange: (Int) -> Unit,
    teachListState: LazyListState = rememberLazyListState(),
    keywordsListState: LazyListState = rememberLazyListState(),
    targetRegistry: OnboardingTargetRegistry? = null,
    onShowSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit = { _, _, _ -> }
) {
    val scheme = MaterialTheme.colorScheme

    Column(modifier = Modifier.fillMaxSize()) {
        // Lightweight inline chip switcher (avoids stacking a second heavy tab bar under top navigation)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.background)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            RulesViewChip(
                label = "Teach & visual",
                selected = activeSegment == 0,
                onClick = { onSegmentChange(0) }
            )
            RulesViewChip(
                label = "Keyword rules",
                selected = activeSegment == 1,
                onClick = { onSegmentChange(1) }
            )
        }

        if (activeSegment == 0) {
            TeachAndVisualSegment(
                settings = settings,
                capturedTexts = capturedTexts,
                visualTargets = visualTargets,
                tapHeatPoints = tapHeatPoints,
                pendingVisualCapture = pendingVisualCapture,
                neverSkipTeachRequest = neverSkipTeachRequest,
                listState = teachListState,
                targetRegistry = targetRegistry,
                onShowSnackbar = onShowSnackbar
            )
        } else {
            KeywordRulesSegment(
                settings = settings,
                listState = keywordsListState,
                targetRegistry = targetRegistry,
                onShowSnackbar = onShowSnackbar
            )
        }
    }
}

@Composable
private fun RulesViewChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        shape = ControlCornerShape,
        color = if (selected) scheme.primary else scheme.surfaceContainerLow,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.heightIn(min = 44.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) scheme.onPrimary else scheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TeachAndVisualSegment(
    settings: CheroSettings,
    capturedTexts: List<CapturedTextItem>,
    visualTargets: List<VisualTargetRule>,
    tapHeatPoints: List<TapHeatPoint>,
    pendingVisualCapture: PendingVisualCapture?,
    neverSkipTeachRequest: NeverSkipTeachRequest?,
    listState: LazyListState,
    targetRegistry: OnboardingTargetRegistry?,
    onShowSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotionEnabled()

    var editorCapture by remember { mutableStateOf<PendingVisualCapture?>(null) }
    var showAdvancedCapturedText by rememberSaveable { mutableStateOf(false) }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
            if (decoded == null) {
                onShowSnackbar("Could not open screenshot image", null, null)
                return@rememberLauncherForActivityResult
            }
            val preview = VisualTargetScanner.downscaleForEditor(decoded)
            if (preview !== decoded) decoded.recycle()
            val gray = VisualTargetScanner.bitmapToGrayscale(preview)
            val heatmap = AutoHeatmapAnalyzer.analyze(
                screenshot = gray,
                historicalTaps = tapHeatPoints
            )
            editorCapture = PendingVisualCapture(
                bitmap = preview,
                grayscale = gray,
                packageName = "",
                appLabel = "All apps",
                screenWidthPx = preview.width,
                screenHeightPx = preview.height,
                nodes = emptyList(),
                heatmap = heatmap,
                capturedAtMs = System.currentTimeMillis()
            )
        } catch (_: Throwable) {
            onShowSnackbar("Could not load screenshot image", null, null)
        }
    }

    editorCapture?.let { activeCapture ->
        VisualTargetEditorSheet(
            capture = activeCapture,
            onDismiss = { editorCapture = null },
            onSaved = {
                editorCapture = null
                onShowSnackbar("Saved visual button target", null, null)
            }
        )
    }

    val neverSkipSuggestions = remember(capturedTexts, settings, neverSkipTeachRequest) {
        if (neverSkipTeachRequest == null) emptyList()
        else NeverSkipSuggestions.suggest(capturedTexts, settings)
    }
    val addedSuggestions = remember(neverSkipTeachRequest?.requestedAtMs) { mutableStateListOf<String>() }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onboardingTarget(OnboardingTarget.RULES_TEACH, targetRegistry)
            ) {
                if (neverSkipTeachRequest != null) {
                    NeverSkipTeachBanner(
                        request = neverSkipTeachRequest,
                        suggestions = (addedSuggestions + neverSkipSuggestions).distinct(),
                        appliedSuggestions = addedSuggestions,
                        onProtect = { text ->
                            CheroRepository.addNeverSkipKeyword(text)
                            if (text !in addedSuggestions) addedSuggestions.add(text)
                            onShowSnackbar("Protected \"$text\" with Never skip", null, null)
                        },
                        onUnprotect = { text ->
                            CheroRepository.removeNeverSkipKeyword(text.trim().lowercase())
                            addedSuggestions.remove(text)
                        },
                        onDone = { CheroRepository.clearNeverSkipTeach() }
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                CheroSectionHeader(
                    title = "Visual ad button targets",
                    topSpacing = 4.dp,
                    bottomSpacing = 10.dp
                )

                CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                    if (pendingVisualCapture != null) {
                        val thumb = remember(pendingVisualCapture.capturedAtMs) {
                            pendingVisualCapture.bitmap.asImageBitmap()
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Image(
                                bitmap = thumb,
                                contentDescription = "Captured screen preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 44.dp, height = 74.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, scheme.outline, RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Screenshot ready (${pendingVisualCapture.appLabel})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${pendingVisualCapture.heatmap.candidates.size} auto-heatmap spots found. Place the target marker on the ad button.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        CheroPrimaryButton(
                            text = "Open Heatmap Editor",
                            leadingIconRes = R.drawable.ic_lucide_scan_text,
                            onClick = { editorCapture = pendingVisualCapture },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        CheroSecondaryButton(
                            text = "Import Another Screenshot",
                            leadingIconRes = R.drawable.ic_lucide_upload,
                            onClick = { galleryPickerLauncher.launch("image/*") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "Target icon-only X or Skip buttons by image",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Tap Capture Screen from the floating pill during an ad, or import any screenshot from your gallery to place a target with auto-heatmap suggestions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        CheroPrimaryButton(
                            text = "Import Screenshot from Gallery",
                            leadingIconRes = R.drawable.ic_lucide_upload,
                            onClick = { galleryPickerLauncher.launch("image/*") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Saved Visual Button Targets with Undo delete
        if (visualTargets.isNotEmpty()) {
            item {
                CheroSectionHeader(
                    title = "Saved targets (${visualTargets.size})",
                    topSpacing = 22.dp,
                    bottomSpacing = 8.dp
                )
            }
            items(visualTargets, key = { it.id }) { target ->
                val rawBitmap = remember(target.id) {
                    VisualTargetStore.loadPreviewBitmap(context, target.id)
                }
                val previewBmp = remember(rawBitmap) { rawBitmap?.asImageBitmap() }
                val scopeLabel = if (target.packageName.isNullOrBlank()) {
                    "All apps"
                } else {
                    TargetAppCatalog.resolveAppLabel(context, target.packageName)
                }
                val hitsText = if (target.hitCount == 1) "1 hit" else "${target.hitCount} hits"
                CheroTonalGroup(
                    contentPadding = PaddingValues(12.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.surfaceContainerHighest)
                                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(8.dp))
                        ) {
                            if (previewBmp != null) {
                                Image(
                                    bitmap = previewBmp,
                                    contentDescription = target.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_scan_text),
                                    contentDescription = null,
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${target.action.shortLabel} · $scopeLabel · $hitsText",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                val deletedCopy = target
                                val bitmapBackup = rawBitmap
                                CheroRepository.removeVisualTarget(target.id)
                                onShowSnackbar("Removed \"${target.label}\"", "Undo") {
                                    CheroRepository.restoreVisualTarget(deletedCopy, bitmapBackup)
                                }
                            }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_trash_2),
                                contentDescription = "Delete ${target.label}",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Collapsible Captured Screen Text Inspector
        if (capturedTexts.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    onClick = { showAdvancedCapturedText = !showAdvancedCapturedText },
                    shape = ContainerCornerShape,
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "Captured screen text (${capturedTexts.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface
                        )
                        Icon(
                            painter = painterResource(
                                if (showAdvancedCapturedText) R.drawable.ic_lucide_chevron_up else R.drawable.ic_lucide_chevron_down
                            ),
                            contentDescription = if (showAdvancedCapturedText) "Hide" else "Show",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (capturedTexts.isNotEmpty()) {
            item {
                AnimatedVisibility(
                    visible = showAdvancedCapturedText,
                    enter = if (reducedMotion) fadeIn() else fadeIn() + expandVertically(),
                    exit = if (reducedMotion) fadeOut() else fadeOut() + shrinkVertically()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        capturedTexts.take(18).forEach { item ->
                            CapturedTextRuleCard(
                                item = item,
                                settings = settings,
                                onShowMessage = { msg -> onShowSnackbar(msg, null, null) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapturedTextRuleCard(
    item: CapturedTextItem,
    settings: CheroSettings,
    onShowMessage: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shortId = item.viewId?.substringAfterLast("/")
    val metaLabel = if (item.isClickable) "Tappable button" else ""
    val skipRule = if (!shortId.isNullOrBlank() && item.text == shortId) {
        "id:$shortId"
    } else {
        item.text
    }
    val normalizedText = item.text.trim()
    val normalizedSkipRule = skipRule.trim()
    val isSkipApplied = settings.skipButtonKeywords.any { it.equals(normalizedSkipRule, ignoreCase = true) }
    val isInstantApplied = settings.instantAdBadges.any { it.equals(normalizedText, ignoreCase = true) }
    val isReadyApplied = settings.readyKeywords.any { it.equals(normalizedText, ignoreCase = true) }
    val isAdApplied = settings.adKeywords.any { it.equals(normalizedText, ignoreCase = true) }
    val isEpisodeEndApplied = settings.episodeEndKeywords.any {
        it.equals(normalizedText, ignoreCase = true) || it.equals(normalizedSkipRule, ignoreCase = true)
    }
    val isNeverSkipApplied = settings.neverSkipKeywords.any { it.equals(normalizedText, ignoreCase = true) }

    val currentChoice = when {
        isNeverSkipApplied -> TeachRuleChoice.NEVER_SKIP
        isEpisodeEndApplied -> TeachRuleChoice.EPISODE_END
        isSkipApplied -> TeachRuleChoice.SKIP_BUTTON
        isInstantApplied -> TeachRuleChoice.INSTANT_SKIP
        isReadyApplied -> TeachRuleChoice.AD_FINISHED
        isAdApplied -> TeachRuleChoice.MARK_AS_AD
        else -> TeachRuleChoice.NONE
    }

    val ruleOptions = buildList {
        add(
            CheroDropdownOption(
                value = TeachRuleChoice.NONE,
                label = "Not assigned",
                subtitle = "Ignore this text (not used as an ad rule)"
            )
        )
        if (item.isClickable || !shortId.isNullOrBlank()) {
            add(
                CheroDropdownOption(
                    value = TeachRuleChoice.SKIP_BUTTON,
                    label = "Tap to skip",
                    subtitle = "Automatically tap this button on pop-up ads"
                )
            )
        }
        add(
            CheroDropdownOption(
                value = TeachRuleChoice.INSTANT_SKIP,
                label = "Skip right away",
                subtitle = "Swipe past immediately when this label appears"
            )
        )
        add(
            CheroDropdownOption(
                value = TeachRuleChoice.AD_FINISHED,
                label = "Ad is done",
                subtitle = "Signals that the ad ended and is safe to swipe"
            )
        )
        add(
            CheroDropdownOption(
                value = TeachRuleChoice.MARK_AS_AD,
                label = "Mark as ad",
                subtitle = "Helps confirm an ad countdown timer"
            )
        )
        add(
            CheroDropdownOption(
                value = TeachRuleChoice.EPISODE_END,
                label = "Episode ended",
                subtitle = "Advances to the next episode when shown in Ads + Episodes mode"
            )
        )
        add(
            CheroDropdownOption(
                value = TeachRuleChoice.NEVER_SKIP,
                label = "Never skip",
                subtitle = "Protects this show or screen from ever being skipped"
            )
        )
    }

    CheroTonalGroup(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = item.text,
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (metaLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = metaLabel,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        CheroDropdownField(
            options = ruleOptions,
            selectedValue = currentChoice,
            highlightApplied = currentChoice != TeachRuleChoice.NONE,
            onSelect = { chosen ->
                if (chosen.value == currentChoice) return@CheroDropdownField

                if (isSkipApplied) CheroRepository.removeSkipButtonKeyword(skipRule)
                if (isInstantApplied) CheroRepository.removeInstantAdBadge(item.text)
                if (isReadyApplied) CheroRepository.removeReadyKeyword(item.text)
                if (isAdApplied) CheroRepository.removeAdKeyword(item.text)
                if (isEpisodeEndApplied) {
                    CheroRepository.removeEpisodeEndKeyword(item.text)
                    CheroRepository.removeEpisodeEndKeyword(skipRule)
                }
                if (isNeverSkipApplied) CheroRepository.removeNeverSkipKeyword(item.text)

                val msg = when (chosen.value) {
                    TeachRuleChoice.NONE -> "Removed rule for \"${item.text}\""
                    TeachRuleChoice.SKIP_BUTTON -> {
                        CheroRepository.addSkipButtonKeyword(skipRule)
                        "Using Tap to skip for \"${item.text}\""
                    }
                    TeachRuleChoice.INSTANT_SKIP -> {
                        CheroRepository.addInstantAdBadge(item.text)
                        "Using Skip right away for \"${item.text}\""
                    }
                    TeachRuleChoice.AD_FINISHED -> {
                        CheroRepository.addReadyKeyword(item.text)
                        "Using Ad is done for \"${item.text}\""
                    }
                    TeachRuleChoice.MARK_AS_AD -> {
                        CheroRepository.addAdKeyword(item.text)
                        "Using Mark as ad for \"${item.text}\""
                    }
                    TeachRuleChoice.EPISODE_END -> {
                        CheroRepository.addEpisodeEndKeyword(skipRule)
                        "Using Episode ended for \"${item.text}\""
                    }
                    TeachRuleChoice.NEVER_SKIP -> {
                        CheroRepository.addNeverSkipKeyword(item.text)
                        "Protected \"${item.text}\" with Never skip"
                    }
                }
                onShowMessage(msg)
            }
        )
    }
}

@Composable
private fun NeverSkipTeachBanner(
    request: NeverSkipTeachRequest,
    suggestions: List<String>,
    appliedSuggestions: List<String>,
    onProtect: (String) -> Unit,
    onUnprotect: (String) -> Unit,
    onDone: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        Text(
            text = "Stop skipping this show",
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "Chero skipped it because: ${request.skipReason}.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (suggestions.isNotEmpty()) {
                "Tap a word that only appears on your show, like the creator's @name. Chero will never skip a screen that shows it."
            } else {
                "Open Captured screen text below, pick a word unique to your show, and set it to Never skip."
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        if (suggestions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            for (text in suggestions) {
                val applied = text in appliedSuggestions
                CheroActionTagButton(
                    label = if (applied) "Never skip: ${shortenForTag(text)}" else "Never skip \"${shortenForTag(text)}\"",
                    applied = applied,
                    onClick = { if (applied) onUnprotect(text) else onProtect(text) },
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(if (suggestions.isNotEmpty()) 4.dp else 12.dp))
        CheroSecondaryButton(
            text = "Done",
            onClick = onDone,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun shortenForTag(text: String, maxChars: Int = 34): String {
    return if (text.length <= maxChars) text else text.take(maxChars - 1).trimEnd() + "…"
}

@Composable
private fun KeywordRulesSegment(
    settings: CheroSettings,
    listState: LazyListState,
    targetRegistry: OnboardingTargetRegistry?,
    onShowSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val ruleInputs = remember { mutableStateMapOf<RuleListKind, String>() }

    var selectedAppKey by rememberSaveable { mutableStateOf("") }
    var confirmResetAppKey by remember { mutableStateOf<String?>(null) }
    val appChoices = remember(settings.targetPackages, settings.appRuleProfiles.keys) {
        buildRuleAppChoices(context, settings)
    }
    val activeAppKey = selectedAppKey.takeIf { key -> appChoices.any { it.key == key } }.orEmpty()
    val activeAppName = appChoices.firstOrNull { it.key == activeAppKey }?.label
    val activeProfile = settings.appRuleProfiles[activeAppKey]

    var expandedGroup by rememberSaveable { mutableIntStateOf(0) }
    var showPresetsSheet by remember { mutableStateOf(false) }
    var pendingImportPayload by remember { mutableStateOf<RulePackPayload?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val json = CheroRepository.exportRulesJson()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            }
            onShowSnackbar("Saved rule backup file", null, null)
        } catch (_: Throwable) {
            onShowSnackbar("Could not save backup file", null, null)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            }.orEmpty()
            val parsed = RulePackSerializer.decode(raw)
            parsed.onSuccess { payload ->
                pendingImportPayload = payload
            }.onFailure { err ->
                onShowSnackbar(err.message ?: "Invalid rule backup file", null, null)
            }
        } catch (_: Throwable) {
            onShowSnackbar("Could not read backup file", null, null)
        }
    }

    if (showPresetsSheet) {
        RegionalPresetsSheet(
            onDismiss = { showPresetsSheet = false },
            onPackMerged = { msg -> onShowSnackbar(msg, null, null) }
        )
    }

    confirmResetAppKey?.let { key ->
        val name = appChoices.firstOrNull { it.key == key }?.label ?: AppRuleProfiles.labelFor(key)
        AlertDialog(
            onDismissRequest = { confirmResetAppKey = null },
            shape = RoundedCornerShape(16.dp),
            containerColor = scheme.surfaceContainerHigh,
            title = {
                Text(
                    text = "Reset $name rules?",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface
                )
            },
            text = {
                Text(
                    text = "$name will use the same words as all apps again. Words you added only for $name are removed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    CheroRepository.clearAppRules(key)
                    confirmResetAppKey = null
                    onShowSnackbar("Reset $name rules to match all apps", null, null)
                }) {
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = semantic.off
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetAppKey = null }) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        )
    }

    pendingImportPayload?.let { payload ->
        RuleImportModeDialog(
            payload = payload,
            onDismiss = { pendingImportPayload = null },
            onSelectMode = { mode ->
                val summary = CheroRepository.importRulesPayload(payload, mode)
                pendingImportPayload = null
                val msg = if (mode == RuleImportMode.MERGE) {
                    "Merged ${summary.appliedCount} new words"
                } else {
                    "Restored ${summary.appliedCount} words from backup"
                }
                onShowSnackbar(msg, null, null)
            }
        )
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CheroTonalGroup(contentPadding = PaddingValues(14.dp)) {
                    Text(
                        text = "Language packs & backup",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Add regional ad words in one tap or back up your rules as a local file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    CheroPrimaryButton(
                        text = "Language Presets",
                        leadingIconRes = R.drawable.ic_lucide_languages,
                        onClick = { showPresetsSheet = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CheroSecondaryButton(
                            text = "Export",
                            leadingIconRes = R.drawable.ic_lucide_upload,
                            onClick = { exportLauncher.launch("chero-rules-backup.json") },
                            modifier = Modifier.weight(1f)
                        )
                        CheroSecondaryButton(
                            text = "Import",
                            leadingIconRes = R.drawable.ic_lucide_download,
                            onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (appChoices.isNotEmpty()) {
                    RuleAppPicker(
                        choices = appChoices,
                        selectedKey = activeAppKey,
                        profiles = settings.appRuleProfiles,
                        onSelect = { selectedAppKey = it },
                        onReset = { confirmResetAppKey = it }
                    )
                }
            }
        }

        RULE_GROUP_SPECS.forEachIndexed { index, spec ->
            item {
                val globalWords = AppRuleProfiles.globalList(settings, spec.kind)
                val input = ruleInputs[spec.kind].orEmpty()
                val appScope = activeAppName?.let { appName ->
                    val muted = activeProfile?.mutedWords(spec.kind).orEmpty().map { it.lowercase() }.toSet()
                    AppScopedWords(
                        appName = appName,
                        appWords = activeProfile?.addedWords(spec.kind).orEmpty(),
                        sharedWords = globalWords,
                        mutedWords = muted,
                        onRemoveAppWord = { removedWord ->
                            CheroRepository.removeAppRuleWord(activeAppKey, spec.kind, removedWord)
                            onShowSnackbar("Removed \"$removedWord\" from $appName", "Undo") {
                                CheroRepository.addAppRuleWord(activeAppKey, spec.kind, removedWord)
                            }
                        },
                        onToggleShared = { word ->
                            CheroRepository.setGlobalWordMuted(
                                activeAppKey,
                                spec.kind,
                                word,
                                muted = word.lowercase() !in muted
                            )
                        }
                    )
                }
                CollapsibleRuleGroup(
                    title = spec.title,
                    subtitle = spec.subtitle,
                    keywords = if (appScope == null) {
                        globalWords
                    } else {
                        AppRuleProfiles.effectiveList(globalWords, activeProfile, spec.kind)
                    },
                    expanded = expandedGroup == index,
                    onToggleExpand = { expandedGroup = if (expandedGroup == index) -1 else index },
                    inputValue = input,
                    onInputChange = { ruleInputs[spec.kind] = it },
                    placeholder = spec.placeholder,
                    onAdd = {
                        val trimmed = input.trim()
                        if (trimmed.isNotEmpty()) {
                            if (appScope == null) {
                                addGlobalRuleWord(spec.kind, trimmed)
                            } else {
                                CheroRepository.addAppRuleWord(activeAppKey, spec.kind, trimmed)
                            }
                            ruleInputs[spec.kind] = ""
                        }
                    },
                    onRemove = { removedWord ->
                        removeGlobalRuleWord(spec.kind, removedWord)
                        onShowSnackbar("Removed \"$removedWord\"", "Undo") {
                            addGlobalRuleWord(spec.kind, removedWord)
                        }
                    },
                    appScope = appScope,
                    modifier = if (index == 0) {
                        Modifier.onboardingTarget(OnboardingTarget.RULES_KEYWORDS, targetRegistry)
                    } else {
                        Modifier
                    }
                )
            }
        }
    }
}

private data class RuleGroupSpec(
    val kind: RuleListKind,
    val title: String,
    val subtitle: String,
    val placeholder: String
)

private val RULE_GROUP_SPECS = listOf(
    RuleGroupSpec(
        kind = RuleListKind.SKIP_BUTTON,
        title = "Skip & Close buttons",
        subtitle = "Button names Chero should tap automatically when a pop-up ad shows Skip or Close.",
        placeholder = "Type button text, e.g. Skip ad"
    ),
    RuleGroupSpec(
        kind = RuleListKind.INSTANT_AD,
        title = "Words on ads without timers",
        subtitle = "Short labels like Sponsored that tell Chero to swipe past an ad right away.",
        placeholder = "Type label, e.g. Sponsored"
    ),
    RuleGroupSpec(
        kind = RuleListKind.READY,
        title = "Words shown when an ad ends",
        subtitle = "Messages like Swipe up or Reward granted that mean the ad is finished and safe to skip.",
        placeholder = "Type phrase, e.g. Swipe up now"
    ),
    RuleGroupSpec(
        kind = RuleListKind.AD,
        title = "Words that spot an ad",
        subtitle = "Helps Chero tell ads apart from real drama episodes so your show is never skipped.",
        placeholder = "Type word, e.g. Install now"
    ),
    RuleGroupSpec(
        kind = RuleListKind.EPISODE_END,
        title = "Episode end cues",
        subtitle = "Labels like Next Episode or Replay that advance to the next drama episode in Ads + Episodes mode.",
        placeholder = "Type label, e.g. Next episode"
    ),
    RuleGroupSpec(
        kind = RuleListKind.NEVER_SKIP,
        title = "Words that never skip",
        subtitle = "Strict shield: while any of these show titles, creator names, or tags appear on screen, Chero will never swipe or tap.",
        placeholder = "Type drama title or @creator"
    )
)

private fun addGlobalRuleWord(kind: RuleListKind, word: String) = when (kind) {
    RuleListKind.SKIP_BUTTON -> CheroRepository.addSkipButtonKeyword(word)
    RuleListKind.INSTANT_AD -> CheroRepository.addInstantAdBadge(word)
    RuleListKind.READY -> CheroRepository.addReadyKeyword(word)
    RuleListKind.AD -> CheroRepository.addAdKeyword(word)
    RuleListKind.EPISODE_END -> CheroRepository.addEpisodeEndKeyword(word)
    RuleListKind.NEVER_SKIP -> CheroRepository.addNeverSkipKeyword(word)
}

private fun removeGlobalRuleWord(kind: RuleListKind, word: String) = when (kind) {
    RuleListKind.SKIP_BUTTON -> CheroRepository.removeSkipButtonKeyword(word)
    RuleListKind.INSTANT_AD -> CheroRepository.removeInstantAdBadge(word)
    RuleListKind.READY -> CheroRepository.removeReadyKeyword(word)
    RuleListKind.AD -> CheroRepository.removeAdKeyword(word)
    RuleListKind.EPISODE_END -> CheroRepository.removeEpisodeEndKeyword(word)
    RuleListKind.NEVER_SKIP -> CheroRepository.removeNeverSkipKeyword(word)
}

private data class RuleAppChoice(val key: String, val label: String)

private fun buildRuleAppChoices(context: Context, settings: CheroSettings): List<RuleAppChoice> {
    val keys = LinkedHashSet<String>()
    for (pkg in settings.targetPackages) {
        AppRuleProfiles.profileKeyFor(pkg).takeIf { it.isNotEmpty() }?.let(keys::add)
    }
    keys.addAll(settings.appRuleProfiles.keys)
    return keys.map { key ->
        val preset = TargetAppCatalog.presets.firstOrNull { it.id == key }
        RuleAppChoice(key, preset?.displayName ?: TargetAppCatalog.resolveAppLabel(context, key))
    }.sortedBy { it.label.lowercase() }
}

private data class AppScopedWords(
    val appName: String,
    val appWords: List<String>,
    val sharedWords: List<String>,
    val mutedWords: Set<String>,
    val onRemoveAppWord: (String) -> Unit,
    val onToggleShared: (String) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleAppPicker(
    choices: List<RuleAppChoice>,
    selectedKey: String,
    profiles: Map<String, AppRuleProfile>,
    onSelect: (String) -> Unit,
    onReset: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val selectedName = choices.firstOrNull { it.key == selectedKey }?.label
    CheroTonalGroup(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Rules for",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = if (selectedName == null) {
                "Words below apply in every app. Pick an app to give it its own words."
            } else {
                "Words you add now work only in $selectedName. Tap an all-apps word to turn it off there."
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RuleAppChip(label = "All apps", selected = selectedKey.isEmpty(), onClick = { onSelect("") })
            choices.forEach { choice ->
                val changes = profiles[choice.key]?.wordCount ?: 0
                RuleAppChip(
                    label = if (changes > 0) "${choice.label} · $changes" else choice.label,
                    selected = choice.key == selectedKey,
                    onClick = { onSelect(choice.key) }
                )
            }
        }
        val selectedProfile = profiles[selectedKey]
        if (selectedName != null && selectedProfile != null && !selectedProfile.isEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(onClick = { onReset(selectedKey) }) {
                Text(
                    text = "Reset $selectedName rules",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary
                )
            }
        }
    }
}

@Composable
private fun RuleAppChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        shape = ChipCornerShape,
        color = if (selected) scheme.primary else scheme.surface,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.heightIn(min = 44.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) scheme.onPrimary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun RemovableRuleChip(word: String, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onRemove,
        shape = ChipCornerShape,
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.heightIn(min = 40.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = word,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_lucide_x),
                contentDescription = "Remove $word",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun SharedRuleChip(word: String, muted: Boolean, appName: String, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onToggle,
        shape = ChipCornerShape,
        color = if (muted) scheme.surfaceContainerHigh else scheme.surface,
        border = BorderStroke(1.dp, if (muted) scheme.outlineVariant else scheme.outline),
        modifier = Modifier
            .heightIn(min = 40.dp)
            .semantics { stateDescription = if (muted) "Off in $appName" else "On in $appName" }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (!muted) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_check),
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = word,
                style = MaterialTheme.typography.labelMedium,
                color = if (muted) scheme.onSurfaceVariant.copy(alpha = 0.65f) else scheme.onSurface,
                textDecoration = if (muted) TextDecoration.LineThrough else null
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollapsibleRuleGroup(
    title: String,
    subtitle: String,
    keywords: List<String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    inputValue: String,
    onInputChange: (String) -> Unit,
    placeholder: String,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    appScope: AppScopedWords? = null,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotionEnabled()

    CheroTonalGroup(
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                if (!expanded) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (appScope == null) {
                            "${keywords.size} words saved"
                        } else {
                            "${keywords.size} words in ${appScope.appName}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = ChipCornerShape,
                    color = scheme.surfaceContainerHigh
                ) {
                    Text(
                        text = keywords.size.toString(),
                        style = TabularNumberMedium,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    painter = painterResource(
                        if (expanded) R.drawable.ic_lucide_chevron_up else R.drawable.ic_lucide_chevron_down
                    ),
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) fadeIn() else fadeIn() + expandVertically(),
            exit = if (reducedMotion) fadeOut() else fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = inputValue,
                        onValueChange = onInputChange,
                        placeholder = {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        },
                        singleLine = true,
                        shape = ControlCornerShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = scheme.surface,
                            unfocusedContainerColor = scheme.surface,
                            focusedBorderColor = scheme.primary,
                            unfocusedBorderColor = scheme.outline,
                            focusedTextColor = scheme.onSurface,
                            unfocusedTextColor = scheme.onSurface,
                            cursorColor = scheme.primary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        onClick = onAdd,
                        enabled = inputValue.isNotBlank(),
                        shape = ControlCornerShape,
                        color = if (inputValue.isNotBlank()) scheme.primary else scheme.surfaceContainerHigh,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_plus),
                                contentDescription = "Add rule",
                                tint = if (inputValue.isNotBlank()) scheme.onPrimary else scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (appScope != null) {
                    AppScopedChips(appScope)
                } else if (keywords.isEmpty()) {
                    Text(
                        text = "No words added yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        keywords.forEach { kw ->
                            RemovableRuleChip(word = kw, onRemove = { onRemove(kw) })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppScopedChips(scope: AppScopedWords) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = "Only in ${scope.appName}",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = scheme.onSurface
    )
    Spacer(modifier = Modifier.height(6.dp))
    if (scope.appWords.isEmpty()) {
        Text(
            text = "None yet. Words you add above go here.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            scope.appWords.forEach { word ->
                RemovableRuleChip(word = word, onRemove = { scope.onRemoveAppWord(word) })
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    Text(
        text = "From all apps",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = scheme.onSurface
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = "Tap a word to turn it off in ${scope.appName} only.",
        style = MaterialTheme.typography.bodySmall,
        color = scheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(6.dp))
    if (scope.sharedWords.isEmpty()) {
        Text(
            text = "No all-apps words in this list.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            scope.sharedWords.forEach { word ->
                SharedRuleChip(
                    word = word,
                    muted = word.lowercase() in scope.mutedWords,
                    appName = scope.appName,
                    onToggle = { scope.onToggleShared(word) }
                )
            }
        }
    }
}
