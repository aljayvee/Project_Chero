package com.chero.autoswipe.ui

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroSurfaceHigh

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheroApp() {
    val context = LocalContext.current
    val settings by CheroRepository.settings.collectAsState()
    val runtime by CheroRepository.runtimeState.collectAsState()
    val logs by CheroRepository.logs.collectAsState()
    val capturedTexts by CheroRepository.capturedTexts.collectAsState()
    val skipBreakdown by CheroRepository.skipBreakdown.collectAsState()
    val neverSkipTeachRequest by CheroRepository.neverSkipTeachRequest.collectAsState()
    val sleepTimerEndsAtMs by CheroRepository.sleepTimerEndsAtMs.collectAsState()
    val hasCompletedOnboarding by CheroRepository.hasCompletedOnboarding.collectAsState()
    val hasAcceptedLegalTerms by CheroRepository.hasAcceptedLegalTerms.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var activitySegment by rememberSaveable { mutableIntStateOf(0) }
    var onboardingStage by remember {
        mutableStateOf(
            OnboardingTour.initialStage(
                hasAcceptedLegalTerms = hasAcceptedLegalTerms,
                hasCompletedOnboarding = hasCompletedOnboarding
            )
        )
    }

    val homeListState = rememberLazyListState()
    val inspectorListState = rememberLazyListState()
    val rulesListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()
    val targetRegistry = remember { OnboardingTargetRegistry() }

    // Synchronize tab, segment, and scroll position as the user steps through the tour
    LaunchedEffect(onboardingStage) {
        val step = (onboardingStage as? OnboardingStage.TourStep)?.let {
            OnboardingTour.steps.getOrNull(it.index)
        } ?: return@LaunchedEffect

        selectedTab = step.tabIndex
        step.activitySegment?.let { activitySegment = it }

        when (step.target) {
            OnboardingTarget.HOME_STATUS -> homeListState.animateScrollToItem(0)
            OnboardingTarget.HOME_OPTIONS -> {
                val optionsItemIndex = if (!runtime.serviceConnected) 3 else 2
                homeListState.animateScrollToItem(optionsItemIndex)
            }
            OnboardingTarget.ACTIVITY_TEACH -> inspectorListState.animateScrollToItem(1)
            OnboardingTarget.ACTIVITY_AD_WORDS -> rulesListState.animateScrollToItem(1)
            OnboardingTarget.SETTINGS_TIMING -> settingsListState.animateScrollToItem(1)
        }
    }

    // Opened from the pill's "Never skip…" after an undo: go straight to the captured screen text
    LaunchedEffect(neverSkipTeachRequest?.requestedAtMs) {
        if (neverSkipTeachRequest == null) return@LaunchedEffect
        selectedTab = 1
        activitySegment = 0
        inspectorListState.scrollToItem(1)
    }

    val replayTour: () -> Unit = {
        onboardingStage = OnboardingStage.Welcome
    }

    val acceptLegalTerms: () -> Unit = {
        CheroRepository.markLegalTermsAccepted()
        onboardingStage = OnboardingTour.afterLegalAccepted(hasCompletedOnboarding)
    }

    val finishOnboarding: (Boolean) -> Unit = { returnHome ->
        CheroRepository.markOnboardingCompleted()
        onboardingStage = OnboardingStage.Inactive
        if (returnHome) {
            selectedTab = 0
        }
    }

    val screenTitle = when (selectedTab) {
        0 -> "Chero"
        1 -> "Activity"
        else -> "Settings"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = CheroBg,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = screenTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = CheroInkPrimary
                        )
                    },
                    actions = {
                        if (selectedTab == 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                val shortModeLabel = when (settings.detectionMode) {
                                    com.chero.autoswipe.data.DetectionMode.SMART_AD_COUNTDOWN -> "Auto-Detect Ads"
                                    com.chero.autoswipe.data.DetectionMode.ADS_AND_EPISODES -> "Ads + Episodes"
                                    com.chero.autoswipe.data.DetectionMode.FIXED_TIMER -> "Timed Swipe"
                                }
                                Text(
                                    text = shortModeLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CheroInkSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                                IconButton(onClick = replayTour) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_lucide_circle_help),
                                        contentDescription = "Replay App Tour",
                                        tint = CheroInkSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = CheroBg,
                        titleContentColor = CheroInkPrimary
                    )
                )
            },
            bottomBar = {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = CheroOutline)
                    NavigationBar(
                        containerColor = CheroBg,
                        tonalElevation = 0.dp
                    ) {
                        val navItemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = CheroInkPrimary,
                            selectedTextColor = CheroInkPrimary,
                            indicatorColor = CheroSurfaceHigh,
                            unselectedIconColor = CheroInkSecondary,
                            unselectedTextColor = CheroInkSecondary
                        )
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_house),
                                    contentDescription = "Home",
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = { Text("Home", style = MaterialTheme.typography.labelMedium) },
                            colors = navItemColors
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_list_filter),
                                    contentDescription = "Activity",
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = { Text("Activity", style = MaterialTheme.typography.labelMedium) },
                            colors = navItemColors
                        )
                        NavigationBarItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_sliders_horizontal),
                                    contentDescription = "Settings",
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = { Text("Settings", style = MaterialTheme.typography.labelMedium) },
                            colors = navItemColors
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    0 -> HomeScreen(
                        context = context,
                        settings = settings,
                        runtime = runtime,
                        listState = homeListState,
                        targetRegistry = targetRegistry,
                        sleepTimerEndsAtMs = sleepTimerEndsAtMs,
                        onOpenBreakdown = {
                            selectedTab = 1
                            activitySegment = 0
                            coroutineScope.launch {
                                inspectorListState.animateScrollToItem(0)
                            }
                        }
                    )
                    1 -> RulesAndLogScreen(
                        settings = settings,
                        capturedTexts = capturedTexts,
                        neverSkipTeachRequest = neverSkipTeachRequest,
                        logs = logs,
                        skipBreakdown = skipBreakdown,
                        activeSegment = activitySegment,
                        onSegmentChange = { activitySegment = it },
                        inspectorListState = inspectorListState,
                        rulesListState = rulesListState,
                        targetRegistry = targetRegistry
                    )
                    2 -> SettingsScreen(
                        settings = settings,
                        runtime = runtime,
                        listState = settingsListState,
                        targetRegistry = targetRegistry,
                        onReplayTour = replayTour
                    )
                }
            }
        }

        // Hybrid onboarding overlay (Terms & Privacy -> Welcome intro -> 5-step live spotlight tour)
        when (val stage = onboardingStage) {
            OnboardingStage.Inactive -> Unit
            OnboardingStage.LegalConsent -> {
                OnboardingLegalOverlay(
                    onAccept = acceptLegalTerms,
                    onExitApp = { (context as? Activity)?.finish() }
                )
            }
            OnboardingStage.Welcome -> {
                OnboardingWelcomeOverlay(
                    onStartTour = { onboardingStage = OnboardingTour.startTour() },
                    onSkip = { finishOnboarding(false) }
                )
            }
            is OnboardingStage.TourStep -> {
                val spec = OnboardingTour.steps.getOrNull(stage.index)
                if (spec != null) {
                    OnboardingSpotlightOverlay(
                        stepIndex = stage.index,
                        totalSteps = OnboardingTour.steps.size,
                        stepSpec = spec,
                        targetRect = targetRegistry.get(spec.target),
                        onBack = {
                            val prev = OnboardingTour.previous(stage)
                            onboardingStage = prev
                        },
                        onNext = {
                            val next = OnboardingTour.next(stage)
                            if (next == OnboardingStage.Inactive) {
                                finishOnboarding(true)
                            } else {
                                onboardingStage = next
                            }
                        },
                        onSkip = { finishOnboarding(false) }
                    )
                }
            }
        }
    }
}
