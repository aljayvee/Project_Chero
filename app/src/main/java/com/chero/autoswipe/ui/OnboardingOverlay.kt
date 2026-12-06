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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroOutlineStrong
import com.chero.autoswipe.ui.theme.CheroSurface
import com.chero.autoswipe.ui.theme.TabularNumberMedium
import kotlin.math.roundToInt

private val ScrimColor = Color(0x9E14161A)

@Composable
fun OnboardingLegalOverlay(
    onAccept: () -> Unit,
    onExitApp: () -> Unit
) {
    var isAccepted by rememberSaveable { mutableStateOf(false) }
    var activeDocument by remember { mutableStateOf<LegalDocumentType?>(null) }

    BackHandler(onBack = onExitApp)

    activeDocument?.let { doc ->
        LegalDocumentSheet(
            initialDocument = doc,
            onDismiss = { activeDocument = null }
        )
    }

    Surface(
        color = CheroBg,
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
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Terms and Privacy",
                    style = MaterialTheme.typography.headlineLarge,
                    color = CheroInkPrimary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Before setting up Chero, review how the app uses Accessibility and handles your data on your device.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = CheroInkSecondary
                )

                Spacer(modifier = Modifier.height(24.dp))

                CheroTonalGroup(
                    contentPadding = PaddingValues(18.dp)
                ) {
                    LegalContent.summaryPoints.forEachIndexed { index, (title, subtitle) ->
                        if (index > 0) {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                        WelcomeHighlightRow(
                            title = title,
                            subtitle = subtitle
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                LegalDocumentRow(
                    title = LegalDocumentType.TERMS.title,
                    subtitle = "App usage rules, Accessibility disclosure, and third-party terms",
                    onClick = { activeDocument = LegalDocumentType.TERMS }
                )
                HorizontalDivider(thickness = 1.dp, color = CheroOutline)
                LegalDocumentRow(
                    title = LegalDocumentType.PRIVACY.title,
                    subtitle = "Offline design, on-device OCR, and local storage details",
                    onClick = { activeDocument = LegalDocumentType.PRIVACY }
                )
            }

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            role = Role.Checkbox,
                            onClick = { isAccepted = !isAccepted }
                        )
                        .padding(vertical = 8.dp, horizontal = 2.dp)
                ) {
                    Checkbox(
                        checked = isAccepted,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = CheroInkPrimary,
                            uncheckedColor = CheroOutlineStrong,
                            checkmarkColor = CheroBg
                        )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "I agree to the Terms of Service and Privacy Policy",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = CheroInkPrimary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                CheroPrimaryButton(
                    text = "Continue",
                    trailingIconRes = R.drawable.ic_lucide_arrow_right,
                    enabled = isAccepted,
                    onClick = onAccept,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun OnboardingWelcomeOverlay(
    onStartTour: () -> Unit,
    onSkip: () -> Unit
) {
    BackHandler(onBack = onSkip)

    Surface(
        color = CheroBg,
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
                    color = CheroSurface,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_chevrons_up),
                            contentDescription = null,
                            tint = CheroInkPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = "Watch TikTok without touching your phone",
                    style = MaterialTheme.typography.headlineLarge,
                    color = CheroInkPrimary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Chero watches for ads and skips them automatically while your hands are busy. This quick 5-step tour takes about 30 seconds.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = CheroInkSecondary
                )

                Spacer(modifier = Modifier.height(28.dp))

                CheroTonalGroup(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)
                ) {
                    WelcomeHighlightRow(
                        title = "Skips ads automatically",
                        subtitle = "Waits for ad timers to finish and swipes to your next episode."
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    WelcomeHighlightRow(
                        title = "Built for chores",
                        subtitle = "Keeps your screen awake and gives you a small movable button over TikTok."
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    WelcomeHighlightRow(
                        title = "Easy to teach",
                        subtitle = "If an ad ever slips through, save its text in one tap."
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
    Row(verticalAlignment = Alignment.Top) {
        Surface(
            shape = ChipCornerShape,
            color = CheroBg,
            border = BorderStroke(1.dp, CheroOutline),
            modifier = Modifier
                .padding(top = 2.dp)
                .size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_check),
                    contentDescription = null,
                    tint = CheroInkPrimary,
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
                color = CheroInkPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = CheroInkSecondary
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
    BackHandler {
        if (stepIndex > 0) onBack() else onSkip()
    }

    val density = LocalDensity.current
    val padPx = with(density) { 8.dp.toPx() }
    val cornerPx = with(density) { 14.dp.toPx() }
    val strokePx = with(density) { 1.5.dp.toPx() }
    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()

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

        val animSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
        val animLeft by animateFloatAsState(rawCutout?.left ?: (screenW * 0.5f), animSpec, label = "cutL")
        val animTop by animateFloatAsState(rawCutout?.top ?: (screenH * 0.4f), animSpec, label = "cutT")
        val animRight by animateFloatAsState(rawCutout?.right ?: (screenW * 0.5f), animSpec, label = "cutR")
        val animBottom by animateFloatAsState(rawCutout?.bottom ?: (screenH * 0.4f), animSpec, label = "cutB")

        val hasCutout = rawCutout != null && (animRight - animLeft) > 8f && (animBottom - animTop) > 8f

        // 1. Visual dimmed scrim with clear spotlight cutout (zero pointer interception)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = ScrimColor)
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
                    color = CheroBg,
                    topLeft = topLeft,
                    size = size,
                    cornerRadius = radius,
                    style = Stroke(width = strokePx)
                )
            }
        }

        // 2. Live tap-through geometry: block stray taps strictly outside the cutout
        val noRipple = remember { MutableInteractionSource() }
        if (hasCutout) {
            val topH = animTop.roundToInt().coerceAtLeast(0)
            val bottomY = animBottom.roundToInt().coerceIn(0, constraints.maxHeight)
            val bottomH = (constraints.maxHeight - bottomY).coerceAtLeast(0)
            val midH = (bottomY - topH).coerceAtLeast(0)
            val leftW = animLeft.roundToInt().coerceAtLeast(0)
            val rightX = animRight.roundToInt().coerceIn(0, constraints.maxWidth)
            val rightW = (constraints.maxWidth - rightX).coerceAtLeast(0)

            // Top band
            if (topH > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { topH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
            // Bottom band
            if (bottomH > 0) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, bottomY) }
                        .fillMaxWidth()
                        .height(with(density) { bottomH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
            // Left band
            if (leftW > 0 && midH > 0) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, topH) }
                        .width(with(density) { leftW.toDp() })
                        .height(with(density) { midH.toDp() })
                        .clickable(interactionSource = noRipple, indication = null) {}
                )
            }
            // Right band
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

        // 3. Smart-positioned monochrome step card (docks in whichever half has more breathing room)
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
    val isLastStep = stepIndex == totalSteps - 1

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CheroBg,
        border = BorderStroke(1.dp, CheroOutline),
        shadowElevation = 6.dp,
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
                    color = CheroInkSecondary
                )
                TextButton(
                    onClick = onSkip,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Skip",
                        style = MaterialTheme.typography.labelLarge,
                        color = CheroInkSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 5-segment monochrome progress track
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
                            .background(if (idx <= stepIndex) CheroInkPrimary else CheroOutline)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stepSpec.title,
                style = MaterialTheme.typography.titleMedium,
                color = CheroInkPrimary
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = stepSpec.description,
                style = MaterialTheme.typography.bodyMedium,
                color = CheroInkSecondary
            )

            if (stepSpec.interactiveHint != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stepSpec.interactiveHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = CheroInkMuted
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
