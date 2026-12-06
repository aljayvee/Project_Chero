package com.chero.autoswipe.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppRuleProfile
import com.chero.autoswipe.data.AppRuleProfiles
import com.chero.autoswipe.data.CapturedTextItem
import com.chero.autoswipe.data.CheroLogEntry
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.NeverSkipTeachRequest
import com.chero.autoswipe.data.RulePackPayload
import com.chero.autoswipe.data.RuleListKind
import com.chero.autoswipe.data.RulePackSerializer
import com.chero.autoswipe.data.SkipBreakdownSnapshot
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.engine.NeverSkipSuggestions
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroOutlineStrong
import com.chero.autoswipe.ui.theme.CheroSurface
import com.chero.autoswipe.ui.theme.CheroSurfaceHigh
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.TabularTimestampStyle
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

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
fun RulesAndLogScreen(
    settings: CheroSettings,
    capturedTexts: List<CapturedTextItem>,
    logs: List<CheroLogEntry>,
    skipBreakdown: SkipBreakdownSnapshot = SkipBreakdownSnapshot(),
    neverSkipTeachRequest: NeverSkipTeachRequest? = null,
    activeSegment: Int,
    onSegmentChange: (Int) -> Unit,
    inspectorListState: LazyListState = rememberLazyListState(),
    rulesListState: LazyListState = rememberLazyListState(),
    targetRegistry: OnboardingTargetRegistry? = null
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Pinned 2-segment control directly under header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(CheroBg)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            CheroSegmentedControl(
                options = listOf("Recent Activity", "Rules"),
                selectedIndex = activeSegment,
                onSelect = onSegmentChange
            )
        }

        if (activeSegment == 0) {
            InspectorAndLogSegment(
                settings = settings,
                capturedTexts = capturedTexts,
                logs = logs,
                skipBreakdown = skipBreakdown,
                neverSkipTeachRequest = neverSkipTeachRequest,
                listState = inspectorListState,
                targetRegistry = targetRegistry
            )
        } else {
            KeywordRulesSegment(
                settings = settings,
                listState = rulesListState,
                targetRegistry = targetRegistry
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InspectorAndLogSegment(
    settings: CheroSettings,
    capturedTexts: List<CapturedTextItem>,
    logs: List<CheroLogEntry>,
    skipBreakdown: SkipBreakdownSnapshot,
    neverSkipTeachRequest: NeverSkipTeachRequest?,
    listState: LazyListState,
    targetRegistry: OnboardingTargetRegistry?
) {
    val context = LocalContext.current
    val neverSkipSuggestions = remember(capturedTexts, settings, neverSkipTeachRequest) {
        if (neverSkipTeachRequest == null) emptyList()
        else NeverSkipSuggestions.suggest(capturedTexts, settings)
    }
    // Suggestions the user added in this teach session stay visible (as applied) until Done
    val addedSuggestions = remember(neverSkipTeachRequest?.requestedAtMs) { mutableStateListOf<String>() }
    // Fixed per visit; good enough to tell today's entries from ones kept since an earlier day
    val nowMs = remember(logs) { System.currentTimeMillis() }
    val visibleLogs = logs.take(40)
    val firstEarlierLogId = visibleLogs.firstOrNull { it.isFromEarlierSession }?.id

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Real local 7-day & trigger-type skip breakdown
        item {
            SkipBreakdownSection(breakdown = skipBreakdown)
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onboardingTarget(OnboardingTarget.ACTIVITY_TEACH, targetRegistry)
            ) {
                CheroSectionHeader(
                    title = "Teach Chero a new ad",
                    topSpacing = 22.dp,
                    bottomSpacing = 10.dp
                )
                if (neverSkipTeachRequest != null) {
                    NeverSkipTeachBanner(
                        request = neverSkipTeachRequest,
                        suggestions = (addedSuggestions + neverSkipSuggestions).distinct(),
                        appliedSuggestions = addedSuggestions,
                        onProtect = { text ->
                            CheroRepository.addNeverSkipKeyword(text)
                            if (text !in addedSuggestions) addedSuggestions.add(text)
                            Toast.makeText(context, "Protected \"$text\" with Never skip", Toast.LENGTH_SHORT).show()
                        },
                        onUnprotect = { text ->
                            CheroRepository.removeNeverSkipKeyword(text.trim().lowercase())
                            addedSuggestions.remove(text)
                        },
                        onDone = { CheroRepository.clearNeverSkipTeach() }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                if (capturedTexts.isEmpty()) {
                    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_scan_text),
                                contentDescription = null,
                                tint = CheroInkSecondary,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "No ad text saved yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CheroInkPrimary
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "If an ad is not skipped, open the floating button in TikTok and tap Save Ad Text. Words from that screen will appear here so you can teach Chero in one tap.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CheroInkSecondary
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Pick how Chero should handle each text from TikTok. Green means a rule is applied:",
                        style = MaterialTheme.typography.bodySmall,
                        color = CheroInkSecondary,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }
        }

        if (capturedTexts.isNotEmpty()) {
            items(capturedTexts.take(18)) { item ->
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

                CheroTonalGroup(
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Text(
                        text = item.text,
                        style = MaterialTheme.typography.titleSmall,
                        color = CheroInkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (metaLabel.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = metaLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = CheroInkSecondary,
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
                            if (chosen.value == currentChoice) {
                                val sameMsg = when (chosen.value) {
                                    TeachRuleChoice.NONE -> "Not using \"${item.text}\" as an ad rule"
                                    TeachRuleChoice.SKIP_BUTTON -> "Already using Tap to skip for \"${item.text}\""
                                    TeachRuleChoice.INSTANT_SKIP -> "Already using Skip right away for \"${item.text}\""
                                    TeachRuleChoice.AD_FINISHED -> "Already using Ad is done for \"${item.text}\""
                                    TeachRuleChoice.MARK_AS_AD -> "Already using Mark as ad for \"${item.text}\""
                                    TeachRuleChoice.EPISODE_END -> "Already using Episode ended for \"${item.text}\""
                                    TeachRuleChoice.NEVER_SKIP -> "Already protecting \"${item.text}\" with Never skip"
                                }
                                Toast.makeText(context, sameMsg, Toast.LENGTH_SHORT).show()
                                return@CheroDropdownField
                            }

                            // Keep one active rule per captured text so the selected dropdown item is authoritative
                            if (isSkipApplied) CheroRepository.removeSkipButtonKeyword(skipRule)
                            if (isInstantApplied) CheroRepository.removeInstantAdBadge(item.text)
                            if (isReadyApplied) CheroRepository.removeReadyKeyword(item.text)
                            if (isAdApplied) CheroRepository.removeAdKeyword(item.text)
                            if (isEpisodeEndApplied) {
                                CheroRepository.removeEpisodeEndKeyword(item.text)
                                CheroRepository.removeEpisodeEndKeyword(skipRule)
                            }
                            if (isNeverSkipApplied) CheroRepository.removeNeverSkipKeyword(item.text)

                            val toastMessage = when (chosen.value) {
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
                            Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }

        // Recent Activity
        item {
            CheroSectionHeader(
                title = "Recent activity",
                topSpacing = 24.dp,
                bottomSpacing = 10.dp,
                trailing = if (logs.isNotEmpty()) {
                    {
                        TextButton(
                            onClick = { CheroRepository.clearLogs() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_trash_2),
                                contentDescription = null,
                                tint = CheroInkSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelMedium,
                                color = CheroInkSecondary
                            )
                        }
                    }
                } else {
                    null
                }
            )
        }

        if (logs.isEmpty()) {
            item {
                Text(
                    text = "Skipped ads and status updates will show up here while you watch TikTok.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CheroInkSecondary
                )
            }
        } else {
            items(visibleLogs, key = { it.id }) { entry ->
                if (entry.id == firstEarlierLogId) {
                    Text(
                        text = "Before Chero restarted",
                        style = MaterialTheme.typography.labelMedium,
                        color = CheroInkMuted,
                        modifier = Modifier.padding(
                            top = if (entry == visibleLogs.first()) 0.dp else 10.dp,
                            bottom = 8.dp,
                            start = 4.dp
                        )
                    )
                }
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(ControlCornerShape)
                        .background(if (entry.isSwipeEvent) CheroSurface else CheroBg)
                        .padding(
                            horizontal = if (entry.isSwipeEvent) 12.dp else 4.dp,
                            vertical = if (entry.isSwipeEvent) 10.dp else 6.dp
                        )
                ) {
                    if (entry.isSwipeEvent) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp, end = 8.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(CheroInkPrimary)
                        )
                    }
                    Text(
                        text = LogTimeFormat.format(entry.timestampMs, nowMs),
                        style = TabularTimestampStyle,
                        color = if (entry.isSwipeEvent) CheroInkPrimary else CheroInkMuted
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = entry.message,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (entry.isSwipeEvent) FontWeight.Medium else FontWeight.Normal,
                        color = CheroInkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * Shown after "Never skip…" on the floating pill: explains why Chero skipped the video by mistake
 * and offers the safest captured texts as one-tap Never-skip words.
 */
@Composable
private fun NeverSkipTeachBanner(
    request: NeverSkipTeachRequest,
    suggestions: List<String>,
    appliedSuggestions: List<String>,
    onProtect: (String) -> Unit,
    onUnprotect: (String) -> Unit,
    onDone: () -> Unit
) {
    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        Text(
            text = "Stop skipping this show",
            style = MaterialTheme.typography.titleSmall,
            color = CheroInkPrimary
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "Chero skipped it because: ${request.skipReason}.",
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (suggestions.isNotEmpty()) {
                "Tap a word that only appears on your show, like the creator's @name. Chero will never skip a screen that shows it."
            } else {
                "Pick a word below that only appears on your show, like its title or the creator's @name, and set it to Never skip."
            },
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary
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
private fun SkipBreakdownSection(breakdown: SkipBreakdownSnapshot) {
    val weekTotal = breakdown.last7Days.sumOf { it.count }
    val maxDayCount = (breakdown.last7Days.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    val todayIso = remember { LocalDate.now().toString() }

    CheroSectionHeader(
        title = "Skip breakdown",
        topSpacing = 12.dp,
        bottomSpacing = 10.dp,
        trailing = {
            Text(
                text = "$weekTotal this week",
                style = TabularNumberMedium,
                color = CheroInkSecondary
            )
        }
    )

    CheroTonalGroup(contentPadding = PaddingValues(16.dp)) {
        // Real 7-day monochrome bar strip
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth()
        ) {
            breakdown.last7Days.forEach { day ->
                val dayLabel = remember(day.dateIso, todayIso) {
                    if (day.dateIso == todayIso) {
                        "Today"
                    } else {
                        try {
                            LocalDate.parse(day.dateIso)
                                .dayOfWeek
                                .getDisplayName(TextStyle.SHORT, Locale.getDefault())
                                .take(3)
                        } catch (_: Throwable) {
                            day.dateIso.takeLast(2)
                        }
                    }
                }
                val fillFraction = if (day.count == 0) 0f else (day.count.toFloat() / maxDayCount.toFloat()).coerceIn(0.14f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = day.count.toString(),
                        style = TabularTimestampStyle,
                        color = if (day.count > 0) CheroInkPrimary else CheroInkMuted,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(CheroSurfaceHigh)
                    ) {
                        if (day.count > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((54f * fillFraction).dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(CheroInkPrimary)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (day.dateIso == todayIso) CheroInkPrimary else CheroInkSecondary,
                        fontWeight = if (day.dateIso == todayIso) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CheroOutline)
        )
        Spacer(modifier = Modifier.height(12.dp))

        // Real trigger-type breakdown row
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TriggerStatItem("Timer", breakdown.countdownCount, Modifier.weight(1f))
            TriggerStatItem("Instant", breakdown.instantAdCount, Modifier.weight(1f))
            TriggerStatItem("Skip tap", breakdown.skipButtonCount, Modifier.weight(1f))
            TriggerStatItem("Episode", breakdown.episodeEndCount, Modifier.weight(1f))
            TriggerStatItem("Other", breakdown.manualOrWaveCount + breakdown.fixedTimerCount, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TriggerStatItem(
    label: String,
    count: Int,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Text(
            text = count.toString(),
            style = TabularNumberMedium,
            color = CheroInkPrimary,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = CheroInkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun KeywordRulesSegment(
    settings: CheroSettings,
    listState: LazyListState,
    targetRegistry: OnboardingTargetRegistry?
) {
    val context = LocalContext.current
    val ruleInputs = remember { mutableStateMapOf<RuleListKind, String>() }

    // "" = rules for all apps; otherwise a profile key from AppRuleProfiles.profileKeyFor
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
            Toast.makeText(context, "Saved rule backup file", Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            Toast.makeText(context, "Could not save backup file", Toast.LENGTH_SHORT).show()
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
                Toast.makeText(context, err.message ?: "Invalid rule backup file", Toast.LENGTH_LONG).show()
            }
        } catch (_: Throwable) {
            Toast.makeText(context, "Could not read backup file", Toast.LENGTH_SHORT).show()
        }
    }

    if (showPresetsSheet) {
        RegionalPresetsSheet(onDismiss = { showPresetsSheet = false })
    }

    confirmResetAppKey?.let { key ->
        val name = appChoices.firstOrNull { it.key == key }?.label ?: AppRuleProfiles.labelFor(key)
        AlertDialog(
            onDismissRequest = { confirmResetAppKey = null },
            title = { Text("Reset $name rules?") },
            text = {
                Text("$name will use the same words as all apps again. Words you added only for $name are removed.")
            },
            confirmButton = {
                TextButton(onClick = {
                    CheroRepository.clearAppRules(key)
                    confirmResetAppKey = null
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetAppKey = null }) { Text("Cancel") }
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
                val msg = if (mode == com.chero.autoswipe.data.RuleImportMode.MERGE) {
                    "Merged ${summary.appliedCount} new words"
                } else {
                    "Restored ${summary.appliedCount} words from backup"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Regional language presets + JSON backup / restore, then the per-app picker.
        // Both live in item 0 so the onboarding tour's item indexes stay the same.
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CheroTonalGroup(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = "Language packs & backup",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = CheroInkPrimary
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "Add regional ad words in one tap or back up your rules as a local file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CheroInkSecondary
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
                        onRemoveAppWord = { CheroRepository.removeAppRuleWord(activeAppKey, spec.kind, it) },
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
                        if (appScope == null) {
                            addGlobalRuleWord(spec.kind, input)
                        } else {
                            CheroRepository.addAppRuleWord(activeAppKey, spec.kind, input)
                        }
                        ruleInputs[spec.kind] = ""
                    },
                    onRemove = { removeGlobalRuleWord(spec.kind, it) },
                    appScope = appScope,
                    modifier = if (index == 0) {
                        Modifier.onboardingTarget(OnboardingTarget.ACTIVITY_AD_WORDS, targetRegistry)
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

/** The six rule lists, in the order the Rules tab shows them (the onboarding tour relies on it). */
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

/** One entry per app (TikTok variants share one), plus apps that still have saved rules. */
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

/** One rule list as seen from a single app. */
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
    val selectedName = choices.firstOrNull { it.key == selectedKey }?.label
    CheroTonalGroup(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Rules for",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = CheroInkPrimary
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = if (selectedName == null) {
                "Words below apply in every app. Pick an app to give it its own words."
            } else {
                "Words you add now work only in $selectedName. Tap an all-apps word to turn it off there."
            },
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary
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
                    color = CheroInkPrimary
                )
            }
        }
    }
}

@Composable
private fun RuleAppChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = ChipCornerShape,
        color = if (selected) CheroInkPrimary else CheroBg,
        border = if (selected) null else BorderStroke(1.dp, CheroOutline),
        modifier = Modifier.heightIn(min = 40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) CheroBg else CheroInkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun RemovableRuleChip(word: String, onRemove: () -> Unit) {
    Surface(
        onClick = onRemove,
        shape = ChipCornerShape,
        color = CheroBg,
        border = BorderStroke(1.dp, CheroOutline),
        modifier = Modifier.heightIn(min = 36.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = word,
                style = MaterialTheme.typography.labelMedium,
                color = CheroInkPrimary
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_lucide_x),
                contentDescription = "Remove $word",
                tint = CheroInkSecondary,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

/** An all-apps word inside one app: tap to switch it off (struck through) or back on. */
@Composable
private fun SharedRuleChip(word: String, muted: Boolean, appName: String, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = ChipCornerShape,
        color = if (muted) CheroSurfaceHigh else CheroBg,
        border = BorderStroke(1.dp, if (muted) CheroOutline else CheroOutlineStrong),
        modifier = Modifier
            .heightIn(min = 36.dp)
            .semantics { stateDescription = if (muted) "Off in $appName" else "On in $appName" }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            if (!muted) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_check),
                    contentDescription = null,
                    tint = CheroInkSecondary,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = word,
                style = MaterialTheme.typography.labelMedium,
                color = if (muted) CheroInkMuted else CheroInkPrimary,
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
                    color = CheroInkPrimary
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
                        color = CheroInkSecondary
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = ChipCornerShape,
                    color = CheroSurfaceHigh
                ) {
                    Text(
                        text = keywords.size.toString(),
                        style = TabularNumberMedium,
                        color = CheroInkPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    painter = painterResource(
                        if (expanded) R.drawable.ic_lucide_chevron_up else R.drawable.ic_lucide_chevron_down
                    ),
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = CheroInkSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = CheroInkSecondary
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
                                color = CheroInkMuted
                            )
                        },
                        singleLine = true,
                        shape = ControlCornerShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = CheroBg,
                            unfocusedContainerColor = CheroBg,
                            focusedBorderColor = CheroInkPrimary,
                            unfocusedBorderColor = CheroOutlineStrong,
                            focusedTextColor = CheroInkPrimary,
                            unfocusedTextColor = CheroInkPrimary,
                            cursorColor = CheroInkPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        onClick = onAdd,
                        enabled = inputValue.isNotBlank(),
                        shape = ControlCornerShape,
                        color = if (inputValue.isNotBlank()) CheroInkPrimary else CheroOutline,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_plus),
                                contentDescription = "Add rule",
                                tint = if (inputValue.isNotBlank()) CheroBg else CheroInkMuted,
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
                        color = CheroInkMuted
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
    Text(
        text = "Only in ${scope.appName}",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = CheroInkPrimary
    )
    Spacer(modifier = Modifier.height(6.dp))
    if (scope.appWords.isEmpty()) {
        Text(
            text = "None yet. Words you add above go here.",
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkMuted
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
        color = CheroInkPrimary
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = "Tap a word to turn it off in ${scope.appName} only.",
        style = MaterialTheme.typography.bodySmall,
        color = CheroInkSecondary
    )
    Spacer(modifier = Modifier.height(6.dp))
    if (scope.sharedWords.isEmpty()) {
        Text(
            text = "No all-apps words in this list.",
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkMuted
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
