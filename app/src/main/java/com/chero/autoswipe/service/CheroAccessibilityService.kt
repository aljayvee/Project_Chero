package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.chero.autoswipe.MainActivity
import com.chero.autoswipe.data.AppRuleProfiles
import com.chero.autoswipe.data.CapturedTextItem
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.HandGesture
import com.chero.autoswipe.data.HeadGesture
import com.chero.autoswipe.data.PendingVisualCapture
import com.chero.autoswipe.data.SkipTriggerType
import com.chero.autoswipe.data.SwitchAction
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.data.WaveSensorMode
import com.chero.autoswipe.engine.AdCountdownStateMachine
import com.chero.autoswipe.engine.AutoHeatmapAnalyzer
import com.chero.autoswipe.engine.EngineAction
import com.chero.autoswipe.engine.EngineDecision
import com.chero.autoswipe.engine.HandCameraRetryPolicy
import com.chero.autoswipe.engine.HandGestureTrigger
import com.chero.autoswipe.engine.HandGestureWakePolicy
import com.chero.autoswipe.engine.HardwareKeyController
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
        private const val HAND_POST_TOUCH_SUPPRESS_MS = 1_800L

        @Volatile
        private var instance: CheroAccessibilityService? = null

        @Volatile
        private var liveKeyCaptureListener: ((Int) -> Unit)? = null

        fun isRunning(): Boolean = instance != null

        fun setLiveKeyCaptureListener(listener: ((Int) -> Unit)?) {
            liveKeyCaptureListener = listener
            instance?.let { svc ->
                svc.syncHardwareKeyFilter(CheroRepository.settings.value)
            }
        }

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
        Thread(
            {
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                } catch (_: Throwable) {
                }
                r.run()
            },
            "CheroScanWorker"
        ).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val workerScope = CoroutineScope(SupervisorJob() + scanDispatcher)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val stateMachine = AdCountdownStateMachine()
    private val ocrScanner = OcrFallbackScanner()
    private val videoFrameSampler = VideoFrameSampler()
    private val visualTargetScanner = VisualTargetScanner()
    private var memoryProfile: DeviceMemoryProfile = DeviceMemoryProfile.BUDGET_4GB
    private val scanInProgress = AtomicBoolean(false)
    private val scanRequestedWhileBusy = AtomicBoolean(false)
    private val pendingUserScroll = AtomicBoolean(false)

    private var audioManager: AudioManager? = null
    private val adAudioMuter = AdAudioMuter { audioManager }
    private var overlayManager: FloatingOverlayManager? = null
    private var proximityWaveController: ProximityWaveController? = null
    private var headMotionTracker: HeadMotionTracker? = null
    private var handGestureTracker: HandGestureTracker? = null
    private val handGestureWakePolicy = HandGestureWakePolicy()
    private val hardwareKeyController = HardwareKeyController()
    private var hardwareKeyLongPressJob: Job? = null
    private var handGestureStopDebounceJob: Job? = null
    private var handGestureWakeSleepJob: Job? = null

    // Hand-gesture camera health (main thread only): retry backoff and the last problem shown to the user
    private val handCameraRetryPolicy = HandCameraRetryPolicy()
    private var handGestureRetryJob: Job? = null
    private var lastReportedHandProblem: String? = null
    private var keyguardManager: KeyguardManager? = null
    private var pocketCoverJob: Job? = null
    private var pocketSensorManager: SensorManager? = null
    private var pocketProximitySensor: Sensor? = null
    private var pocketSensorRegistered: Boolean = false
    private var isPocketCovered: Boolean = false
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
    private var isKeyboardVisibleNow: Boolean = false

    @Volatile
    private var knownImePackages: Set<String> = emptySet()

    @Volatile
    private var lastUserTapMs: Long = 0L

    @Volatile
    private var lastUserTouchInteractionMs: Long = 0L

    @Volatile
    private var acceptedContinuousTrigger: HandGestureTrigger? = null

    @Volatile
    private var acceptedContinuousLastMs: Long = 0L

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
                    visualTargetScanner.resetConfirmation()
                    stopActivePolling()
                    proximityWaveController?.stop()
                    headMotionTracker?.stop()
                    handGestureStopDebounceJob?.cancel()
                    handGestureStopDebounceJob = null
                    handGestureWakeSleepJob?.cancel()
                    handGestureWakeSleepJob = null
                    handGestureWakePolicy.sleep()
                    setPocketGuardActive(false)
                    handGestureTracker?.stop()
                    cancelHardwareKeyLongPress()
                    hardwareKeyController.reset()
                    cancelIdleOcrUnload()
                    ocrScanner.releaseModel()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    // SCREEN_ON usually lands on the lock screen; the camera, wave and key paths
                    // check isKeyguardLockedNow() and start for real on USER_PRESENT (unlock)
                    isScreenInteractive = true
                    resetHandCameraBackoff()
                    syncProximityWaveListener()
                    syncHeadMotionTracker()
                    syncHandGestureTracker()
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
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        knownImePackages = loadEnabledImePackages()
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
                val msg = when (nextMode) {
                    DetectionMode.ADS_AND_EPISODES -> "Auto-Next Episode ON (drama apps)"
                    DetectionMode.ADS_EPISODES_SHORTS -> "Auto-Next Episode + Shorts ON"
                    else -> "Auto-Next OFF (Ads only)"
                }
                CheroRepository.appendLog(msg)
                overlayManager?.showToast(msg)
                requestBackgroundScan(allowOcr = false)
            },
            onSwipeNow = { performManualSwipe() },
            onSwipeBack = { performSwitchSwipeDown("Assistive dock") },
            onPlayPauseVideo = { performSwitchPlayPause("Assistive dock") },
            onWakeHandGestures = { wakeHandGesturesOnDemand("floating button") },
            onLaunchTikTok = { launchPreferredTargetApp() },
            onCaptureScreenText = { captureCurrentScreenTexts() },
            onPositionChanged = { x, y -> CheroRepository.savePillPosition(x, y) },
            onUndoLastSwipe = { performUndoLastSwipe() },
            onNeverSkipThis = { performNeverSkipTeach() }
        )

        proximityWaveController = ProximityWaveController(
            context = this,
            onWaveSwipe = {
                val currentSettings = CheroRepository.settings.value
                if (canHandleWaveAction(currentSettings)) {
                    performWaveSwipe()
                } else if (shouldUseProximityAsHandWake(currentSettings)) {
                    wakeHandGesturesOnDemand("proximity pass")
                }
            },
            onWaveSwipeDown = {
                val currentSettings = CheroRepository.settings.value
                if (canHandleWaveAction(currentSettings)) {
                    performWaveSwipeDown()
                }
            },
            onHoldReady = {
                val currentSettings = CheroRepository.settings.value
                if (canHandleWaveAction(currentSettings)) {
                    SwipeGestureExecutor.triggerHoldReadyCue(this, currentSettings)
                    val cue = if (currentSettings.monitoringEnabled) {
                        "Release to pause"
                    } else {
                        "Release to resume"
                    }
                    overlayManager?.showToast(cue)
                }
            },
            onHoldTogglePause = {
                val currentSettings = CheroRepository.settings.value
                if (canHandleWaveAction(currentSettings)) {
                    CheroRepository.toggleMonitoring()
                    val nowEnabled = CheroRepository.settings.value.monitoringEnabled
                    val msg = if (nowEnabled) "Resumed by hand hold" else "Paused by hand hold"
                    CheroRepository.appendLog(msg)
                    overlayManager?.showToast(msg)
                    requestBackgroundScan(allowOcr = false)
                }
            },
            onHoldCancelled = {
                // Held > 3.0s (pocket or face-down cover): ignore cleanly
            }
        )

        headMotionTracker = HeadMotionTracker(
            context = this,
            onGestureDetected = { gesture ->
                val currentSettings = CheroRepository.settings.value
                if (canHandleHeadMotionAction(currentSettings)) {
                    val action = resolveHeadGestureAction(gesture, currentSettings)
                    if (action != SwitchAction.NONE) {
                        executeSwitchAction(action, gesture.label, isLongPress = false)
                    }
                }
            }
        )

        handGestureTracker = HandGestureTracker(
            context = this,
            onGestureTriggered = { trigger ->
                handleHandGestureTrigger(trigger, isContinuousRepeat = false)
            },
            onStatusChanged = { status -> onHandGestureStatus(status) },
            onContinuousGestureStep = { trigger ->
                handleHandGestureTrigger(trigger, isContinuousRepeat = true)
            }
        ).apply {
            setLowMemoryMode(memoryProfile == DeviceMemoryProfile.BUDGET_4GB)
        }

        setupAccessibilityButton()
        syncHardwareKeyFilter(CheroRepository.settings.value)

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
                syncProximityWaveListener()
                syncHeadMotionTracker()
                syncHandGestureTracker()
                syncHardwareKeyFilter(settings)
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

        // Keep custom hand poses synchronized live when the user adds or edits poses
        mainScope.launch {
            CheroRepository.customHandPoses.collectLatest {
                syncHandGestureTracker()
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
        val previousPkg = lastKnownPackage
        val shouldInspectWindowType = isWindowSwitch ||
            pkg == packageName ||
            (previousPkg.isEmpty() && !ForegroundAppTracker.isTransientSystemPackage(pkg))
        val windowType = if (shouldInspectWindowType) {
            resolveEventWindowType(event)
        } else {
            null
        }
        val resolvedPkg = ForegroundAppTracker.resolveForegroundPackage(
            currentPackage = previousPkg,
            eventPackage = pkg,
            ownPackage = packageName,
            eventType = event.eventType,
            windowType = windowType,
            className = event.className?.toString(),
            activeImePackages = knownImePackages
        )
        if (resolvedPkg != previousPkg) {
            lastKnownPackage = resolvedPkg
        }

        val settings = CheroRepository.settings.value
        if (isWindowSwitch || resolvedPkg != previousPkg) {
            if (resolvedPkg != previousPkg) {
                cancelHardwareKeyLongPress()
                hardwareKeyController.reset()
                // A different app may have released the front camera, so retry it right away
                resetHandCameraBackoff()
            }
            if (settings.proximityWaveEnabled || settings.hardwareKeysEnabled || settings.headMotionEnabled || settings.handGestureEnabled) {
                isKeyboardVisibleNow = detectKeyboardVisibleNow()
            }
            if (settings.proximityWaveEnabled) {
                syncProximityWaveListener()
            }
            if (settings.headMotionEnabled) {
                syncHeadMotionTracker()
            }
            if (settings.handGestureEnabled) {
                syncHandGestureTracker()
            }
        }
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
                lastUserTouchInteractionMs = now
                acceptedContinuousTrigger = null
            } else if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                lastUserTouchInteractionMs = now
                acceptedContinuousTrigger = null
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

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val keyCode = event.keyCode

        // When Settings -> "Switch & remote keys" sheet is open, capture any hardware switch,
        // remote, headset, or Volume key press directly so the user can bind it in one tap.
        val captureListener = liveKeyCaptureListener
        if (captureListener != null) {
            if (keyCode == KeyEvent.KEYCODE_BACK) return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                mainScope.launch { captureListener(keyCode) }
            }
            return !com.chero.autoswipe.data.HardwareKeyLabels.isReservedKey(keyCode)
        }

        val settings = CheroRepository.settings.value
        if (!settings.hardwareKeysEnabled) return false

        val isActionUp = event.action == KeyEvent.ACTION_UP
        if (!isActionUp && hardwareKeyController.resolveBoundAction(keyCode, settings) == SwitchAction.NONE) {
            return false
        }

        val activePkg = lastKnownPackage
        val inOwnApp = activePkg == packageName
        // On the lock screen the last app is still remembered, but keys must work normally there
        val inTargetApp = !inOwnApp && isPackageTargeted(activePkg, settings) && !isKeyguardLockedNow()
        val keyboardOpen = if (inTargetApp) {
            detectKeyboardVisibleNow().also { isKeyboardVisibleNow = it }
        } else {
            false
        }
        val nowMs = SystemClock.elapsedRealtime()
        val decision = hardwareKeyController.onKeyEvent(
            action = event.action,
            keyCode = keyCode,
            repeatCount = event.repeatCount,
            nowMs = nowMs,
            settings = settings,
            screenInteractive = isScreenInteractive,
            inTargetApp = inTargetApp,
            inOwnApp = inOwnApp,
            isKeyboardVisible = keyboardOpen
        )

        if (decision.cancelLongPress) {
            cancelHardwareKeyLongPress()
        }
        decision.scheduleLongPressMs?.let { delayMs ->
            scheduleHardwareKeyLongPress(keyCode, delayMs)
        }
        decision.triggeredAction?.let { action ->
            executeSwitchAction(action, decision.keyLabel, decision.isLongPress)
        }
        return decision.consumeEvent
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
        headMotionTracker?.stop()
        headMotionTracker = null
        handGestureStopDebounceJob?.cancel()
        handGestureStopDebounceJob = null
        handGestureWakeSleepJob?.cancel()
        handGestureWakeSleepJob = null
        handGestureRetryJob?.cancel()
        handGestureRetryJob = null
        handGestureWakePolicy.sleep()
        setPocketGuardActive(false)
        handGestureTracker?.stop()
        handGestureTracker = null
        cancelHardwareKeyLongPress()
        hardwareKeyController.reset()
        overlayManager?.destroy()
        overlayManager = null
        ocrScanner.close()
        videoFrameSampler.close()
        visualTargetScanner.close()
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
        isKeyboardVisibleNow = extracted.isKeyboardVisible
        val activePkg = extracted.activePackage.ifEmpty { lastKnownPackage }
        if (activePkg.isNotEmpty() &&
            activePkg != packageName &&
            !ForegroundAppTracker.isTransientSystemPackage(activePkg)
        ) {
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
        syncProximityWaveListener()
        syncHeadMotionTracker()
        syncHandGestureTracker()

        // Battery-saving idle sleep (GKD pattern): only keep the heartbeat running while actively inside a target app
        if (decision.phase == EnginePhase.WAITING_FOR_APP) {
            adAudioMuter.restoreIfMuted()
            visualTargetScanner.resetConfirmation()
            stopActivePolling()
            scheduleIdleOcrUnload()
        } else if (decision.phase == EnginePhase.PAUSED) {
            adAudioMuter.restoreIfMuted()
            visualTargetScanner.resetConfirmation()
            stopActivePolling()
            cancelIdleOcrUnload()
            ocrScanner.releaseModel()
        } else {
            cancelIdleOcrUnload()
            ensureHeartbeatRunning()
        }

        // Precision one-shot wakeup for settling / disappearance-debounce so actions fire with zero heartbeat lag
        schedulePrecisionWakeup(decision.nextWakeupDelayMs)

        // Image-based visual button matcher (Android 11+, zero ML Kit, only runs when saved targets apply to activePkg)
        if (allowOcr && decision.shouldRequestVisualTargetScan && visualTargetScanner.isSupported()) {
            val matchingRules = CheroRepository.visualTargets.value.filter { it.appliesToPackage(activePkg) }
            if (matchingRules.isNotEmpty()) {
                visualTargetScanner.requestLiveMatch(
                    service = this,
                    rules = matchingRules,
                    profile = memoryProfile,
                    onConfirmedMatch = { match ->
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
                            val dm = resources.displayMetrics
                            val visualDecision = stateMachine.onObservation(
                                obs = ScreenObservation(
                                    timestampMs = System.currentTimeMillis(),
                                    packageName = lastKnownPackage,
                                    texts = emptyList(),
                                    source = "VisualTarget",
                                    activeAppLabel = currentLabel,
                                    configuredAppProfile = TargetAppCatalog.resolveConfiguredProfile(
                                        lastKnownPackage,
                                        currentSettings
                                    ),
                                    visualTargetMatch = match,
                                    screenWidthPx = dm.widthPixels,
                                    screenHeightPx = dm.heightPixels
                                ),
                                settings = currentSettings
                            )
                            applyDecision(visualDecision, lastKnownPackage, "Visual", currentSettings)
                            schedulePrecisionWakeup(visualDecision.nextWakeupDelayMs)
                        }
                    }
                )
            }
        }

        // Lightweight Android 11+ visual frame sample for episode/short freeze & loop backup (zero ML Kit overhead)
        var visualFrameDispatched = false
        if (allowOcr && decision.shouldRequestVisualFrame && videoFrameSampler.isSupported()) {
            visualFrameDispatched = videoFrameSampler.requestSample(
                service = this,
                profile = memoryProfile,
                fastShortForm = decision.fastVisualFrameSampling,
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
                        stateMachine.lastVisualDebugSummary?.let { summary ->
                            Log.d(TAG, summary)
                        }
                        applyDecision(visualDecision, lastKnownPackage, "Visual", currentSettings)
                        schedulePrecisionWakeup(visualDecision.nextWakeupDelayMs)
                    }
                }
            )
        }

        // If Accessibility tree did not see the ad timer and Visual OCR Fallback is enabled (Android 11+),
        // run a throttled on-device OCR backup scan, excluding Chero's own floating pill bounds!
        // When a visual frame sample already claimed takeScreenshot() on this tick during idle watching,
        // defer idle OCR to the next tick so Android 11-13's 1s screenshot rate limit is never hit.
        val deferIdleOcrForVisualFrame = visualFrameDispatched && decision.ocrCadence == OcrCadence.IDLE_WATCHING
        val shouldTryOcrNow = decision.shouldRequestOcrFallback &&
            !deferIdleOcrForVisualFrame &&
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
        val inCameraApp = isScreenInteractive && isCameraEligibleApp(lastKnownPackage, settings)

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
                visualTargetScanner.applyLowMemoryCooldown(memoryProfile.lowMemoryOcrCooldownMs)
                CheroRepository.clearPendingVisualCapture()
                handGestureTracker?.setLowMemoryMode(true)
                if (!inCameraApp) {
                    handGestureStopDebounceJob?.cancel()
                    handGestureStopDebounceJob = null
                    handGestureTracker?.stop()
                    headMotionTracker?.stop()
                }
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
                val matchedVisualId = decision.matchedVisualTargetId
                lastSelfGestureMs = System.currentTimeMillis()
                visualTargetScanner.resetConfirmation()
                mainScope.launch {
                    SwipeGestureExecutor.performSwipeUp(this@CheroAccessibilityService, settings) { success ->
                        if (success) {
                            CheroRepository.recordSwipe(reason, triggerType)
                            if (matchedVisualId != null) {
                                CheroRepository.recordVisualTargetHit(matchedVisualId)
                            }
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
                val matchedVisualId = decision.matchedVisualTargetId
                lastSelfGestureMs = System.currentTimeMillis()
                visualTargetScanner.resetConfirmation()
                val dm = resources.displayMetrics
                val tapXFrac = if (dm.widthPixels > 0) target.centerX.toFloat() / dm.widthPixels.toFloat() else 0.5f
                val tapYFrac = if (dm.heightPixels > 0) target.centerY.toFloat() / dm.heightPixels.toFloat() else 0.5f
                mainScope.launch {
                    SwipeGestureExecutor.performTap(
                        service = this@CheroAccessibilityService,
                        x = target.centerX.toFloat(),
                        y = target.centerY.toFloat(),
                        settings = settings
                    ) { success ->
                        if (success) {
                            CheroRepository.recordSwipe(reason, triggerType)
                            CheroRepository.recordTapHeatPoint(activePackage, tapXFrac, tapYFrac)
                            if (matchedVisualId != null) {
                                CheroRepository.recordVisualTargetHit(matchedVisualId)
                            }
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

    private fun loadEnabledImePackages(): Set<String> {
        return try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveEventWindowType(event: AccessibilityEvent): Int? {
        val source = try {
            event.source
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            source.window?.type
        } catch (_: Throwable) {
            null
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    source.recycle()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun detectKeyboardVisibleNow(): Boolean {
        return try {
            val imeRect = Rect()
            windows.any { w ->
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    w.getBoundsInScreen(imeRect)
                    imeRect.width() > 0 && imeRect.height() > 0
                } else {
                    false
                }
            }
        } catch (_: Throwable) {
            isKeyboardVisibleNow
        }
    }

    private fun canHandleWaveAction(settings: CheroSettings): Boolean {
        val pkg = lastKnownPackage
        if (!isScreenInteractive || !settings.proximityWaveEnabled) return false
        if (pkg == packageName || !isPackageTargeted(pkg, settings)) return false
        if (isKeyguardLockedNow()) return false
        val keyboardOpen = detectKeyboardVisibleNow()
        isKeyboardVisibleNow = keyboardOpen
        return !keyboardOpen
    }

    /**
     * Whether camera / proximity hands-free input may run for [pkg]. Never on the lock screen:
     * the lock screen belongs to System UI, which [ForegroundAppTracker] ignores, so [pkg] can
     * still name the video app that was open before the screen went off.
     */
    private fun isCameraEligibleApp(pkg: String, settings: CheroSettings): Boolean {
        if (pkg.isEmpty() || pkg == packageName) return false
        if (ForegroundAppTracker.isNonVideoSystemOrLauncherPackage(pkg)) return false
        if (!isPackageTargeted(pkg, settings)) return false
        return !isKeyguardLockedNow()
    }

    private fun isKeyguardLockedNow(): Boolean {
        return try {
            keyguardManager?.isKeyguardLocked == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun shouldUseProximityAsHandWake(settings: CheroSettings): Boolean {
        val pkg = lastKnownPackage
        if (!isScreenInteractive || !settings.handGestureEnabled || !settings.handGestureOnDemandWake) return false
        if (settings.proximityWaveEnabled) return false
        if (!isCameraEligibleApp(pkg, settings)) return false
        val keyboardOpen = detectKeyboardVisibleNow()
        isKeyboardVisibleNow = keyboardOpen
        return !keyboardOpen
    }

    private fun wakeHandGesturesOnDemand(source: String) {
        val settings = CheroRepository.settings.value
        if (!settings.handGestureEnabled) return
        val pkg = lastKnownPackage
        if (isScreenInteractive && isKeyguardLockedNow()) {
            overlayManager?.showToast("Unlock your phone to use hand gestures")
            return
        }
        if (!isScreenInteractive || !isCameraEligibleApp(pkg, settings)) {
            overlayManager?.showToast("Open a target video app to use hand gestures")
            return
        }
        // The user asked for the camera just now, so try it at once even after recent failures
        resetHandCameraBackoff()
        val durationMs = handGestureWakePolicy.wake(SystemClock.elapsedRealtime())
        SwipeGestureExecutor.triggerHoldReadyCue(this, settings)
        CheroRepository.appendLog("Hand-gesture camera woke for 8s via $source")
        overlayManager?.showToast("Hand gestures ready (8s)")
        scheduleHandGestureWakeSleep(durationMs)
        syncHandGestureTracker()
    }

    private fun scheduleHandGestureWakeSleep(delayMs: Long) {
        handGestureWakeSleepJob?.cancel()
        handGestureWakeSleepJob = mainScope.launch {
            delay(delayMs)
            val nowMs = SystemClock.elapsedRealtime()
            if (!handGestureWakePolicy.isAwake(nowMs)) {
                handGestureWakePolicy.sleep()
                if (CheroRepository.settings.value.handGestureOnDemandWake) {
                    handGestureTracker?.stop()
                }
            }
            handGestureWakeSleepJob = null
        }
    }

    private fun syncProximityWaveListener() {
        mainScope.launch {
            val settings = CheroRepository.settings.value
            val pkg = lastKnownPackage
            val eligibleApp = isScreenInteractive && isCameraEligibleApp(pkg, settings)
            val proximityWakeForHands = settings.handGestureEnabled &&
                settings.handGestureOnDemandWake &&
                !settings.proximityWaveEnabled
            val shouldListen = eligibleApp && (settings.proximityWaveEnabled || proximityWakeForHands)
            // When Head-Motion or Hand-Gesture Control is active (or proximity is serving as zero-lag
            // hand-gesture wake), use low-power proximity/light sensors so the front camera stays free.
            val effectiveWaveMode = if (proximityWakeForHands ||
                ((settings.headMotionEnabled || settings.handGestureEnabled) &&
                    settings.waveSensorMode == WaveSensorMode.CAMERA_DIRECTIONAL)
            ) {
                WaveSensorMode.AUTO
            } else {
                settings.waveSensorMode
            }
            proximityWaveController?.setActive(
                active = shouldListen,
                mode = effectiveWaveMode,
                doubleWaveSwipeBack = if (proximityWakeForHands) false else settings.waveDoubleSwipeBackEnabled,
                tremorSafe = settings.tremorSafeWaveEnabled
            )
        }
    }

    private fun canHandleHeadMotionAction(settings: CheroSettings): Boolean {
        val pkg = lastKnownPackage
        if (!isScreenInteractive || !settings.headMotionEnabled) return false
        if (!isCameraEligibleApp(pkg, settings)) return false
        val keyboardOpen = detectKeyboardVisibleNow()
        isKeyboardVisibleNow = keyboardOpen
        return !keyboardOpen
    }

    private fun resolveHeadGestureAction(gesture: HeadGesture, settings: CheroSettings): SwitchAction = when (gesture) {
        HeadGesture.TURN_RIGHT -> settings.headTurnRightAction
        HeadGesture.TURN_LEFT -> settings.headTurnLeftAction
        HeadGesture.NOD_DOWN -> settings.headNodDownAction
        HeadGesture.TILT_UP -> settings.headTiltUpAction
    }

    private fun enabledHeadGesturesFor(settings: CheroSettings): Set<HeadGesture> {
        val set = LinkedHashSet<HeadGesture>(4)
        if (settings.headTurnRightAction != SwitchAction.NONE) set.add(HeadGesture.TURN_RIGHT)
        if (settings.headTurnLeftAction != SwitchAction.NONE) set.add(HeadGesture.TURN_LEFT)
        if (settings.headNodDownAction != SwitchAction.NONE) set.add(HeadGesture.NOD_DOWN)
        if (settings.headTiltUpAction != SwitchAction.NONE) set.add(HeadGesture.TILT_UP)
        return set
    }

    private fun syncHeadMotionTracker() {
        mainScope.launch {
            val settings = CheroRepository.settings.value
            val pkg = lastKnownPackage
            val enabledGestures = enabledHeadGesturesFor(settings)
            val shouldTrack = settings.headMotionEnabled &&
                !settings.handGestureEnabled &&
                enabledGestures.isNotEmpty() &&
                isScreenInteractive &&
                isCameraEligibleApp(pkg, settings)
            if (shouldTrack) {
                headMotionTracker?.updateConfig(settings.headMotionSensitivity, enabledGestures)
                headMotionTracker?.start(settings.headMotionSensitivity, enabledGestures)
            } else {
                headMotionTracker?.stop()
            }
        }
    }

    private fun canHandleHandGestureAction(settings: CheroSettings): Boolean {
        val pkg = lastKnownPackage
        if (!isScreenInteractive || !settings.handGestureEnabled) return false
        if (!isCameraEligibleApp(pkg, settings)) return false
        val sinceTouchMs = System.currentTimeMillis() - lastUserTouchInteractionMs
        if (sinceTouchMs in 0L until HAND_POST_TOUCH_SUPPRESS_MS) return false
        val keyboardOpen = detectKeyboardVisibleNow()
        isKeyboardVisibleNow = keyboardOpen
        return !keyboardOpen
    }

    private fun resolveHandGestureAction(trigger: HandGestureTrigger, settings: CheroSettings): SwitchAction =
        when (trigger) {
            is HandGestureTrigger.Custom -> trigger.pose.action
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

    private fun handleHandGestureTrigger(trigger: HandGestureTrigger, isContinuousRepeat: Boolean) {
        val currentSettings = CheroRepository.settings.value
        val nowMs = SystemClock.elapsedRealtime()
        if (!canHandleHandGestureAction(currentSettings)) {
            if (!isContinuousRepeat) {
                acceptedContinuousTrigger = null
            }
            return
        }
        val action = resolveHandGestureAction(trigger, currentSettings)
        if (action == SwitchAction.NONE) return
        if (isContinuousRepeat) {
            // Never let a continuous repeat slip through if its initial press was suppressed (e.g. post-touch)
            if (acceptedContinuousTrigger != trigger || (nowMs - acceptedContinuousLastMs) !in 0L..1_500L) {
                return
            }
            acceptedContinuousLastMs = nowMs
        } else {
            val isVolumeAction = action == SwitchAction.VOLUME_UP || action == SwitchAction.VOLUME_DOWN
            acceptedContinuousTrigger = if (isVolumeAction && currentSettings.handVolumeHoldContinuous) {
                trigger
            } else {
                null
            }
            acceptedContinuousLastMs = nowMs
        }
        if (currentSettings.handGestureOnDemandWake) {
            val extendedMs = handGestureWakePolicy.extendAfterGesture(nowMs)
            if (extendedMs > 0L) {
                scheduleHandGestureWakeSleep(extendedMs)
            }
        }
        if (!isContinuousRepeat) {
            overlayManager?.showToast("${trigger.label} -> ${action.shortLabel}")
        }
        executeSwitchAction(
            action = action,
            keyLabel = trigger.label,
            isLongPress = false,
            quietRepeat = isContinuousRepeat
        )
    }

    private fun enabledHandGesturesFor(settings: CheroSettings): Set<HandGesture> {
        val set = LinkedHashSet<HandGesture>(8)
        if (settings.handPalmOpenAction != SwitchAction.NONE) set.add(HandGesture.PALM_OPEN)
        if (settings.handPeaceSignAction != SwitchAction.NONE) set.add(HandGesture.PEACE_SIGN)
        if (settings.handThreeFingerAction != SwitchAction.NONE) set.add(HandGesture.THREE_FINGER)
        if (settings.handClosedPalmAction != SwitchAction.NONE) set.add(HandGesture.CLOSED_PALM)
        if (settings.handThumbUpAction != SwitchAction.NONE) set.add(HandGesture.THUMB_UP)
        if (settings.handThumbDownAction != SwitchAction.NONE) set.add(HandGesture.THUMB_DOWN)
        if (settings.handPinchInAction != SwitchAction.NONE) set.add(HandGesture.PINCH_IN)
        if (settings.handPinchOutAction != SwitchAction.NONE) set.add(HandGesture.PINCH_OUT)
        return set
    }

    private fun continuousVolumeBuiltInsFor(settings: CheroSettings): Set<HandGesture> {
        if (!settings.handVolumeHoldContinuous) return emptySet()
        val set = LinkedHashSet<HandGesture>(6)
        fun isVol(action: SwitchAction) = action == SwitchAction.VOLUME_UP || action == SwitchAction.VOLUME_DOWN
        if (isVol(settings.handPalmOpenAction)) set.add(HandGesture.PALM_OPEN)
        if (isVol(settings.handPeaceSignAction)) set.add(HandGesture.PEACE_SIGN)
        if (isVol(settings.handThreeFingerAction)) set.add(HandGesture.THREE_FINGER)
        if (isVol(settings.handClosedPalmAction)) set.add(HandGesture.CLOSED_PALM)
        if (isVol(settings.handThumbUpAction)) set.add(HandGesture.THUMB_UP)
        if (isVol(settings.handThumbDownAction)) set.add(HandGesture.THUMB_DOWN)
        return set
    }

    private val pocketProximityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val sensor = pocketProximitySensor ?: return
            val dist = event?.values?.firstOrNull() ?: return
            val maxRange = sensor.maximumRange.coerceAtLeast(1f)
            val near = dist < maxRange && dist < 5f
            if (near) {
                if (pocketCoverJob?.isActive != true && !isPocketCovered) {
                    pocketCoverJob = mainScope.launch {
                        delay(1_500L)
                        isPocketCovered = true
                        CheroRepository.appendLog("Hand-gesture camera paused (phone covered / face-down)")
                        syncHandGestureTracker()
                        pocketCoverJob = null
                    }
                }
            } else {
                pocketCoverJob?.cancel()
                pocketCoverJob = null
                if (isPocketCovered) {
                    isPocketCovered = false
                    syncHandGestureTracker()
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun setPocketGuardActive(active: Boolean) {
        if (!active) {
            pocketCoverJob?.cancel()
            pocketCoverJob = null
            isPocketCovered = false
            if (pocketSensorRegistered) {
                try {
                    pocketSensorManager?.unregisterListener(pocketProximityListener)
                } catch (_: Throwable) {
                }
                pocketSensorRegistered = false
            }
            return
        }
        if (pocketSensorRegistered) return
        val sm = pocketSensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.also {
            pocketSensorManager = it
        } ?: return
        val prox = pocketProximitySensor ?: sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.also {
            pocketProximitySensor = it
        } ?: return
        try {
            pocketSensorRegistered = sm.registerListener(
                pocketProximityListener,
                prox,
                SensorManager.SENSOR_DELAY_NORMAL
            )
        } catch (_: Throwable) {
            pocketSensorRegistered = false
        }
    }

    private fun syncHandGestureTracker() {
        mainScope.launch {
            val settings = CheroRepository.settings.value
            val customPoses = CheroRepository.customHandPoses.value
            val pkg = lastKnownPackage
            val enabledBuiltIns = enabledHandGesturesFor(settings)
            val hasCustomActive = customPoses.any { it.action != SwitchAction.NONE }
            val eligibleAlwaysOn = settings.handGestureEnabled &&
                !settings.handGestureOnDemandWake &&
                (enabledBuiltIns.isNotEmpty() || hasCustomActive) &&
                isScreenInteractive &&
                isCameraEligibleApp(pkg, settings)
            setPocketGuardActive(eligibleAlwaysOn)

            val onDemandAllowed = !settings.handGestureOnDemandWake ||
                handGestureWakePolicy.isAwake(SystemClock.elapsedRealtime())
            val wantsTracking = settings.handGestureEnabled &&
                onDemandAllowed &&
                !isPocketCovered &&
                (enabledBuiltIns.isNotEmpty() || hasCustomActive) &&
                isScreenInteractive &&
                isCameraEligibleApp(pkg, settings)
            // After a failed start, wait out the backoff (a retry is scheduled) instead of reloading
            // the model on every scan; a session that is already running is left alone. While
            // waiting, the tracker is not running, so none of the stop branches below do anything.
            val shouldTrack = wantsTracking &&
                (handGestureTracker?.isRunning() == true ||
                    handCameraRetryPolicy.canStart(SystemClock.elapsedRealtime()))
            if (shouldTrack) {
                val continuousBuiltIns = continuousVolumeBuiltInsFor(settings)
                handGestureStopDebounceJob?.cancel()
                handGestureStopDebounceJob = null
                handGestureTracker?.updateConfig(
                    sensitivity = settings.handGestureSensitivity,
                    enabledBuiltIns = enabledBuiltIns,
                    customPoses = customPoses,
                    allowDisabledInCalibration = false,
                    continuousVolumeHold = settings.handVolumeHoldContinuous,
                    continuousVolumeBuiltIns = continuousBuiltIns
                )
                handGestureTracker?.startHeadless(
                    sensitivity = settings.handGestureSensitivity,
                    enabledBuiltIns = enabledBuiltIns,
                    customPoses = customPoses,
                    continuousVolumeHold = settings.handVolumeHoldContinuous,
                    continuousVolumeBuiltIns = continuousBuiltIns
                )
            } else if (!settings.handGestureEnabled ||
                !isScreenInteractive ||
                isKeyguardLockedNow() ||
                isPocketCovered ||
                pkg == packageName ||
                (settings.handGestureOnDemandWake && !handGestureWakePolicy.isAwake(SystemClock.elapsedRealtime()))
            ) {
                // Immediately release camera when disabled, screen off or locked, opening Chero, or wake window ended
                handGestureStopDebounceJob?.cancel()
                handGestureStopDebounceJob = null
                if (!settings.handGestureEnabled || !isScreenInteractive || isKeyguardLockedNow() || pkg == packageName) {
                    handGestureWakeSleepJob?.cancel()
                    handGestureWakeSleepJob = null
                    handGestureWakePolicy.sleep()
                }
                handGestureTracker?.stop()
            } else if (handGestureTracker?.isRunning() == true) {
                // Debounce stops briefly on transient window switches to avoid thrashing camera/green dot
                if (handGestureStopDebounceJob?.isActive != true) {
                    handGestureStopDebounceJob = mainScope.launch {
                        delay(2_000L)
                        val latest = CheroRepository.settings.value
                        if (!latest.handGestureEnabled || !isScreenInteractive || !isCameraEligibleApp(lastKnownPackage, latest)) {
                            handGestureTracker?.stop()
                        }
                        handGestureStopDebounceJob = null
                    }
                }
            }
        }
    }

    /**
     * Status from the background hand tracker (main thread). Problems are logged and shown once
     * each, so the user learns why gestures stopped instead of them silently doing nothing. A
     * failed start also schedules a backed-off retry.
     */
    private fun onHandGestureStatus(status: HandGestureStatus) {
        val reason = status.unavailableReason
        if (reason == null) {
            if (status.active) {
                // Camera is streaming again
                handCameraRetryPolicy.reset()
                handGestureRetryJob?.cancel()
                handGestureRetryJob = null
                lastReportedHandProblem = null
            }
            return
        }

        if (!status.active) {
            val retryInMs = handCameraRetryPolicy.onFailure(SystemClock.elapsedRealtime())
            handGestureRetryJob?.cancel()
            handGestureRetryJob = mainScope.launch {
                delay(retryInMs)
                handGestureRetryJob = null
                syncHandGestureTracker()
            }
        }

        if (reason != lastReportedHandProblem) {
            lastReportedHandProblem = reason
            CheroRepository.appendLog("Hand gestures not working: $reason")
            if (isScreenInteractive) {
                overlayManager?.showToast("Hand gestures: $reason")
            }
        }
    }

    /** Lets the next sync start the camera at once and report a repeat problem again. */
    private fun resetHandCameraBackoff() {
        handCameraRetryPolicy.reset()
        handGestureRetryJob?.cancel()
        handGestureRetryJob = null
        lastReportedHandProblem = null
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
        val now = System.currentTimeMillis()
        lastSelfGestureMs = now
        visualTargetScanner.resetConfirmation()
        workerScope.launch {
            stateMachine.onManualWaveSwipe(now)
        }
        SwipeGestureExecutor.performSwipeUp(this, settings) { success ->
            lastSelfGestureMs = System.currentTimeMillis()
            if (success) {
                CheroRepository.recordSwipe("Hand wave up", SkipTriggerType.MANUAL_OR_WAVE)
            } else {
                CheroRepository.appendLog("Hand wave swipe was cancelled by system")
                overlayManager?.showToast("Wave swipe cancelled")
            }
            overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)
        }
    }

    private fun performWaveSwipeDown() {
        val settings = CheroRepository.settings.value
        val now = System.currentTimeMillis()
        lastSelfGestureMs = now
        visualTargetScanner.resetConfirmation()
        workerScope.launch {
            stateMachine.onManualWaveSwipe(now)
        }
        SwipeGestureExecutor.performSwipeDown(this, settings) { success ->
            lastSelfGestureMs = System.currentTimeMillis()
            if (success) {
                CheroRepository.recordSwipe("Hand wave down", SkipTriggerType.MANUAL_OR_WAVE, isReverse = true)
            } else {
                CheroRepository.appendLog("Hand wave down was cancelled by system")
                overlayManager?.showToast("Wave back cancelled")
            }
            overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)
        }
    }

    private fun syncHardwareKeyFilter(settings: CheroSettings) {
        if (!settings.hardwareKeysEnabled) {
            cancelHardwareKeyLongPress()
            hardwareKeyController.reset()
        }
        try {
            val info = serviceInfo ?: return
            val wantFlag = settings.hardwareKeysEnabled || liveKeyCaptureListener != null
            val hasFlag = (info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0
            if (wantFlag && !hasFlag) {
                info.flags = info.flags or
                    AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON
                serviceInfo = info
            } else if (!wantFlag && hasFlag) {
                info.flags = (info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()) or
                    AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON
                serviceInfo = info
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed updating FLAG_REQUEST_FILTER_KEY_EVENTS", t)
        }
    }

    private fun cancelHardwareKeyLongPress() {
        hardwareKeyLongPressJob?.cancel()
        hardwareKeyLongPressJob = null
    }

    private fun scheduleHardwareKeyLongPress(keyCode: Int, delayMs: Long) {
        cancelHardwareKeyLongPress()
        hardwareKeyLongPressJob = mainScope.launch {
            delay(delayMs)
            val settings = CheroRepository.settings.value
            val activePkg = lastKnownPackage
            val inOwnApp = activePkg == packageName
            val inTargetApp = !inOwnApp && isPackageTargeted(activePkg, settings)
            val keyboardOpen = if (inTargetApp) {
                detectKeyboardVisibleNow().also { isKeyboardVisibleNow = it }
            } else {
                false
            }
            val decision = hardwareKeyController.onLongPressTimeout(
                keyCode = keyCode,
                nowMs = SystemClock.elapsedRealtime(),
                settings = settings,
                screenInteractive = isScreenInteractive,
                inTargetApp = inTargetApp,
                inOwnApp = inOwnApp,
                isKeyboardVisible = keyboardOpen
            )
            decision.triggeredAction?.let { action ->
                executeSwitchAction(action, decision.keyLabel, isLongPress = true)
            }
        }
    }

    private fun executeSwitchAction(
        action: SwitchAction,
        keyLabel: String,
        isLongPress: Boolean,
        quietRepeat: Boolean = false
    ) {
        val pressType = if (isLongPress) "hold" else "press"
        val sourceDesc = "$keyLabel ($pressType)"
        when (action) {
            SwitchAction.NONE -> Unit
            SwitchAction.NEXT_VIDEO -> performSwitchSwipeUp(sourceDesc)
            SwitchAction.PREVIOUS_VIDEO -> performSwitchSwipeDown(sourceDesc)
            SwitchAction.PLAY_PAUSE_VIDEO -> performSwitchPlayPause(sourceDesc)
            SwitchAction.VOLUME_UP -> {
                val settings = CheroRepository.settings.value
                val am = audioManager
                val atMax = try {
                    am != null &&
                        am.getStreamVolume(AudioManager.STREAM_MUSIC) >= am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                } catch (_: Throwable) {
                    false
                }
                if (!atMax) {
                    try {
                        am?.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_RAISE,
                            AudioManager.FLAG_SHOW_UI
                        )
                    } catch (_: Throwable) {
                    }
                    if (!quietRepeat) {
                        SwipeGestureExecutor.triggerHoldReadyCue(this, settings)
                        CheroRepository.appendLog("Volume up via $sourceDesc")
                    }
                }
            }
            SwitchAction.VOLUME_DOWN -> {
                val settings = CheroRepository.settings.value
                val am = audioManager
                val atMin = try {
                    val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        am?.getStreamMinVolume(AudioManager.STREAM_MUSIC) ?: 0
                    } else {
                        0
                    }
                    am != null && am.getStreamVolume(AudioManager.STREAM_MUSIC) <= minVol
                } catch (_: Throwable) {
                    false
                }
                if (!atMin) {
                    try {
                        am?.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_LOWER,
                            AudioManager.FLAG_SHOW_UI
                        )
                    } catch (_: Throwable) {
                    }
                    if (!quietRepeat) {
                        SwipeGestureExecutor.triggerHoldReadyCue(this, settings)
                        CheroRepository.appendLog("Volume down via $sourceDesc")
                    }
                }
            }
            SwitchAction.TOGGLE_MUTE -> {
                val settings = CheroRepository.settings.value
                try {
                    audioManager?.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_TOGGLE_MUTE,
                        AudioManager.FLAG_SHOW_UI
                    )
                } catch (_: Throwable) {
                }
                SwipeGestureExecutor.triggerHoldReadyCue(this, settings)
                CheroRepository.appendLog("Mute toggled via $sourceDesc")
            }
            SwitchAction.TOGGLE_AUTO_SWIPE -> {
                val settings = CheroRepository.settings.value
                SwipeGestureExecutor.triggerHoldReadyCue(this, settings)
                CheroRepository.toggleMonitoring()
                val nowEnabled = CheroRepository.settings.value.monitoringEnabled
                val msg = if (nowEnabled) "Resumed via $sourceDesc" else "Paused via $sourceDesc"
                CheroRepository.appendLog(msg)
                overlayManager?.showToast(if (nowEnabled) "Chero resumed" else "Chero paused")
                requestBackgroundScan(allowOcr = false)
            }
            SwitchAction.UNDO_SKIP -> {
                CheroRepository.appendLog("Undo requested via $sourceDesc")
                performUndoLastSwipe()
            }
        }
    }

    private fun performSwitchSwipeUp(sourceDesc: String) {
        val settings = CheroRepository.settings.value
        val now = System.currentTimeMillis()
        lastSelfGestureMs = now
        visualTargetScanner.resetConfirmation()
        workerScope.launch {
            stateMachine.onManualWaveSwipe(now)
        }
        SwipeGestureExecutor.performSwipeUp(this, settings) { success ->
            lastSelfGestureMs = System.currentTimeMillis()
            if (success) {
                CheroRepository.recordSwipe("Switch: $sourceDesc", SkipTriggerType.MANUAL_OR_WAVE)
            } else {
                CheroRepository.appendLog("Switch swipe was cancelled by system ($sourceDesc)")
                overlayManager?.showToast("Switch swipe cancelled")
            }
            overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)
        }
    }

    private fun performSwitchSwipeDown(sourceDesc: String) {
        val settings = CheroRepository.settings.value
        val now = System.currentTimeMillis()
        lastSelfGestureMs = now
        visualTargetScanner.resetConfirmation()
        workerScope.launch {
            stateMachine.onManualWaveSwipe(now)
        }
        SwipeGestureExecutor.performSwipeDown(this, settings) { success ->
            lastSelfGestureMs = System.currentTimeMillis()
            if (success) {
                CheroRepository.recordSwipe(
                    "Switch back: $sourceDesc",
                    SkipTriggerType.MANUAL_OR_WAVE,
                    isReverse = true
                )
            } else {
                CheroRepository.appendLog("Switch back swipe was cancelled by system ($sourceDesc)")
                overlayManager?.showToast("Switch back cancelled")
            }
            overlayManager?.update(CheroRepository.runtimeState.value, CheroRepository.settings.value)
        }
    }

    private fun performSwitchPlayPause(sourceDesc: String) {
        val settings = CheroRepository.settings.value
        val now = System.currentTimeMillis()
        lastSelfGestureMs = now
        SwipeGestureExecutor.performCenterTap(this, settings) { success ->
            val completedAt = System.currentTimeMillis()
            lastSelfGestureMs = completedAt
            if (success) {
                lastUserTapMs = completedAt
                CheroRepository.appendLog("Play/Pause tapped via $sourceDesc")
                overlayManager?.showToast("Play / Pause")
            } else {
                CheroRepository.appendLog("Play/Pause tap was cancelled ($sourceDesc)")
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

            val activePkg = extracted.activePackage.ifEmpty { lastKnownPackage }
            val appLabel = TargetAppCatalog.resolveAppLabel(this@CheroAccessibilityService, activePkg)
            val dm = resources.displayMetrics

            if (visualTargetScanner.isSupported() && onSaved == null) {
                overlayManager?.showToast("Capturing screen for heatmap...")
                visualTargetScanner.captureForEditor(
                    service = this@CheroAccessibilityService,
                    onCaptured = { previewBitmap, gray ->
                        val historyForApp = CheroRepository.tapHeatPoints.value.filter { it.packageName == activePkg }
                        val heatmap = AutoHeatmapAnalyzer.analyze(
                            screenshot = gray,
                            capturedNodes = extracted.nodes,
                            screenWidthPx = dm.widthPixels,
                            screenHeightPx = dm.heightPixels,
                            historicalTaps = historyForApp
                        )
                        CheroRepository.setPendingVisualCapture(
                            PendingVisualCapture(
                                bitmap = previewBitmap,
                                grayscale = gray,
                                packageName = activePkg,
                                appLabel = appLabel,
                                screenWidthPx = dm.widthPixels,
                                screenHeightPx = dm.heightPixels,
                                nodes = extracted.nodes,
                                heatmap = heatmap,
                                capturedAtMs = System.currentTimeMillis()
                            )
                        )
                        CheroRepository.saveCapturedItems(capturedItems, "Screenshot + Accessibility")
                        overlayManager?.showToast("Screenshot captured. Open Chero -> Activity to place finger target")
                    },
                    onFailed = {
                        CheroRepository.saveCapturedItems(capturedItems, "Accessibility")
                        onCaptureSaved(null)
                    }
                )
            } else if (ocrScanner.isSupported()) {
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
