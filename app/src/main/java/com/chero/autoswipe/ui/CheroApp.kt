package com.chero.autoswipe.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroRuntimeState
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import kotlinx.coroutines.launch

private data class TopNavDestination(
    val index: Int,
    val label: String,
    @DrawableRes val iconRes: Int
)

private val TopNavDestinations = listOf(
    TopNavDestination(0, "Home", R.drawable.ic_lucide_house),
    TopNavDestination(1, "Rules", R.drawable.ic_lucide_list_filter),
    TopNavDestination(2, "Activity", R.drawable.ic_lucide_activity)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheroApp() {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotionEnabled()

    val settings by CheroRepository.settings.collectAsState()
    val runtime by CheroRepository.runtimeState.collectAsState()
    val logs by CheroRepository.logs.collectAsState()
    val capturedTexts by CheroRepository.capturedTexts.collectAsState()
    val visualTargets by CheroRepository.visualTargets.collectAsState()
    val tapHeatPoints by CheroRepository.tapHeatPoints.collectAsState()
    val handGestureSessions by CheroRepository.handGestureSessions.collectAsState()
    val pendingVisualCapture by CheroRepository.pendingVisualCapture.collectAsState()
    val skipBreakdown by CheroRepository.skipBreakdown.collectAsState()
    val neverSkipTeachRequest by CheroRepository.neverSkipTeachRequest.collectAsState()
    val sleepTimerEndsAtMs by CheroRepository.sleepTimerEndsAtMs.collectAsState()
    val sleepTimerPresetMinutes by CheroRepository.sleepTimerPresetMinutes.collectAsState()
    val hasCompletedOnboarding by CheroRepository.hasCompletedOnboarding.collectAsState()
    val hasOpenedAppPermissions by CheroRepository.hasOpenedAppPermissions.collectAsState()
    val hasAcceptedLegalTerms by CheroRepository.hasAcceptedLegalTerms.collectAsState()
    val acceptedLegalVersion by CheroRepository.acceptedLegalVersion.collectAsState()

    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var rulesSegment by rememberSaveable { mutableIntStateOf(0) }
    // The settings page open as a sub-screen over the tabs, or null while a tab is showing
    var settingsPage by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var pendingSettingsJump by remember { mutableStateOf<SettingsSectionJump?>(null) }
    var showTargetAppPicker by rememberSaveable { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val settingsMenuInfo = rememberSettingsMenuInfo(settings)

    var onboardingStage by remember {
        mutableStateOf(
            OnboardingTour.initialStage(
                hasAcceptedLegalTerms = hasAcceptedLegalTerms,
                hasCompletedOnboarding = hasCompletedOnboarding
            )
        )
    }

    val homeListState = rememberLazyListState()
    val rulesTeachListState = rememberLazyListState()
    val rulesKeywordsListState = rememberLazyListState()
    val activityListState = rememberLazyListState()
    val targetRegistry = remember { OnboardingTargetRegistry() }

    val showSnackbar: (String, String?, (() -> Unit)?) -> Unit = { message, actionLabel, onAction ->
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = actionLabel != null,
                duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                onAction?.invoke()
            }
        }
    }

    val activeTourSteps = remember(runtime.serviceConnected) {
        OnboardingTour.stepsFor(runtime.serviceConnected)
    }

    // Synchronize tab, segment, and scroll position as the user steps through the tour
    LaunchedEffect(onboardingStage, activeTourSteps) {
        val step = (onboardingStage as? OnboardingStage.TourStep)?.let {
            activeTourSteps.getOrNull(it.index)
        } ?: return@LaunchedEffect

        settingsPage = null
        drawerState.close()
        selectedTab = step.tabIndex
        step.rulesSegment?.let { rulesSegment = it }

        when (step.target) {
            OnboardingTarget.HOME_STATUS -> homeListState.animateScrollToItem(0)
            OnboardingTarget.HOME_OPTIONS -> homeListState.animateScrollToItem(2)
            OnboardingTarget.RULES_TEACH -> rulesTeachListState.animateScrollToItem(0)
            OnboardingTarget.RULES_KEYWORDS -> rulesKeywordsListState.animateScrollToItem(1)
            // The settings gear button sits in the header, always in view
            OnboardingTarget.SETTINGS_CATEGORIES -> Unit
        }
    }

    // Opened from the pill's "Never skip..." after an undo: go straight to Rules -> Teach
    LaunchedEffect(neverSkipTeachRequest?.requestedAtMs) {
        if (neverSkipTeachRequest == null) return@LaunchedEffect
        settingsPage = null
        selectedTab = 1
        rulesSegment = 0
        rulesTeachListState.scrollToItem(0)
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
            settingsPage = null
            selectedTab = 0
        }
    }

    val openMenu: () -> Unit = {
        coroutineScope.launch { drawerState.open() }
    }

    // Opens a settings page as a sub-screen, optionally scrolled to one of its sections
    val openSettingsPage: (SettingsCategory, Int?) -> Unit = { category, sectionIndex ->
        settingsPage = category
        pendingSettingsJump = sectionIndex?.let { SettingsSectionJump(category, it, System.nanoTime()) }
        coroutineScope.launch { drawerState.close() }
    }

    // Back closes the menu first, then leaves the settings page for the tab underneath
    BackHandler(enabled = settingsPage != null && !drawerState.isOpen) {
        settingsPage = null
    }
    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 600.dp
        val windowWidth = maxWidth

        // The settings menu slides in over the whole app, "Chero" header included. It opens with
        // the settings button only, so sideways sliders never pull it open by accident; once
        // open, it can be dragged or tapped closed.
        val showBottomBar = settingsPage == null && !isWideLayout
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen,
            scrimColor = MaterialTheme.cheroSemanticColors.scrim,
            drawerContent = {
                SettingsMenuDrawerSheet(
                    activeCategory = settingsPage,
                    menuInfo = settingsMenuInfo,
                    availableWidth = windowWidth,
                    onSelectCategory = { category -> openSettingsPage(category, null) },
                    onSelectSection = { category, index -> openSettingsPage(category, index) },
                    onOpenTargetApps = {
                        showTargetAppPicker = true
                        coroutineScope.launch { drawerState.close() }
                    }
                )
            }
        ) {
            Scaffold(
                containerColor = scheme.background,
                contentWindowInsets = WindowInsets.navigationBars,
                snackbarHost = {
                    CheroSnackbarHost(
                        hostState = snackbarHostState,
                        // The bottom bar already sits above the system navigation bar
                        modifier = if (showBottomBar) Modifier else Modifier.navigationBarsPadding()
                    )
                },
                bottomBar = {
                    if (showBottomBar) {
                        CheroBottomNavigationBar(
                            selectedTab = selectedTab,
                            onSelectTab = { idx -> selectedTab = idx }
                        )
                    }
                },
                topBar = {
                    val page = settingsPage
                    if (page != null) {
                        SettingsSubScreenTopBar(
                            category = page,
                            onBack = { settingsPage = null },
                            // On wide screens the menu already stays open beside the page
                            onOpenMenu = if (isWideLayout) null else openMenu
                        )
                    } else {
                        CheroTopNavigationChrome(
                            selectedTab = selectedTab,
                            isWideLayout = isWideLayout,
                            onSelectTab = { idx -> selectedTab = idx },
                            onOpenMenu = openMenu,
                            menuButtonModifier = Modifier.onboardingTarget(
                                OnboardingTarget.SETTINGS_CATEGORIES,
                                targetRegistry
                            ),
                            onReplayTour = replayTour
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    AnimatedContent(
                        targetState = settingsPage,
                        // Moving between settings pages fades inside SettingsScreen instead
                        contentKey = { it != null },
                        transitionSpec = {
                            val duration = if (reducedMotion) 0 else 180
                            fadeIn(animationSpec = tween(duration)) togetherWith
                                fadeOut(animationSpec = tween(duration))
                        },
                        label = "settings_sub_screen_transition"
                    ) { page ->
                        if (page != null) {
                            SettingsSubScreenContent(
                                page = page,
                                isWideLayout = isWideLayout,
                                settings = settings,
                                runtime = runtime,
                                menuInfo = settingsMenuInfo,
                                pendingJump = pendingSettingsJump,
                                onJumpHandled = { handled ->
                                    if (pendingSettingsJump == handled) pendingSettingsJump = null
                                },
                                onSelectCategory = { category -> openSettingsPage(category, null) },
                                onSelectSection = { category, index -> openSettingsPage(category, index) },
                                onOpenTargetApps = { showTargetAppPicker = true },
                                onReplayTour = replayTour,
                                onShowSnackbar = showSnackbar
                            )
                        } else {
                            MainTabsContent(
                                selectedTab = selectedTab,
                                reducedMotion = reducedMotion,
                                home = {
                                    HomeScreen(
                                        context = context,
                                        settings = settings,
                                        runtime = runtime,
                                        hasOpenedAppPermissions = hasOpenedAppPermissions,
                                        onPermissionsOpened = { CheroRepository.markAppPermissionsOpened() },
                                        listState = homeListState,
                                        targetRegistry = targetRegistry,
                                        sleepTimerEndsAtMs = sleepTimerEndsAtMs,
                                        sleepTimerPresetMinutes = sleepTimerPresetMinutes,
                                        onShowMessage = { msg -> showSnackbar(msg, null, null) }
                                    )
                                },
                                rules = {
                                    RulesScreen(
                                        settings = settings,
                                        capturedTexts = capturedTexts,
                                        visualTargets = visualTargets,
                                        tapHeatPoints = tapHeatPoints,
                                        pendingVisualCapture = pendingVisualCapture,
                                        neverSkipTeachRequest = neverSkipTeachRequest,
                                        activeSegment = rulesSegment,
                                        onSegmentChange = { rulesSegment = it },
                                        teachListState = rulesTeachListState,
                                        keywordsListState = rulesKeywordsListState,
                                        targetRegistry = targetRegistry,
                                        onShowSnackbar = showSnackbar
                                    )
                                },
                                activity = {
                                    ActivityScreen(
                                        logs = logs,
                                        skipBreakdown = skipBreakdown,
                                        tapHeatPoints = tapHeatPoints,
                                        handGestureEnabled = settings.handGestureEnabled,
                                        handGestureSessions = handGestureSessions,
                                        listState = activityListState,
                                        onShowSnackbar = showSnackbar
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        if (showTargetAppPicker) {
            TargetAppPickerSheet(
                settings = settings,
                onDismiss = { showTargetAppPicker = false }
            )
        }
        // Hybrid onboarding overlay (Terms & Privacy -> Welcome intro -> 5-step live spotlight tour)
        when (val stage = onboardingStage) {
            OnboardingStage.Inactive -> Unit
            OnboardingStage.LegalConsent -> {
                OnboardingLegalOverlay(
                    isPolicyUpdate = acceptedLegalVersion > 0,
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
                val spec = activeTourSteps.getOrNull(stage.index)
                if (spec != null) {
                    OnboardingSpotlightOverlay(
                        stepIndex = stage.index,
                        totalSteps = activeTourSteps.size,
                        stepSpec = spec,
                        targetRect = targetRegistry.get(spec.target),
                        onBack = {
                            onboardingStage = OnboardingTour.previous(stage)
                        },
                        onNext = {
                            val next = OnboardingTour.next(stage, totalSteps = activeTourSteps.size)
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

@Composable
private fun CheroTopNavigationChrome(
    selectedTab: Int,
    isWideLayout: Boolean,
    onSelectTab: (Int) -> Unit,
    onOpenMenu: () -> Unit,
    menuButtonModifier: Modifier,
    onReplayTour: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            if (isWideLayout) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    AppTitleWithMenu(onOpenMenu = onOpenMenu, menuButtonModifier = menuButtonModifier)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TopNavDestinations.forEach { dest ->
                            TopNavButton(
                                destination = dest,
                                selected = selectedTab == dest.index,
                                compact = false,
                                onClick = { onSelectTab(dest.index) }
                            )
                        }
                    }
                    AppTourButton(onClick = onReplayTour)

                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    AppTitleWithMenu(onOpenMenu = onOpenMenu, menuButtonModifier = menuButtonModifier)
                    AppTourButton(onClick = onReplayTour)

                }
                // On phones, Home, Rules, and Activity sit in the bottom bar, within thumb reach
            }
            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
        }
    }
}

@Composable
private fun TopNavButton(
    destination: TopNavDestination,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val containerColor = if (selected) scheme.secondaryContainer else Color.Transparent
    val contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(
                horizontal = if (compact) 6.dp else 16.dp,
                vertical = 10.dp
            )
    ) {
        Text(
            text = destination.label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Bottom navigation for Home, Rules, and Activity on phones: within thumb reach for one-handed
 * use and for people with hand tremors.
 */
@Composable
private fun CheroBottomNavigationBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
        NavigationBar(
            containerColor = scheme.surface,
            tonalElevation = 0.dp
        ) {
            TopNavDestinations.forEach { dest ->
                NavigationBarItem(
                    selected = selectedTab == dest.index,
                    onClick = { onSelectTab(dest.index) },
                    icon = {
                        Icon(
                            painter = painterResource(dest.iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = {
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selectedTab == dest.index) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = scheme.onSecondaryContainer,
                        selectedTextColor = scheme.onSurface,
                        indicatorColor = scheme.secondaryContainer,
                        unselectedIconColor = scheme.onSurfaceVariant,
                        unselectedTextColor = scheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

/** Settings (gear) button followed by the app name, at the start of the main header. */
@Composable
private fun AppTitleWithMenu(
    onOpenMenu: () -> Unit,
    menuButtonModifier: Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onOpenMenu, modifier = menuButtonModifier) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_settings),
                contentDescription = "Settings",
                tint = scheme.onSurface,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "Chero",
            style = MaterialTheme.typography.headlineMedium,
            color = scheme.onSurface
        )
    }
}

/** Home, Rules, and Activity, cross-fading as the tab changes. */
@Composable
private fun MainTabsContent(
    selectedTab: Int,
    reducedMotion: Boolean,
    home: @Composable () -> Unit,
    rules: @Composable () -> Unit,
    activity: @Composable () -> Unit
) {
    AnimatedContent(
        targetState = selectedTab,
        transitionSpec = {
            val duration = if (reducedMotion) 0 else 180
            fadeIn(animationSpec = tween(duration)) togetherWith
                fadeOut(animationSpec = tween(duration))
        },
        label = "top_nav_tab_transition"
    ) { tab ->
        when (tab) {
            1 -> rules()
            2 -> activity()
            else -> home()
        }
    }
}

/**
 * A settings page shown as a sub-screen. On wide screens the settings menu stays open beside it;
 * on phones it is reached from the ☰ button in the sub-screen's header.
 */
@Composable
private fun SettingsSubScreenContent(
    page: SettingsCategory,
    isWideLayout: Boolean,
    settings: CheroSettings,
    runtime: CheroRuntimeState,
    menuInfo: SettingsMenuInfo,
    pendingJump: SettingsSectionJump?,
    onJumpHandled: (SettingsSectionJump) -> Unit,
    onSelectCategory: (SettingsCategory) -> Unit,
    onSelectSection: (SettingsCategory, Int) -> Unit,
    onOpenTargetApps: () -> Unit,
    onReplayTour: () -> Unit,
    onShowSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val screen: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier = modifier) {
            SettingsScreen(
                settings = settings,
                runtime = runtime,
                category = page,
                pendingJump = pendingJump,
                onJumpHandled = onJumpHandled,
                onReplayTour = onReplayTour,
                onShowSnackbar = onShowSnackbar
            )
        }
    }
    if (isWideLayout) {
        Row(modifier = Modifier.fillMaxSize()) {
            SettingsSidebar(
                activeCategory = page,
                menuInfo = menuInfo,
                onSelectCategory = onSelectCategory,
                onSelectSection = onSelectSection,
                onOpenTargetApps = onOpenTargetApps,
                modifier = Modifier
                    .width(SettingsSidebarPermanentWidth)
                    .fillMaxHeight()
                    .background(scheme.surface)
            )
            VerticalDivider(thickness = 1.dp, color = scheme.outlineVariant)
            screen(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        screen(Modifier.fillMaxSize())
    }
}

/** Labeled button that replays the app tour, so it isn't mistaken for help. */
@Composable
private fun AppTourButton(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Text(
            text = "App tour",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurfaceVariant
        )
    }
}