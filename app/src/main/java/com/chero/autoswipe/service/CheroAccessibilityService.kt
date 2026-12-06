package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.chero.autoswipe.MainActivity
import com.chero.autoswipe.data.AppRuleProfiles
import com.chero.autoswipe.data.CapturedTextItem
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.engine.AdCountdownStateMachine
import com.chero.autoswipe.engine.EngineAction
import com.chero.autoswipe.engine.EngineDecision
import com.chero.autoswipe.engine.OcrCadence
import com.chero.autoswipe.engine.ScreenObservation
import com.chero.autoswipe.engine.SleepTimerPolicy
import com.chero.autoswipe.engine.UndoCandidate
import com.chero.autoswipe.engine.UndoSwipePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CheroAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "Chero"
        private const val EVENT_DEBOUNCE_MS = 280L
        private const val ACTIVE_HEARTBEAT_MS = 650L

        @Volatile
        private var instance: CheroAccessibilityService? = null

        fun isRunning(): Boolean = instance != null

        fun requestManualSwipe(): Boolean {
            val svc = instance ?: return false
            svc.performManualSwipe()
            return true
        }

        fun requestCaptureScreenText(): Boolean {
            val svc = instance ?: return false
            svc.captureCurrentScreenTexts()
            return true
        }

        fun notifyMemoryTrim(level: Int) {
            instance?.handleMemoryTrim(level)
        }
    }

    // Single-threaded background worker serializes all IPC tree walks and state machine transitions
    // so the Main thread & floating overlay never stutter.
    private val scanDispatcher: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CheroScanWorker").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val workerScope = CoroutineScope(SupervisorJob() + scanDispatcher)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val stateMachine = AdCountdownStateMachine()
    private val ocrScanner = OcrFallbackScanner()
    private val videoFrameSampler = VideoFrameSampler()
    private var memoryProfile: DeviceMemoryProfile = DeviceMemoryProfile.BUDGET_4GB
    private val scanInProgress = AtomicBoolean(false)
    private val scanRequestedWhileBusy = AtomicBoolean(false)
    private val pendingUserScroll = AtomicBoolean(false)

    private var audioManager: AudioManager? = null
    private val adAudioMuter = AdAudioMuter { audioManager }
    private var overlayManager: FloatingOverlayManager? = null
    private var proximityWaveController: ProximityWaveController? = null
    private var heartbeatJob: Job? = null
    private var precisionWakeupJob: Job? = null
    private var ocrIdleUnloadJob: Job? = null
    private var screenReceiverRegistered = false
    private var accessibilityButtonCallback: AccessibilityButtonController.AccessibilityButtonCallback? = null
    private var accessibilityButtonAvailable = false

    @Volatile
    private var isScreenInteractive: Boolean = true

    @Volatile
    private var lastEventScanMs: Long = 0L

    @Volatile
    private var lastKnownPackage: String = ""

    @Volatile
    private var lastUserTapMs: Long = 0L

    @Volatile
    private var lastSelfGestureMs: Long = 0L

    // Most recent automatic swipe-up the user can still undo from the pill (main thread only)
    @Volatile
    private var undoCandidate: UndoCandidate? = null

    // "Never skip…" offer that follows a successful undo (main thread only)
    @Volatile
    private var neverSkipOffer: NeverSkipOffer? = null

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    adAudioMuter.restoreIfMuted()
                    stopActivePolling()
                    proximityWaveController?.stop()
                    cancelIdleOcrUnload()
                    ocrScanner.releaseModel()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    syncProximityWaveListener(CheroRepository.settings.value)
                    requestBackgroundScan(allowOcr = false)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        CheroRepository.init(applicationContext)
        memoryProfile = DeviceMemoryProfile.forContext(this)
        instance = this

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        registerScreenReceiver()

        overlayManager = FloatingOverlayManager(
            context = this,
            onTogglePause = {
                CheroRepository.toggleMonitoring()
                val enabled = CheroRepository.settings.value.monitoringEnabled
                CheroRepository.appendLog(if (enabled) "Resumed from quick menu" else "Paused from quick menu")
                requestBackgroundScan(allowOcr = false)
            },
            onToggleAutoNextEpisode = {
                val nextMode = CheroRepository.toggleEpisodeAutoNextMode()
                val msg = if (nextMode == DetectionMode.ADS_AND_EPISODES) {
                    "Auto-Next Episode ON"
                } else {
                    "Auto-Next Episode OFF (Ads only)"
                }
                CheroRepository.appendLog(msg)
                overlayManager?.showToast(msg)
                requestBackgroundScan(allowOcr = false)
            },
            onSwipeNow = { performManualSwipe() },
            onLaunchTikTok = { launchPreferredTargetApp() },
            onCaptureScreenText = { captureCurrentScreenTexts() },
            onPositionChanged = { x, y -> CheroRepository.savePillPosition(x, y) },
            onUndoLastSwipe = { performUndoLastSwipe() },
            onNeverSkipThis = { performNeverSkipTeach() }
        )

        proximityWaveController = ProximityWaveController(
            context = this,
            onSingleWave = {
                val currentSettings = CheroRepository.settings.value
                if (isScreenInteractive && isPackageTargeted(lastKnownPackage, currentSettings)) {
                    performWaveSwipe()
                }
            },
            onDoubleWave = {
                val currentSettings = CheroRepository.settings.value
                if (isScreenInteractive && isPackageTargeted(lastKnownPackage, currentSettings)) {
                    CheroRepository.toggleMonitoring()
                    val nowEnabled = CheroRepository.settings.value.monitoringEnabled
                    val msg = if (nowEnabled) "Resumed by hand wave" else "Paused by hand wave"
                    CheroRepository.appendLog(msg)
                    overlayManager?.showToast(msg)
                    requestBackgroundScan(allowOcr = false)
                }
            }
        )

        setupAccessibilityButton()

        CheroRepository.updateRuntimeState {
            it.copy(
                serviceConnected = true,
                phase = EnginePhase.WAITING_FOR_APP,
                statusDetail = "Open TikTok and watch hands-free."
            )
        }
        CheroRepository.appendLog("Chero Accessibility Service connected")

        // Observe settings changes to refresh overlay visibility, keep-awake, and polling state immediately
        mainScope.launch {
            CheroRepository.settings.collectLatest { settings ->
                overlayManager?.update(CheroRepository.runtimeState.value, settings)
                syncProximityWaveListener(settings)
                if (!settings.ocrFallbackEnabled) {
                    cancelIdleOcrUnload()
                    ocrScanner.releaseModel()
                }
                if (!settings.muteVideoAds) {
                    adAudioMuter.restoreIfMuted()
                }
                if (!settings.monitoringEnabled) {
                    adAudioMuter.restoreIfMuted()
                    stopActivePolling()
                    cancelIdleOcrUnload()
                    ocrScanner.releaseModel()
                    workerScope.launch {
                        stateMachine.reset(EnginePhase.PAUSED)
                    }
                    CheroRepository.updateRuntimeState {
                        it.copy(
                            phase = EnginePhase.PAUSED,
                            remainingSeconds = null,
                            statusDetail = "Tap Resume whenever you want Chero to skip ads again.",
                            isAdMuted = false
                        )
                    }
                    overlayManager?.update(CheroRepository.runtimeState.value, settings)
                } else {
                    requestBackgroundScan(allowOcr = false)
                }
            }
        }

        // Sleep timer: re-check the wall clock at most every 30s, so a timer that ran out while
        // the phone deep-slept is noticed (and treated as stale) soon after it wakes up
        mainScope.launch {
            CheroRepository.sleepTimerEndsAtMs.collectLatest { endsAt ->
                while (true) {
                    val waitMs = SleepTimerPolicy.nextCheckDelayMs(endsAt, System.currentTimeMillis())
                        ?: return@collectLatest
                    if (waitMs <= 0L) {
                        fireSleepTimer(endsAt)
                        return@collectLatest
                    }
                    delay(waitMs)
                }
            }
        }

        requestBackgroundScan(allowOcr = false)
    }

    private fun fireSleepTimer(endsAtMs: Long) {
        val now = System.currentTimeMillis()
        val settings = CheroRepository.settings.value
        val overdueMs = now - endsAtMs
        CheroRepository.cancelSleepTimer(log = false)

        val outcome = SleepTimerPolicy.outcome(
            overdueMs = overdueMs,
            monitoringEnabled = settings.monitoringEnabled,
            lockScreenEnabled = settings.sleepTimerLocksScreen,
            lockSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P,
            screenInteractive = isScreenInteractive,
            inTargetApp = isPackageTargeted(lastKnownPackage, settings)
        )

        if (!outcome.pauseMonitoring && !outcome.lockScreen) {
            CheroRepository.appendLog(
                if (overdueMs > SleepTimerPolicy.STALE_AFTER_MS) {
                    "Sleep timer ran out while the phone was asleep"
                } else {
                    "Sleep timer ended (Chero was already paused)"
                }
            )
            return
        }

        if (outcome.pauseMonitoring) {
            // The settings observer stops scanning and releases "Keep screen on"
            CheroRepository.updateSettings { it.copy(monitoringEnabled = false) }
            CheroRepository.appendLog("Sleep timer ended: Chero paused")
        }

        var locked = false
        if (outcome.lockScreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locked = try {
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            } catch (_: Throwable) {
                false
            }
            CheroRepository.appendLog(if (locked) "Sleep timer locked the screen" else "Sleep timer could not lock the screen")
        }
        if (!locked) {
            overlayManager?.showToast("Sleep timer: Chero paused")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !isScreenInteractive) return

        val pkg = event.packageName?.toString().orEmpty()
        val isWindowSwitch = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (pkg.isNotEmpty() && pkg != packageName) {
            lastKnownPackage = pkg
        }

        val settings = CheroRepository.settings.value
        if (!settings.monitoringEnabled) return

        // Fast-path battery saver: when outside target apps and this isn't a window switch, skip work
        if (!isWindowSwitch && !isPackageTargeted(lastKnownPackage, settings)) {
            return
        }

        val now = System.currentTimeMillis()
        val isFromSelfGesture = (now - lastSelfGestureMs) in 0L..800L
        if (!isFromSelfGesture && pkg != packageName) {
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                lastUserTapMs = now
            } else if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                pendingUserScroll.set(true)
                // The user moved on by themselves, so "go back one video" no longer means what it says
                if (UndoSwipePolicy.shouldInvalidateOnUserScroll(undoCandidate, now)) {
                    undoCandidate = null
                    overlayManager?.clearOffer(PillOffer.UNDO)
                }
                val teachOffer = neverSkipOffer
                if (teachOffer != null && UndoSwipePolicy.isPastSelfScrollGrace(teachOffer.offeredAtMs, now)) {
                    neverSkipOffer = null
                    overlayManager?.clearOffer(PillOffer.NEVER_SKIP)
                }
            }
        }

        if (!isWindowSwitch && now - lastEventScanMs < EVENT_DEBOUNCE_MS) return
        lastEventScanMs = now
        requestBackgroundScan(allowOcr = false)
    }

    override fun onInterrupt() {
        CheroRepository.appendLog("Accessibility service interrupted")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        handleMemoryTrim(level)
    }

    override fun onDestroy() {
        instance = null
        adAudioMuter.restoreIfMuted()
        CheroRepository.flushLogs()
        unregisterScreenReceiver()
        stopActivePolling()
        cancelIdleOcrUnload()
        accessibilityButtonCallback?.let { cb ->
            try {
                accessibilityButtonController.unregisterAccessibilityButtonCallback(cb)
            } catch (_: Throwable) {
            }
        }
        accessibilityButtonCallback = null
        proximityWaveController?.stop()
        proximityWaveController = null
        overlayManager?.destroy()
        overlayManager = null
        ocrScanner.close()
        videoFrameSampler.close()
        mainScope.cancel()
        workerScope.cancel()
        scanDispatcher.close()
        CheroRepository.updateRuntimeState {
            it.copy(
                serviceConnected = false,
                accessibilityButtonActive = false,
                phase = EnginePhase.SERVICE_OFF,
                remainingSeconds = null,
                statusDetail = "Auto-swipe is turned off."
            )
        }
        super.onDestroy()
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenStateReceiver, filter)
            screenReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: Throwable) {
        }
        screenReceiverRegistered = false
    }

    private fun isPackageTargeted(pkg: String, settings: CheroSettings): Boolean {
        return settings.allowAnyAppForTesting || (pkg.isNotEmpty() && settings.targetPackages.contains(pkg))
    }

    /**
     * Conflated background scan trigger: if a tree walk is already running, marks one follow-up scan
     * rather than queuing dozens of redundant accessibility events.
     */
    private fun requestBackgroundScan(allowOcr: Boolean) {
        if (!isScreenInteractive) return
        if (!scanInProgress.compareAndSet(false, true)) {
            scanRequestedWhileBusy.set(true)
            return
        }

        workerScope.launch {
            try {
                var currentAllowOcr = allowOcr
                do {
                    scanRequestedWhileBusy.set(false)
                    runSingleAccessibilityScan(allowOcr = currentAllowOcr)
                    currentAllowOcr = false
                } while (scanRequestedWhileBusy.get() && isActive && isScreenInteractive)
            } finally {
                scanInProgress.set(false)
            }
        }
    }

    private fun runSingleAccessibilityScan(allowOcr: Boolean) {
        val settings = CheroRepository.settings.value
        if (!settings.monitoringEnabled || !isScreenInteractive) {
            stopActivePolling()
            return
        }

        val extracted = AccessibilityTreeExtractor.extract(this, forCapture = false)
        val activePkg = extracted.activePackage.ifEmpty { lastKnownPackage }
        if (activePkg.isNotEmpty() && activePkg != packageName) {
            lastKnownPackage = activePkg
        }
        val inTarget = isPackageTargeted(activePkg, settings)
        if (inTarget && activePkg.isNotEmpty() && settings.targetPackages.contains(activePkg)) {
            CheroRepository.setLastActiveTargetPackage(activePkg)
        }
        val resolvedAppLabel = if (inTarget && activePkg.isNotEmpty()) {
            TargetAppCatalog.resolveAppLabel(this, activePkg)
        } else {
            TargetAppCatalog.resolvePrimaryTargetApp(this, settings)?.label ?: "target app"
        }

        val now = System.currentTimeMillis()
        val audioActive = try {
            audioManager?.isMusicActive
        } catch (_: Throwable) {
            null
        }
        val userScrolled = pendingUserScroll.getAndSet(false)
        // This app's own words, minus the all-apps words switched off for it
        val ruleSettings = AppRuleProfiles.effectiveSettings(settings, activePkg)
        val configuredProfile = TargetAppCatalog.resolveConfiguredProfile(activePkg, settings)
        val decision = stateMachine.onObservation(
            obs = ScreenObservation(
                timestampMs = now,
                packageName = activePkg,
                texts = extracted.texts,
                source = "Accessibility",
                nodes = extracted.nodes,
                isKeyboardVisible = extracted.isKeyboardVisible,
                hasFocusedEditableNode = extracted.hasFocusedEditableNode,
                activeAppLabel = resolvedAppLabel,
                isAudioActive = audioActive,
                lastUserTapMs = lastUserTapMs,
                userScrolledSinceLastScan = userScrolled,
                configuredAppProfile = configuredProfile
            ),
            settings = ruleSettings
        )

        applyDecision(decision, activePkg, "Accessibility", ruleSettings)
        syncProximityWaveListener(settings)

        // Battery-saving idle sleep (GKD pattern): only keep the heartbeat running while actively inside a target app
        if (decision.phase == EnginePhase.WAITING_FOR_APP) {
            adAudioMuter.restoreIfMuted()
            stopActivePolling()
            scheduleIdleOcrUnload()
        } else if (decision.phase == EnginePhase.PAUSED) {
            adAudioMuter.restoreIfMuted()
            stopActivePolling()
            cancelIdleOcrUnload()
            ocrScanner.releaseModel()
        } else {
            cancelIdleOcrUnload()
            ensureHeartbeatRunning()
        }

        // Precision one-shot wakeup for settling / disappearance-debounce so actions fire with zero heartbeat lag
        schedulePrecisionWakeup(decision.nextWakeupDelayMs)

        // Lightweight Android 11+ visual frame sample for episode freeze/loop backup (zero ML Kit overhead)
        if (allowOcr && decision.shouldRequestVisualFrame && videoFrameSampler.isSupported()) {
            videoFrameSampler.requestSample(
                service = this,
                profile = memoryProfile,
                onResult = { frame ->
                    workerScope.launch {
                        if (!isScreenInteractive) return@launch
                        val currentSettings = AppRuleProfiles.effectiveSettings(
                            CheroRepository.settings.value,
                            lastKnownPackage
                        )
                        val currentLabel = TargetAppCatalog.resolveAppLabel(
                            this@CheroAccessibilityService,
                            lastKnownPackage
                        )
                        val liveAudio = try {
                            audioManager?.isMusicActive
                        } catch (_: Throwable) {
                            null
                        }
                        val visualDecision = stateMachine.onObservation(
                            obs = ScreenObservation(
                                timestampMs = frame.timestampMs,
                                packageName = lastKnownPackage,
                                texts = emptyList(),
                                source = "VisualFrame",
                                activeAppLabel = currentLabel,
                                isAudioActive = liveAudio,
                                lastUserTapMs = lastUserTapMs,
                                userScrolledSinceLastScan = pendingUserScroll.getAndSet(false),
                                frameFingerprint = frame,
                                configuredAppProfile = TargetAppCatalog.resolveConfiguredProfile(lastKnownPackage, currentSettings)
                            ),
                            settings = currentSettings
                        )
                        applyDecision(visualDecision, lastKnownPackage, "Visual", currentSettings)
                        schedulePrecisionWakeup(visualDecision.nextWakeupDelayMs)
                    }
                }
            )
        }

        // If Accessibility tree did not see the ad timer and Visual OCR Fallback is enabled (Android 11+),
        // run a throttled on-device OCR backup scan, excluding Chero's own floating pill bounds!
        val shouldTryOcrNow = decision.shouldRequestOcrFallback &&
            ocrScanner.isSupported() &&
            (allowOcr || decision.fastOcrRequested)

        if (shouldTryOcrNow) {
            ocrScanner.requestScan(
                service = this,
                cadence = decision.ocrCadence,
                profile = memoryProfile,
                forceImmediate = false,
                excludeRect = overlayManager?.getOverlayScreenBounds(),
                onResult = { ocrLines ->
                    workerScope.launch {
                        if (!isScreenInteractive) return@launch
                        val currentSettings = AppRuleProfiles.effectiveSettings(
                            CheroRepository.settings.value,
                            lastKnownPackage
                        )
                        val currentLabel = TargetAppCatalog.resolveAppLabel(
                            this@CheroAccessibilityService,
                            lastKnownPackage
                        )
                        val ocrDecision = stateMachine.onObservation(
                            obs = ScreenObservation(
                                timestampMs = System.currentTimeMillis(),
                                packageName = lastKnownPackage,
                                texts = ocrLines,
                                source = "OCR",
                                activeAppLabel = currentLabel,
                                configuredAppProfile = TargetAppCatalog.resolveConfiguredProfile(lastKnownPackage, currentSettings)
                            ),
                            settings = currentSettings
                        )
                        applyDecision(ocrDecision, lastKnownPackage, "OCR", currentSettings)
                        schedulePrecisionWakeup(ocrDecision.nextWakeupDelayMs)
                    }
                }
            )
        }
    }

    private fun ensureHeartbeatRunning() {
        mainScope.launch {
            if (heartbeatJob?.isActive == true || !isScreenInteractive) return@launch
            heartbeatJob = mainScope.launch {
                while (isActive && isScreenInteractive) {
                    delay(ACTIVE_HEARTBEAT_MS)
                    val settings = CheroRepository.settings.value
                    if (!settings.monitoringEnabled || !isPackageTargeted(lastKnownPackage, settings)) {
                        break
                    }
                    requestBackgroundScan(allowOcr = true)
                }
                heartbeatJob = null
            }
        }
    }

    private fun schedulePrecisionWakeup(delayMs: Long?) {
        mainScope.launch {
            precisionWakeupJob?.cancel()
            precisionWakeupJob = null
            if (delayMs == null || delayMs <= 0L || !isScreenInteractive) return@launch
            precisionWakeupJob = mainScope.launch {
                delay(delayMs.coerceAtMost(5000L))
                if (isActive && isScreenInteractive) {
                    requestBackgroundScan(allowOcr = false)
                }
            }
        }
    }

    private fun stopActivePolling() {
        mainScope.launch {
            heartbeatJob?.cancel()
            heartbeatJob = null
            precisionWakeupJob?.cancel()
            precisionWakeupJob = null
        }
    }

    private fun scheduleIdleOcrUnload() {
        if (!ocrScanner.isModelLoaded()) return
        mainScope.launch {
            if (ocrIdleUnloadJob?.isActive == true) return@launch
            ocrIdleUnloadJob = mainScope.launch {
                delay(memoryProfile.ocrIdleUnloadDelayMs)
                val phase = CheroRepository.runtimeState.value.phase
                if (phase == EnginePhase.WAITING_FOR_APP || phase == EnginePhase.PAUSED || !isScreenInteractive) {
                    ocrScanner.releaseModel()
                }
                ocrIdleUnloadJob = null
            }
        }
    }

    private fun cancelIdleOcrUnload() {
        mainScope.launch {
            ocrIdleUnloadJob?.cancel()
            ocrIdleUnloadJob = null
        }
    }

    @Suppress("DEPRECATION")
    private fun handleMemoryTrim(level: Int) {
        val settings = CheroRepository.settings.value
        val runtime = CheroRepository.runtimeState.value
        val inTargetApp = isPackageTargeted(lastKnownPackage, settings) &&
            runtime.phase != EnginePhase.WAITING_FOR_APP &&
            runtime.phase != EnginePhase.PAUSED

        when (level) {
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                if (!inTargetApp) {
                    ocrScanner.releaseModel()
                }
            }
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                val alreadyCooling = ocrScanner.isInLowMemoryCooldown()
                val released = ocrScanner.releaseModel(cooldownMs = memoryProfile.lowMemoryOcrCooldownMs)
                videoFrameSampler.applyLowMemoryCooldown(memoryProfile.lowMemoryOcrCooldownMs)
                if (released && !alreadyCooling) {
                    val cooldownSec = (memoryProfile.lowMemoryOcrCooldownMs / 1000L).toInt()
                    CheroRepository.appendLog(
                        "Low memory detected: paused visual OCR for ${cooldownSec}s (standard ad detection active)"
                    )
                }
                if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level == ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                    level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
                ) {
                    CheroRepository.trimTransientMemory(maxLogs = 15, clearCaptured = false)
                }
            }
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
                if (!inTargetApp || (memoryProfile.isBudgetRamDevice && !FloatingPillPolicy.isActiveAdPhase(runtime.phase))) {
                    ocrScanner.releaseModel()
                }
            }
        }
    }

    private fun applyDecision(
        decision: EngineDecision,
        activePackage: String,
        source: String,
        settings: CheroSettings
    ) {
        decision.logMessage?.let { CheroRepository.appendLog(it) }

        val mutedNow = adAudioMuter.sync(decision.shouldMuteAdAudio && settings.muteVideoAds)

        CheroRepository.updateRuntimeState {
            it.copy(
                serviceConnected = true,
                phase = decision.phase,
                activePackage = activePackage,
                remainingSeconds = decision.remainingSeconds,
                statusDetail = decision.statusDetail,
                lastScanSource = source,
                isEpisodeActionPending = decision.isEpisodeAction,
                activeAppProfile = decision.effectiveAppProfile,
                isAdMuted = mutedNow
            )
        }
        overlayManager?.update(CheroRepository.runtimeState.value, settings)

        when (decision.action) {
            EngineAction.SWIPE_UP -> {
                val reason = decision.swipeReason ?: "Ad countdown finished"
                val triggerType = decision.triggerType ?: SkipTriggerType.COUNTDOWN
                lastSelfGestureMs = System.currentTimeMillis()
                mainScope.launch {
                    SwipeGestureExecutor.performSwipeUp(this@CheroAccessibilityService, settings) { success ->
                        if (success) {
                            CheroRepository.recordSwipe(reason, triggerType)
                            offerUndo(reason, triggerType, activePackage)
                        } else {
                            CheroRepository.appendLog("Swipe gesture was cancelled by system")
                        }
                        overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)
                    }
                }
            }
            EngineAction.TAP_TARGET -> {
                val target = decision.tapTarget ?: return
                val reason = decision.swipeReason ?: "Skip button tapped"
                val triggerType = decision.triggerType ?: SkipTriggerType.SKIP_BUTTON
                lastSelfGestureMs = System.currentTimeMillis()
                mainScope.launch {
                    SwipeGestureExecutor.performTap(
                        service = this@CheroAccessibilityService,
                        x = target.centerX.toFloat(),
                        y = target.centerY.toFloat(),
                        settings = settings
                    ) { success ->
                        if (success) {
                            CheroRepository.recordSwipe(reason, triggerType)
                        } else {
                            CheroRepository.appendLog("Tap gesture was cancelled by system")
                        }
                        overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)
                    }
                }
            }
            EngineAction.NONE -> Unit
        }
    }

    private fun setupAccessibilityButton() {
        val controller = try {
            accessibilityButtonController
        } catch (_: Throwable) {
            null
        } ?: return

        accessibilityButtonAvailable = try {
            controller.isAccessibilityButtonAvailable || isConfiguredAsAccessibilityButtonTarget()
        } catch (_: Throwable) {
            isConfiguredAsAccessibilityButtonTarget()
        }
        CheroRepository.updateRuntimeState {
            it.copy(accessibilityButtonActive = accessibilityButtonAvailable)
        }
        overlayManager?.setAccessibilityButtonAvailable(
            available = accessibilityButtonAvailable,
            runtime = CheroRepository.runtimeState.value,
            settings = CheroRepository.settings.value
        )

        val callback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController?) {
                Log.d(TAG, "Accessibility floating button clicked")
                if (!accessibilityButtonAvailable) {
                    accessibilityButtonAvailable = true
                    CheroRepository.updateRuntimeState {
                        it.copy(accessibilityButtonActive = true)
                    }
                    overlayManager?.setAccessibilityButtonAvailable(
                        available = true,
                        runtime = CheroRepository.runtimeState.value,
                        settings = CheroRepository.settings.value
                    )
                }
                overlayManager?.toggleQuickActionMenu(
                    runtime = CheroRepository.runtimeState.value,
                    settings = CheroRepository.settings.value
                )
            }

            override fun onAvailabilityChanged(
                controller: AccessibilityButtonController?,
                available: Boolean
            ) {
                val effectiveAvailable = available || isConfiguredAsAccessibilityButtonTarget()
                Log.d(TAG, "Accessibility button availability changed: $available (effective=$effectiveAvailable)")
                accessibilityButtonAvailable = effectiveAvailable
                CheroRepository.updateRuntimeState {
                    it.copy(accessibilityButtonActive = effectiveAvailable)
                }
                overlayManager?.setAccessibilityButtonAvailable(
                    available = effectiveAvailable,
                    runtime = CheroRepository.runtimeState.value,
                    settings = CheroRepository.settings.value
                )
            }
        }

        accessibilityButtonCallback = callback
        try {
            controller.registerAccessibilityButtonCallback(callback)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register accessibility button callback", t)
        }
    }

    private fun isConfiguredAsAccessibilityButtonTarget(): Boolean {
        return try {
            val targets = Settings.Secure.getString(contentResolver, "accessibility_button_targets").orEmpty()
            targets.contains(packageName)
        } catch (_: Throwable) {
            false
        }
    }

    private fun syncProximityWaveListener(settings: CheroSettings) {
        val shouldListen = settings.proximityWaveEnabled &&
            isScreenInteractive &&
            isPackageTargeted(lastKnownPackage, settings)
        mainScope.launch {
            proximityWaveController?.setActive(shouldListen)
        }
    }

    private fun launchPreferredTargetApp() {
        val settings = CheroRepository.settings.value
        val launched = TargetAppCatalog.launchTargetApp(this, settings)
        if (launched != null) {
            CheroRepository.appendLog("Launched ${launched.label} (${launched.packageName})")
        } else {
            overlayManager?.showToast("No selected target app installed")
        }
    }

    private fun offerUndo(reason: String, triggerType: SkipTriggerType, activePackage: String) {
        if (!UndoSwipePolicy.isUndoableTrigger(triggerType) || activePackage.isEmpty()) return
        val now = System.currentTimeMillis()
        // Our own swipe's trailing scroll events must not count as the user scrolling
        lastSelfGestureMs = now
        undoCandidate = UndoCandidate(
            swipedAtMs = now,
            reason = reason,
            triggerType = triggerType,
            packageName = activePackage
        )
        neverSkipOffer = null
        overlayManager?.offer(PillOffer.UNDO, UndoSwipePolicy.UNDO_WINDOW_MS)
    }

    private fun performUndoLastSwipe() {
        val candidate = undoCandidate
        val now = System.currentTimeMillis()
        undoCandidate = null
        overlayManager?.clearOffer(PillOffer.UNDO)
        if (candidate == null || !UndoSwipePolicy.canUndo(candidate, now, lastKnownPackage)) {
            overlayManager?.showToast("Too late to undo")
            return
        }

        // Hold first, so the engine cannot act on this video while we swipe back to it
        workerScope.launch { stateMachine.holdAfterUndo(now) }
        CheroRepository.updateRuntimeState {
            it.copy(
                phase = EnginePhase.USER_INTERACTING,
                remainingSeconds = null,
                statusDetail = "Holding after undo - swipe to move on",
                isEpisodeActionPending = false
            )
        }
        overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)

        val settings = CheroRepository.settings.value
        lastSelfGestureMs = now
        SwipeGestureExecutor.performSwipeDown(this, settings) { success ->
            lastSelfGestureMs = System.currentTimeMillis()
            if (success) {
                CheroRepository.appendLog("Undid skip (${candidate.reason}); holding until you swipe")
                overlayManager?.showToast("Went back. Chero waits until you swipe.")
                // Next, offer to stop this mistake from happening again
                neverSkipOffer = NeverSkipOffer(skipReason = candidate.reason, offeredAtMs = lastSelfGestureMs)
                overlayManager?.offer(PillOffer.NEVER_SKIP, UndoSwipePolicy.NEVER_SKIP_OFFER_MS)
            } else {
                CheroRepository.appendLog("Undo swipe was cancelled by system")
                overlayManager?.showToast("Couldn't go back")
                workerScope.launch { stateMachine.releaseUndoHold() }
            }
            requestBackgroundScan(allowOcr = false)
        }
    }

    private fun performWaveSwipe() {
        val settings = CheroRepository.settings.value
        lastSelfGestureMs = System.currentTimeMillis()
        SwipeGestureExecutor.performSwipeUp(this, settings) { success ->
            if (success) {
                CheroRepository.recordSwipe("Hand wave swipe", SkipTriggerType.MANUAL_OR_WAVE)
            }
        }
    }

    private fun performManualSwipe() {
        val settings = CheroRepository.settings.value
        lastSelfGestureMs = System.currentTimeMillis()
        SwipeGestureExecutor.performSwipeUp(this, settings) { success ->
            if (success) {
                CheroRepository.recordSwipe("Manual test swipe", SkipTriggerType.MANUAL_OR_WAVE)
            } else {
                overlayManager?.showToast("Swipe cancelled")
            }
        }
    }

    private fun captureCurrentScreenTexts(onSaved: (() -> Unit)? = null) {
        workerScope.launch {
            val extracted = AccessibilityTreeExtractor.extract(this@CheroAccessibilityService, forCapture = true)
            val now = System.currentTimeMillis()
            val capturedItems = ArrayList<CapturedTextItem>()

            for (node in extracted.nodes) {
                val label = node.text.ifEmpty {
                    node.viewId?.substringAfterLast("/") ?: ""
                }
                if (label.isNotEmpty()) {
                    capturedItems.add(
                        CapturedTextItem(
                            text = label,
                            source = "Accessibility",
                            capturedAtMs = now,
                            viewId = node.viewId,
                            isClickable = node.isClickable
                        )
                    )
                }
            }
            // Ensure any standalone text not already represented in nodes is also included
            val seenLower = capturedItems.map { it.text.lowercase() }.toHashSet()
            for (t in extracted.texts) {
                if (seenLower.add(t.lowercase())) {
                    capturedItems.add(CapturedTextItem(text = t, source = "Accessibility", capturedAtMs = now))
                }
            }

            if (ocrScanner.isSupported()) {
                overlayManager?.showToast("Saving screen text...")
                ocrScanner.requestScan(
                    service = this@CheroAccessibilityService,
                    cadence = OcrCadence.FAST_FINAL,
                    profile = memoryProfile,
                    forceImmediate = true,
                    excludeRect = overlayManager?.getOverlayScreenBounds(),
                    onResult = { ocrLines ->
                        val allItems = ArrayList(capturedItems)
                        for (line in ocrLines) {
                            allItems.add(CapturedTextItem(text = line, source = "OCR", capturedAtMs = System.currentTimeMillis()))
                        }
                        val srcLabel = if (ocrLines.isNotEmpty()) "Accessibility + OCR" else "Accessibility"
                        CheroRepository.saveCapturedItems(allItems, srcLabel)
                        onCaptureSaved(onSaved)
                    },
                    onSkippedOrFailed = {
                        CheroRepository.saveCapturedItems(capturedItems, "Accessibility")
                        onCaptureSaved(onSaved)
                    }
                )
            } else {
                CheroRepository.saveCapturedItems(capturedItems, "Accessibility")
                onCaptureSaved(onSaved)
            }
        }
    }

    private fun onCaptureSaved(onSaved: (() -> Unit)?) {
        if (onSaved != null) {
            mainScope.launch { onSaved() }
        } else {
            overlayManager?.showToast("Saved ${CheroRepository.capturedTexts.value.size} items. Open Chero -> Activity")
        }
    }

    /**
     * "Never skip…" after an undo: save this screen's text, then open Chero on the text inspector
     * with safe Never-skip suggestions, so the user can stop the same mistake from happening again.
     */
    private fun performNeverSkipTeach() {
        val offer = neverSkipOffer ?: return
        neverSkipOffer = null
        overlayManager?.clearOffer(PillOffer.NEVER_SKIP)
        captureCurrentScreenTexts {
            CheroRepository.requestNeverSkipTeach(offer.skipReason)
            CheroRepository.appendLog("Opening Chero to protect the video skipped by mistake")
            try {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Could not open Chero for Never-skip teaching", t)
                overlayManager?.showToast("Saved this screen. Open Chero -> Activity to protect it")
            }
        }
    }
}

/** The "Never skip…" offer shown after the user undid an automatic skip. */
private data class NeverSkipOffer(
    val skipReason: String,
    val offeredAtMs: Long
)
