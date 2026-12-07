package com.chero.autoswipe.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.chero.autoswipe.R
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/**
 * Mandatory first-run (and policy-update) consent: the user reads the full Terms of Service,
 * then the full Privacy Policy, each scrolled to the end. Only after reaching the end of both
 * does the agreement modal appear; there is no other way to accept.
 */
@Composable
fun OnboardingLegalOverlay(
    isPolicyUpdate: Boolean,
    onAccept: () -> Unit,
    onExitApp: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var progress by rememberSaveable(stateSaver = LegalReadingProgress.Saver) {
        mutableStateOf(LegalReadingProgress())
    }
    var showAgreement by rememberSaveable { mutableStateOf(false) }
    val termsScroll = rememberScrollState()
    val privacyScroll = rememberScrollState()

    val page = progress.page
    val onTerms = page == LegalDocumentType.TERMS
    val activeScroll = if (onTerms) termsScroll else privacyScroll
    val pageReadToEnd = if (onTerms) progress.termsReadToEnd else progress.privacyReadToEnd
    val endTolerancePx = with(density) { 24.dp.roundToPx() }

    BackHandler {
        if (onTerms) onExitApp() else progress = progress.backToTerms()
    }

    // Mark the open document as read once its end scrolls into view (or it fits on screen).
    // Reaching the end of the Privacy Policy, with the Terms already read, opens the agreement.
    LaunchedEffect(page) {
        snapshotFlow {
            LegalReadingProgress.hasReachedEnd(activeScroll.value, activeScroll.maxValue, endTolerancePx)
        }.first { it }
        val couldAgreeBefore = progress.canAgree
        progress = progress.markReadToEnd(page)
        if (!couldAgreeBefore && progress.canAgree) {
            showAgreement = true
        }
    }

    if (showAgreement) {
        LegalAgreementDialog(
            onAgree = {
                showAgreement = false
                onAccept()
            },
            onReadAgain = { showAgreement = false }
        )
    }

    Surface(
        color = scheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp)
            ) {
                Text(
                    text = if (onTerms) "Step 1 of 2" else "Step 2 of 2",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = scheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = LegalContent.POLICY_LABEL,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            LegalReadingProgressBar(
                fraction = legalReadFraction(
                    scrollValue = activeScroll.value,
                    maxScroll = activeScroll.maxValue,
                    readToEnd = pageReadToEnd
                )
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(activeScroll)
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                if (onTerms) {
                    Text(
                        text = if (isPolicyUpdate) {
                            "Chero's Terms of Service and Privacy Policy have changed. Read both to the end, then confirm you agree to keep using Chero."
                        } else {
                            "Before you set up Chero, read the Terms of Service and the Privacy Policy to the end. They explain how Chero uses Accessibility and the camera, and what stays on your phone."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    CheroTonalGroup(contentPadding = PaddingValues(18.dp)) {
                        LegalContent.summaryPoints.forEachIndexed { index, (title, subtitle) ->
                            if (index > 0) {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                            WelcomeHighlightRow(title = title, subtitle = subtitle)
                        }
                    }
                    Spacer(modifier = Modifier.height(28.dp))
                }

                LegalSectionsList(
                    sections = if (onTerms) LegalContent.termsSections else LegalContent.privacySections
                )

                Spacer(modifier = Modifier.height(28.dp))
                Text(
                    text = "End of the ${page.title}",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                if (onTerms) {
                    CheroPrimaryButton(
                        text = if (progress.termsReadToEnd) "Continue to Privacy Policy" else "Read to the end to continue",
                        trailingIconRes = if (progress.termsReadToEnd) R.drawable.ic_lucide_arrow_right else null,
                        enabled = progress.termsReadToEnd,
                        onClick = { progress = progress.openPrivacy() },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    CheroSecondaryButton(
                        text = "Back to Terms",
                        onClick = { progress = progress.backToTerms() },
                        modifier = Modifier.weight(1f)
                    )
                    CheroPrimaryButton(
                        text = if (progress.canAgree) "Review and agree" else "Read to the end",
                        enabled = progress.canAgree,
                        onClick = { showAgreement = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun legalReadFraction(scrollValue: Int, maxScroll: Int, readToEnd: Boolean): Float = when {
    readToEnd -> 1f
    maxScroll == Int.MAX_VALUE || maxScroll <= 0 -> 0f
    else -> (scrollValue.toFloat() / maxScroll).coerceIn(0f, 1f)
}

@Composable
private fun LegalReadingProgressBar(fraction: Float) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(scheme.surfaceContainerHigh)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(3.dp)
                .background(scheme.primary)
        )
    }
}

@Composable
private fun LegalAgreementDialog(
    onAgree: () -> Unit,
    onReadAgain: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var confirmedRead by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onReadAgain,
        properties = DialogProperties(dismissOnClickOutside = false),
        shape = RoundedCornerShape(16.dp),
        containerColor = scheme.surfaceContainerHigh,
        title = {
            Text(
                text = "Agree to the Terms and Privacy Policy?",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface
            )
        },
        text = {
            Column {
                Text(
                    text = "You've reached the end of both documents (${LegalContent.POLICY_LABEL}). You need to agree to them to use Chero.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            role = Role.Checkbox,
                            onClick = { confirmedRead = !confirmedRead }
                        )
                        .padding(vertical = 6.dp, horizontal = 2.dp)
                ) {
                    Checkbox(
                        checked = confirmedRead,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = scheme.primary,
                            uncheckedColor = scheme.outline,
                            checkmarkColor = scheme.onPrimary
                        )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "I have read and agree to the Terms of Service and Privacy Policy",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onReadAgain) {
                Text(
                    text = "Read again",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree, enabled = confirmedRead) {
                Text(
                    text = "Agree and continue",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (confirmedRead) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.65f)
                )
            }
        }
    )
}

@Composable
fun OnboardingWelcomeOverlay(
    onStartTour: () -> Unit,
    onSkip: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    BackHandler(onBack = onSkip)

    Surface(
        color = scheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = ContainerCornerShape,
                    color = scheme.secondaryContainer,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_chevrons_up),
                            contentDescription = null,
                            tint = scheme.onSecondaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = "Watch short videos without touching your phone",
                    style = MaterialTheme.typography.headlineLarge,
                    color = scheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Chero skips ads, advances finished drama episodes, and responds to hand waves across your favorite video apps. This quick 5-step tour takes about 30 seconds.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(28.dp))

                CheroTonalGroup(
                    contentPadding = PaddingValues(18.dp)
                ) {
                    WelcomeHighlightRow(
                        title = "Skips ads & advances episodes",
                        subtitle = "Waits out ad timers, taps Skip buttons, and moves to the next episode automatically."
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    WelcomeHighlightRow(
                        title = "Wave control & bedtime timer",
                        subtitle = "Wave over the top bezel to swipe hands-free, or set a sleep timer before bed."
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    WelcomeHighlightRow(
                        title = "Teachable & 100% on-device",
                        subtitle = "Save new ad phrases or icon-only Skip buttons in one tap. Nothing leaves your phone."
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            CheroPrimaryButton(
                text = "Start Quick Tour",
                trailingIconRes = R.drawable.ic_lucide_arrow_right,
                onClick = onStartTour,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            CheroSecondaryButton(
                text = "Skip for now",
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun WelcomeHighlightRow(
    title: String,
    subtitle: String
) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Surface(
            shape = ChipCornerShape,
            color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier
                .padding(top = 2.dp)
                .size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_check),
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun OnboardingSpotlightOverlay(
    stepIndex: Int,
    totalSteps: Int,
    stepSpec: OnboardingStepSpec,
    targetRect: Rect?,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val reducedMotion = rememberReducedMotionEnabled()

    BackHandler {
        if (stepIndex > 0) onBack() else onSkip()
    }

    val density = LocalDensity.current
    val padPx = with(density) { 8.dp.toPx() }
    val cornerPx = with(density) { 14.dp.toPx() }
    val strokePx = with(density) { 1.5.dp.toPx() }
    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    val cutoutBorderColor = scheme.primary

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val safeTop = statusBarTopPx + with(density) { 4.dp.toPx() }
        val safeBottom = (screenH - navBarBottomPx - with(density) { 4.dp.toPx() }).coerceAtLeast(safeTop + 1f)

        val rawCutout = targetRect?.let { r ->
            val l = (r.left - padPx).coerceIn(0f, screenW)
            val t = (r.top - padPx).coerceIn(safeTop, safeBottom)
            val ri = (r.right + padPx).coerceIn(l, screenW)
            val b = (r.bottom + padPx).coerceIn(t, safeBottom)
            if (ri - l > 4f && b - t > 4f) Rect(l, t, ri, b) else null
        }

        val animSpec = tween<Float>(
            durationMillis = if (reducedMotion) 0 else 220,
            easing = FastOutSlowInEasing
        )
        val animLeft by animateFloatAsState(rawCutout?.left ?: (screenW * 0.5f), animSpec, label = "cutL")
        val animTop by animateFloatAsState(rawCutout?.top ?: (screenH * 0.4f), animSpec, label = "cutT")
        val animRight by animateFloatAsState(rawCutout?.right ?: (screenW * 0.5f), animSpec, label = "cutR")
        val animBottom by animateFloatAsState(rawCutout?.bottom ?: (screenH * 0.4f), animSpec, label = "cutB")

        val hasCutout = rawCutout != null && (animRight - animLeft) > 8f && (animBottom - animTop) > 8f

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = semantic.scrim)
            if (hasCutout) {
                val topLeft = Offset(animLeft, animTop)
                val size = Size(animRight - animLeft, animBottom - animTop)
                val radius = CornerRadius(cornerPx, cornerPx)
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = topLeft,
                    size = size,
                    cornerRadius = radius,
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = cutoutBorderColor,
                    topLeft = topLeft,
                    size = size,
                    cornerRadius = radius,
                    style = Stroke(width = strokePx)
                )
            }
        }

        val noRipple = remember { MutableInteractionSource() }
        if (hasCutout) {
            val topH = animTop.roundToInt().coerceAtLeast(0)
            val bottomY = animBottom.roundToInt().coerceIn(0, constraints.maxHeight)
            val bottomH = (constraints.maxHeight - bottomY).coerceAtLeast(0)
            val midH = (bottomY - topH).coerceAtLeast(0)
            val leftW = animLeft.roundToInt().coerceAtLeast(0)
            val rightX = animRight.roundToInt().coerceIn(0, constraints.maxWidth)
            val rightW = (constraints.maxWidth - rightX).coerceAtLeast(0)

            if (topH > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { topH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
            if (bottomH > 0) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, bottomY) }
                        .fillMaxWidth()
                        .height(with(density) { bottomH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
            if (leftW > 0 && midH > 0) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, topH) }
                        .width(with(density) { leftW.toDp() })
                        .height(with(density) { midH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
            if (rightW > 0 && midH > 0) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(rightX, topH) }
                        .width(with(density) { rightW.toDp() })
                        .height(with(density) { midH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = noRipple, indication = null) {}
            )
        }

        val spaceBelow = if (rawCutout != null) (safeBottom - rawCutout.bottom) else screenH
        val spaceAbove = if (rawCutout != null) (rawCutout.top - safeTop) else 0f
        val placeAtTop = rawCutout != null && spaceAbove > spaceBelow && spaceBelow < with(density) { 260.dp.toPx() }

        Box(
            contentAlignment = if (placeAtTop) Alignment.TopCenter else Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            OnboardingStepCard(
                stepIndex = stepIndex,
                totalSteps = totalSteps,
                stepSpec = stepSpec,
                onBack = onBack,
                onNext = onNext,
                onSkip = onSkip
            )
        }
    }
}

@Composable
private fun OnboardingStepCard(
    stepIndex: Int,
    totalSteps: Int,
    stepSpec: OnboardingStepSpec,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isLastStep = stepIndex == totalSteps - 1

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Step ${stepIndex + 1} of $totalSteps",
                    style = TabularNumberMedium,
                    color = scheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onSkip,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Skip",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                repeat(totalSteps) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (idx <= stepIndex) scheme.primary else scheme.outlineVariant)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stepSpec.title,
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = stepSpec.description,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )

            if (stepSpec.interactiveHint != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stepSpec.interactiveHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (stepIndex > 0) {
                    CheroSecondaryButton(
                        text = "Back",
                        leadingIconRes = R.drawable.ic_lucide_arrow_left,
                        onClick = onBack,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                CheroPrimaryButton(
                    text = if (isLastStep) "Finish Tour" else "Next",
                    leadingIconRes = if (isLastStep) R.drawable.ic_lucide_check else null,
                    trailingIconRes = if (isLastStep) null else R.drawable.ic_lucide_arrow_right,
                    onClick = onNext,
                    modifier = Modifier.weight(if (stepIndex > 0) 1.3f else 1f)
                )
            }
        }
    }
}
