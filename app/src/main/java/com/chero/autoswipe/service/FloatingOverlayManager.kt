package com.chero.autoswipe.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.chero.autoswipe.MainActivity
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroRuntimeState
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.engine.SleepTimerPolicy
import kotlin.math.abs

/**
 * Pure visibility and dimming rules for Chero's floating status pill.
 */
object FloatingPillPolicy {
    fun isActiveAdPhase(phase: EnginePhase): Boolean {
        return phase == EnginePhase.COUNTDOWN_ACTIVE ||
            phase == EnginePhase.SETTLING ||
            phase == EnginePhase.COOLDOWN
    }

    fun shouldShowPill(
        isMenuAttached: Boolean,
        showFloatingPill: Boolean,
        accessibilityButtonAvailable: Boolean,
        onlyShowPillInTargetApp: Boolean,
        inTargetApp: Boolean,
        phase: EnginePhase,
        actionOffered: Boolean = false
    ): Boolean {
        return when {
            isMenuAttached -> false
            !showFloatingPill -> false
            // Keep the pill up while Undo / Never skip is offered, even if the ad phase already ended
            actionOffered && inTargetApp -> true
            accessibilityButtonAvailable -> isActiveAdPhase(phase) && (!onlyShowPillInTargetApp || inTargetApp)
            else -> !onlyShowPillInTargetApp || inTargetApp
        }
    }

    fun shouldDimPill(
        dimPillWhileWatching: Boolean,
        phase: EnginePhase,
        isExpanded: Boolean,
        isDragging: Boolean,
        actionOffered: Boolean = false
    ): Boolean {
        return dimPillWhileWatching &&
            (phase == EnginePhase.WATCHING || phase == EnginePhase.USER_INTERACTING) &&
            !isExpanded &&
            !isDragging &&
            !actionOffered
    }

    fun pillLabel(
        phase: EnginePhase,
        remainingSeconds: Int?,
        detectionMode: DetectionMode,
        isEpisodeAction: Boolean = false,
        activeAppProfile: AppActionProfile = AppActionProfile.SWIPE_AND_TAP,
        isAdMuted: Boolean = false
    ): String {
        return when (phase) {
            EnginePhase.WATCHING -> when {
                isAdMuted -> "Ad · Muted"
                activeAppProfile == AppActionProfile.TAP_ONLY -> "Chero · Tap Only"
                detectionMode == DetectionMode.ADS_AND_EPISODES -> "Chero · Auto-Ep"
                else -> "Chero · On"
            }
            EnginePhase.USER_INTERACTING -> "Chero · Holding"
            EnginePhase.COUNTDOWN_ACTIVE -> if (detectionMode == DetectionMode.FIXED_TIMER) {
                "Swipe · ${remainingSeconds ?: 0}s"
            } else {
                "Ad · ${remainingSeconds ?: 0}s"
            }
            EnginePhase.SETTLING -> if (isEpisodeAction) "Next ep..." else "Skipping..."
            EnginePhase.COOLDOWN -> if (activeAppProfile == AppActionProfile.TAP_ONLY) {
                "Skipped · ${remainingSeconds ?: 0}s"
            } else {
                "Next video · ${remainingSeconds ?: 0}s"
            }
            EnginePhase.PAUSED -> "Chero · Paused"
            EnginePhase.WAITING_FOR_APP -> "Chero · Ready"
            EnginePhase.SERVICE_OFF -> "Chero · Off"
        }
    }

    fun menuStatusLabel(
        phase: EnginePhase,
        remainingSeconds: Int?,
        detectionMode: DetectionMode,
        isEpisodeAction: Boolean = false,
        activeAppProfile: AppActionProfile = AppActionProfile.SWIPE_AND_TAP,
        isAdMuted: Boolean = false
    ): String {
        return when (phase) {
            EnginePhase.WATCHING -> when {
                isAdMuted -> "Ad muted (waiting for Skip)"
                activeAppProfile == AppActionProfile.TAP_ONLY -> "Watching (Tap Skip Only)"
                detectionMode == DetectionMode.ADS_AND_EPISODES -> "Watching ads & episodes"
                else -> "Watching for ads"
            }
            EnginePhase.USER_INTERACTING -> if (detectionMode == DetectionMode.ADS_AND_EPISODES) {
                "Holding auto-next"
            } else {
                "Paused while interacting"
            }
            EnginePhase.COUNTDOWN_ACTIVE -> if (detectionMode == DetectionMode.FIXED_TIMER) {
                "Next swipe: ${remainingSeconds ?: 0}s"
            } else {
                "Ad timer: ${remainingSeconds ?: 0}s"
            }
            EnginePhase.SETTLING -> if (isEpisodeAction) "Advancing episode..." else "Skipping ad..."
            EnginePhase.COOLDOWN -> "Next episode: ${remainingSeconds ?: 0}s"
            EnginePhase.PAUSED -> "Chero paused"
            EnginePhase.WAITING_FOR_APP -> "Standby"
            EnginePhase.SERVICE_OFF -> "Service off"
        }
    }
}

/**
 * A short-lived action the pill offers right after something happened:
 * [UNDO] after an automatic swipe, then [NEVER_SKIP] after the user undid it.
 */
enum class PillOffer(val chipLabel: String, val description: String) {
    UNDO("Undo", "Undo last skip"),
    NEVER_SKIP("Never skip…", "Never skip this video again")
}

/**
 * Manages Chero's accessibility overlays via TYPE_ACCESSIBILITY_OVERLAY
 * (no extra SYSTEM_ALERT_WINDOW permission required):
 * 1. Compact quick-action menu opened by Android's floating Accessibility Shortcut button.
 * 2. Minimal status pill (when Accessibility button is active, only shown during ad countdown/skip/cooldown;
 *    falls back to full draggable pill if the system Accessibility button is turned off).
 * 3. Lightweight invisible keep-awake window so FLAG_KEEP_SCREEN_ON persists in TikTok even when the pill is hidden.
 * 4. Exposes live screen bounds so on-device OCR excludes Chero's own overlay with zero flicker.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onToggleAutoNextEpisode: () -> Unit = {},
    private val onSwipeNow: () -> Unit,
    private val onLaunchTikTok: () -> Unit = {},
    private val onCaptureScreenText: () -> Unit,
    private val onPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    private val onUndoLastSwipe: () -> Unit = {},
    private val onNeverSkipThis: () -> Unit = {}
) {
    companion object {
        private const val MENU_AUTO_DISMISS_MS = 6000L
        private const val MENU_OUTSIDE_TOUCH_GRACE_MS = 220L
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val locationBuffer = IntArray(2)

    // Draggable compact status pill
    private var rootContainer: LinearLayout? = null
    private var statusDot: View? = null
    private var statusText: TextView? = null
    private var expandButton: TextView? = null
    private var actionPanel: LinearLayout? = null
    private var pillEpisodeModeChip: TextView? = null
    private var pillOfferChip: TextView? = null
    private var renderedChipOffer: PillOffer? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    private var isExpanded = false
    private var isDragging = false
    private var isDimmed = false
    private var lastDotColor: Int? = null
    private var lastLabel: String? = null

    // Accessibility-button quick-action menu card
    private var menuContainer: LinearLayout? = null
    private var menuStatusDot: View? = null
    private var menuStatusTitle: TextView? = null
    private var menuStatusSubtitle: TextView? = null
    private var menuPauseButton: TextView? = null
    private var menuEpisodeModeButton: TextView? = null
    private var menuPrimaryContextButton: TextView? = null
    private var menuCaptureButton: TextView? = null
    private var menuUndoButton: TextView? = null
    private var menuNeverSkipButton: TextView? = null
    private var isMenuAttached = false
    private var menuOpenedAtMs: Long = 0L

    // Independent 1x1 invisible keep-awake window so screen stays awake even when pill is hidden
    private var keepAwakeView: View? = null
    private var isKeepAwakeAttached = false

    private var accessibilityButtonAvailable = false
    private var latestRuntime: CheroRuntimeState = CheroRuntimeState()
    private var latestSettings: CheroSettings = CheroSettings()

    private val menuAutoDismissRunnable = Runnable {
        dismissQuickActionMenuInternal()
    }

    // Current pill offer and its expiry in SystemClock.uptimeMillis() time (main thread only)
    private var activeOffer: PillOffer? = null
    private var offerUntilUptimeMs: Long = 0L

    private val offerExpiryRunnable = Runnable {
        activeOffer = null
        offerUntilUptimeMs = 0L
        reconcileOverlays(latestRuntime, latestSettings)
    }

    private fun currentOffer(): PillOffer? {
        return activeOffer?.takeIf { SystemClock.uptimeMillis() < offerUntilUptimeMs }
    }

    /** Main thread: drops the current offer and runs its action. */
    private fun acceptOffer(offer: PillOffer) {
        mainHandler.removeCallbacks(offerExpiryRunnable)
        activeOffer = null
        offerUntilUptimeMs = 0L
        when (offer) {
            PillOffer.UNDO -> onUndoLastSwipe()
            PillOffer.NEVER_SKIP -> onNeverSkipThis()
        }
        reconcileOverlays(latestRuntime, latestSettings)
    }

    @Volatile
    private var lastOverlayBounds: Rect? = null

    fun getOverlayScreenBounds(): Rect? = lastOverlayBounds?.let { Rect(it) }

    fun setAccessibilityButtonAvailable(
        available: Boolean,
        runtime: CheroRuntimeState,
        settings: CheroSettings
    ) {
        mainHandler.post {
            accessibilityButtonAvailable = available
            latestRuntime = runtime
            latestSettings = settings
            reconcileOverlays(runtime, settings)
        }
    }

    fun toggleQuickActionMenu(runtime: CheroRuntimeState, settings: CheroSettings) {
        mainHandler.post {
            latestRuntime = runtime
            latestSettings = settings
            if (isMenuAttached) {
                dismissQuickActionMenuInternal()
            } else {
                showQuickActionMenuInternal(runtime, settings)
            }
        }
    }

    fun update(runtime: CheroRuntimeState, settings: CheroSettings) {
        mainHandler.post {
            latestRuntime = runtime
            latestSettings = settings
            reconcileOverlays(runtime, settings)
        }
    }

    /** Shows [offer] on the pill (and quick menu) for [windowMs], replacing any other offer. */
    fun offer(offer: PillOffer, windowMs: Long) {
        mainHandler.post {
            mainHandler.removeCallbacks(offerExpiryRunnable)
            activeOffer = offer
            offerUntilUptimeMs = SystemClock.uptimeMillis() + windowMs
            mainHandler.postDelayed(offerExpiryRunnable, windowMs)
            reconcileOverlays(latestRuntime, latestSettings)
        }
    }

    /** Withdraws [offer] if it is the one showing, or any offer when [offer] is null. */
    fun clearOffer(offer: PillOffer? = null) {
        mainHandler.post {
            if (activeOffer == null) return@post
            if (offer != null && activeOffer != offer) return@post
            mainHandler.removeCallbacks(offerExpiryRunnable)
            activeOffer = null
            offerUntilUptimeMs = 0L
            reconcileOverlays(latestRuntime, latestSettings)
        }
    }

    fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun destroy() {
        mainHandler.post {
            mainHandler.removeCallbacks(menuAutoDismissRunnable)
            mainHandler.removeCallbacks(offerExpiryRunnable)
            activeOffer = null
            offerUntilUptimeMs = 0L
            detachMenu()
            detachPill()
            detachKeepAwake()
        }
    }

    private fun isInTargetApp(runtime: CheroRuntimeState, settings: CheroSettings): Boolean {
        return runtime.phase == EnginePhase.WATCHING ||
            runtime.phase == EnginePhase.USER_INTERACTING ||
            runtime.phase == EnginePhase.COUNTDOWN_ACTIVE ||
            runtime.phase == EnginePhase.SETTLING ||
            runtime.phase == EnginePhase.COOLDOWN ||
            (runtime.phase == EnginePhase.PAUSED &&
                (settings.allowAnyAppForTesting || settings.targetPackages.contains(runtime.activePackage)))
    }

    private fun reconcileOverlays(runtime: CheroRuntimeState, settings: CheroSettings) {
        val inTargetApp = isInTargetApp(runtime, settings)

        // Keep screen awake independently of pill visibility while watching TikTok
        val wantKeepAwake = settings.keepScreenAwake && settings.monitoringEnabled && inTargetApp
        updateKeepAwake(wantKeepAwake)

        if (isMenuAttached) {
            renderQuickActionMenu(runtime, settings, inTargetApp)
        }

        val shouldShowPill = FloatingPillPolicy.shouldShowPill(
            isMenuAttached = isMenuAttached,
            showFloatingPill = settings.showFloatingPill,
            accessibilityButtonAvailable = accessibilityButtonAvailable,
            onlyShowPillInTargetApp = settings.onlyShowPillInTargetApp,
            inTargetApp = inTargetApp,
            phase = runtime.phase,
            actionOffered = currentOffer() != null
        )

        if (!shouldShowPill) {
            detachPill()
        } else {
            ensurePillAttached(settings)
            renderPillState(runtime, settings)
        }

        refreshOverlayBounds()
    }

    private fun updateKeepAwake(wantKeepAwake: Boolean) {
        if (wantKeepAwake == isKeepAwakeAttached) return
        if (wantKeepAwake) {
            val view = View(context)
            val params = WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            try {
                windowManager.addView(view, params)
                keepAwakeView = view
                isKeepAwakeAttached = true
            } catch (_: Throwable) {
                keepAwakeView = null
                isKeepAwakeAttached = false
            }
        } else {
            detachKeepAwake()
        }
    }

    private fun detachKeepAwake() {
        if (!isKeepAwakeAttached) return
        try {
            keepAwakeView?.let { windowManager.removeView(it) }
        } catch (_: Throwable) {
        }
        keepAwakeView = null
        isKeepAwakeAttached = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showQuickActionMenuInternal(runtime: CheroRuntimeState, settings: CheroSettings) {
        val inTargetApp = isInTargetApp(runtime, settings)

        if (!isMenuAttached) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = roundedBg(
                    fillColor = Color.parseColor("#F514161A"),
                    radiusPx = dp(12).toFloat(),
                    strokeColor = Color.parseColor("#2EFFFFFF")
                )
                elevation = dp(3).toFloat()
            }

            // Live status header row
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                    marginEnd = dp(8)
                }
                background = circleBg(Color.parseColor("#22C55E"))
            }

            val title = TextView(context).apply {
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }

            headerRow.addView(dot)
            headerRow.addView(title)

            val subtitle = TextView(context).apply {
                setTextColor(Color.parseColor("#A6B0BF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(dp(17), dp(2), 0, dp(10))
            }

            val divider = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply {
                    bottomMargin = dp(10)
                }
                setBackgroundColor(Color.parseColor("#242934"))
            }

            val undoBtn = makeMenuButton(
                title = "Undo Last Skip",
                fillColor = Color.parseColor("#20242C"),
                textColor = Color.parseColor("#F8FAFC"),
                iconRes = R.drawable.ic_lucide_rotate_ccw,
                bottomMarginDp = 8
            ) {
                dismissQuickActionMenuInternal()
                if (currentOffer() == PillOffer.UNDO) acceptOffer(PillOffer.UNDO)
            }

            val neverSkipBtn = makeMenuButton(
                title = "Never Skip This…",
                fillColor = Color.parseColor("#20242C"),
                textColor = Color.parseColor("#F8FAFC"),
                iconRes = R.drawable.ic_lucide_check,
                bottomMarginDp = 8
            ) {
                dismissQuickActionMenuInternal()
                if (currentOffer() == PillOffer.NEVER_SKIP) acceptOffer(PillOffer.NEVER_SKIP)
            }

            val pauseBtn = makeMenuButton(
                title = "Pause Auto-Swipe",
                fillColor = Color.parseColor("#F8FAFC"),
                textColor = Color.parseColor("#14161A"),
                iconRes = R.drawable.ic_lucide_pause,
                bottomMarginDp = 8
            ) {
                dismissQuickActionMenuInternal()
                onTogglePause()
            }

            val episodeModeBtn = makeMenuButton(
                title = "Auto-Next Ep: Off",
                fillColor = Color.parseColor("#20242C"),
                textColor = Color.parseColor("#F8FAFC"),
                iconRes = R.drawable.ic_lucide_play,
                bottomMarginDp = 8
            ) {
                dismissQuickActionMenuInternal()
                onToggleAutoNextEpisode()
            }

            val contextBtn = makeMenuButton(
                title = "Swipe Now",
                fillColor = Color.parseColor("#20242C"),
                textColor = Color.parseColor("#F8FAFC"),
                iconRes = R.drawable.ic_lucide_chevrons_up,
                bottomMarginDp = 8
            ) {
                val currentlyInTarget = isInTargetApp(latestRuntime, latestSettings)
                dismissQuickActionMenuInternal()
                if (currentlyInTarget) {
                    onSwipeNow()
                } else {
                    onLaunchTikTok()
                }
            }

            val captureBtn = makeMenuButton(
                title = "Save Ad Text",
                fillColor = Color.parseColor("#20242C"),
                textColor = Color.parseColor("#F8FAFC"),
                iconRes = R.drawable.ic_lucide_scan_text,
                bottomMarginDp = 8
            ) {
                dismissQuickActionMenuInternal()
                onCaptureScreenText()
            }

            val openCheroBtn = makeMenuButton(
                title = "Open Chero",
                fillColor = Color.parseColor("#20242C"),
                textColor = Color.parseColor("#D1D9E6"),
                iconRes = R.drawable.ic_lucide_external_link,
                bottomMarginDp = 0
            ) {
                dismissQuickActionMenuInternal()
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(intent)
            }

            card.addView(headerRow)
            card.addView(subtitle)
            card.addView(divider)
            card.addView(undoBtn)
            card.addView(neverSkipBtn)
            card.addView(pauseBtn)
            card.addView(episodeModeBtn)
            card.addView(contextBtn)
            card.addView(captureBtn)
            card.addView(openCheroBtn)

            card.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    if (SystemClock.uptimeMillis() - menuOpenedAtMs >= MENU_OUTSIDE_TOUCH_GRACE_MS) {
                        dismissQuickActionMenuInternal()
                    }
                    true
                } else {
                    false
                }
            }

            card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                refreshOverlayBounds()
            }

            val params = WindowManager.LayoutParams(
                dp(216),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                x = dp(12)
                y = 0
            }

            try {
                windowManager.addView(card, params)
                menuContainer = card
                menuStatusDot = dot
                menuStatusTitle = title
                menuStatusSubtitle = subtitle
                menuPauseButton = pauseBtn
                menuEpisodeModeButton = episodeModeBtn
                menuPrimaryContextButton = contextBtn
                menuCaptureButton = captureBtn
                menuUndoButton = undoBtn
                menuNeverSkipButton = neverSkipBtn
                isMenuAttached = true
                menuOpenedAtMs = SystemClock.uptimeMillis()
                card.post { refreshOverlayBounds() }
            } catch (_: Throwable) {
                isMenuAttached = false
            }
        }

        if (isMenuAttached) {
            // Hide status pill while the menu is open so overlays never stack
            detachPill()
            renderQuickActionMenu(runtime, settings, inTargetApp)
            resetMenuAutoDismiss()
        }
    }

    private fun renderQuickActionMenu(
        runtime: CheroRuntimeState,
        settings: CheroSettings,
        inTargetApp: Boolean
    ) {
        val dotColor = phaseDotColor(runtime.phase)
        val statusLabel = FloatingPillPolicy.menuStatusLabel(
            phase = runtime.phase,
            remainingSeconds = runtime.remainingSeconds,
            detectionMode = settings.detectionMode,
            isEpisodeAction = runtime.isEpisodeActionPending,
            activeAppProfile = runtime.activeAppProfile,
            isAdMuted = runtime.isAdMuted
        )

        menuStatusDot?.background = circleBg(dotColor)
        menuStatusTitle?.text = statusLabel
        val sleepEndsAt = CheroRepository.sleepTimerEndsAtMs.value
        val now = System.currentTimeMillis()
        menuStatusSubtitle?.text = if (SleepTimerPolicy.isActive(sleepEndsAt, now)) {
            "Swipes today: ${runtime.swipesToday} · Sleep in ${SleepTimerPolicy.formatShort(SleepTimerPolicy.remainingMs(sleepEndsAt, now))}"
        } else {
            "Swipes today: ${runtime.swipesToday}"
        }

        val isMonitoring = settings.monitoringEnabled
        menuPauseButton?.let { btn ->
            val label = if (isMonitoring) "Pause Auto-Swipe" else "Resume Auto-Swipe"
            val iconRes = if (isMonitoring) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_play
            btn.text = label
            applyButtonIcon(btn, iconRes, Color.parseColor("#14161A"))
        }

        val isAutoEp = settings.detectionMode == DetectionMode.ADS_AND_EPISODES
        menuEpisodeModeButton?.let { btn ->
            btn.text = if (isAutoEp) "Auto-Next Ep: On" else "Auto-Next Ep: Off"
            applyButtonIcon(
                btn,
                if (isAutoEp) R.drawable.ic_lucide_check else R.drawable.ic_lucide_play,
                Color.parseColor("#F8FAFC")
            )
        }

        menuPrimaryContextButton?.let { btn ->
            if (inTargetApp) {
                btn.text = "Swipe Now"
                applyButtonIcon(btn, R.drawable.ic_lucide_chevrons_up, Color.parseColor("#F8FAFC"))
            } else {
                val targetLabel = TargetAppCatalog.resolvePrimaryTargetApp(context, settings)?.label ?: "Target App"
                btn.text = "Launch $targetLabel"
                applyButtonIcon(btn, R.drawable.ic_lucide_arrow_up_right, Color.parseColor("#F8FAFC"))
            }
        }

        menuCaptureButton?.visibility = if (inTargetApp || settings.allowAnyAppForTesting) {
            View.VISIBLE
        } else {
            View.GONE
        }

        val offer = if (inTargetApp) currentOffer() else null
        menuUndoButton?.visibility = if (offer == PillOffer.UNDO) View.VISIBLE else View.GONE
        menuNeverSkipButton?.visibility = if (offer == PillOffer.NEVER_SKIP) View.VISIBLE else View.GONE
    }

    private fun resetMenuAutoDismiss() {
        mainHandler.removeCallbacks(menuAutoDismissRunnable)
        mainHandler.postDelayed(menuAutoDismissRunnable, MENU_AUTO_DISMISS_MS)
    }

    private fun dismissQuickActionMenuInternal() {
        mainHandler.removeCallbacks(menuAutoDismissRunnable)
        if (!isMenuAttached) return
        detachMenu()
        reconcileOverlays(latestRuntime, latestSettings)
    }

    private fun detachMenu() {
        if (!isMenuAttached) return
        try {
            menuContainer?.let { windowManager.removeView(it) }
        } catch (_: Throwable) {
        }
        menuContainer = null
        menuStatusDot = null
        menuStatusTitle = null
        menuStatusSubtitle = null
        menuPauseButton = null
        menuEpisodeModeButton = null
        menuPrimaryContextButton = null
        menuCaptureButton = null
        menuUndoButton = null
        menuNeverSkipButton = null
        isMenuAttached = false
        refreshOverlayBounds()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensurePillAttached(settings: CheroSettings) {
        if (isAttached) return

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        val pillRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            background = roundedBg(Color.parseColor("#EB14161A"), dp(20).toFloat(), Color.parseColor("#2EFFFFFF"))
            elevation = dp(2).toFloat()
        }

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(8)
            }
            background = circleBg(Color.parseColor("#22C55E"))
        }

        val label = TextView(context).apply {
            text = "Chero"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, 0, dp(8), 0)
        }

        val chevron = TextView(context).apply {
            text = "▾"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(6), dp(2), dp(4), dp(2))
            setOnClickListener {
                if (accessibilityButtonAvailable) {
                    showQuickActionMenuInternal(latestRuntime, latestSettings)
                } else {
                    isExpanded = !isExpanded
                    actionPanel?.visibility = if (isExpanded) View.VISIBLE else View.GONE
                    text = if (isExpanded) "▴" else "▾"
                    if (isExpanded) {
                        applyAlpha(dim = false)
                    }
                    root.post { refreshOverlayBounds() }
                }
            }
        }

        // High-contrast offer chip ("Undo", then "Never skip…"), only visible for a few seconds.
        // It consumes its own touches, so tapping it never toggles pause or starts a drag.
        val offerChip = TextView(context).apply {
            setTextColor(Color.parseColor("#14161A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(10), dp(4), dp(12), dp(4))
            background = solidRoundedBg(Color.parseColor("#F8FAFC"), dp(18).toFloat())
            compoundDrawablePadding = dp(6)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(4)
            }
            setOnClickListener {
                val offer = currentOffer() ?: return@setOnClickListener
                visibility = View.GONE
                acceptOffer(offer)
            }
        }

        pillRow.addView(dot)
        pillRow.addView(label)
        pillRow.addView(offerChip)
        pillRow.addView(chevron)

        // Expandable quick actions drawer (used in fallback mode when Accessibility button is disabled)
        val drawer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = roundedBg(Color.parseColor("#F214161A"), dp(12).toFloat(), Color.parseColor("#2EFFFFFF"))
            elevation = dp(3).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }

        val episodeChip = makeActionChip(
            if (settings.detectionMode == DetectionMode.ADS_AND_EPISODES) "Auto-Next Ep: On" else "Auto-Next Ep: Off",
            "#F8FAFC",
            R.drawable.ic_lucide_play
        ) {
            isExpanded = false
            drawer.visibility = View.GONE
            chevron.text = "▾"
            onToggleAutoNextEpisode()
        }
        pillEpisodeModeChip = episodeChip
        drawer.addView(episodeChip)
        drawer.addView(makeActionChip("Skip Now", "#F8FAFC", R.drawable.ic_lucide_chevrons_up) {
            isExpanded = false
            drawer.visibility = View.GONE
            chevron.text = "▾"
            onSwipeNow()
        })
        drawer.addView(makeActionChip("Save Ad Text", "#F8FAFC", R.drawable.ic_lucide_scan_text) {
            isExpanded = false
            drawer.visibility = View.GONE
            chevron.text = "▾"
            onCaptureScreenText()
        })
        drawer.addView(makeActionChip("Open Chero", "#CBD5E1", R.drawable.ic_lucide_external_link) {
            isExpanded = false
            drawer.visibility = View.GONE
            chevron.text = "▾"
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(intent)
        })

        root.addView(pillRow)
        root.addView(drawer)

        val (startX, startY) = clampOffsets(
            rawX = if (settings.pillOffsetX >= 0) settings.pillOffsetX else dp(12),
            rawY = if (settings.pillOffsetY >= 0) settings.pillOffsetY else dp(110),
            viewW = dp(150),
            viewH = dp(44)
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = startX
            y = startY
        }

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            refreshOverlayBounds()
        }

        // Smooth drag-or-tap touch handler on the main pill
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        pillRow.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    applyAlpha(dim = false)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (initialTouchX - event.rawX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        isDragging = true
                    }
                    if (isDragging && isAttached) {
                        val (clampedX, clampedY) = clampOffsets(
                            rawX = initialX + dx,
                            rawY = initialY + dy,
                            viewW = root.width.coerceAtLeast(dp(120)),
                            viewH = root.height.coerceAtLeast(dp(44))
                        )
                        params.x = clampedX
                        params.y = clampedY
                        try {
                            windowManager.updateViewLayout(root, params)
                            refreshOverlayBounds()
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = isDragging
                    isDragging = false
                    if (wasDragging) {
                        refreshOverlayBounds()
                        onPositionChanged(params.x, params.y)
                    } else if (event.action == MotionEvent.ACTION_UP) {
                        onTogglePause()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(root, params)
            rootContainer = root
            statusDot = dot
            statusText = label
            expandButton = chevron
            actionPanel = drawer
            pillOfferChip = offerChip
            renderedChipOffer = null
            layoutParams = params
            isAttached = true
            lastDotColor = null
            lastLabel = null
            root.post { refreshOverlayBounds() }
        } catch (_: Throwable) {
            isAttached = false
            lastOverlayBounds = null
        }
    }

    private fun renderPillState(runtime: CheroRuntimeState, settings: CheroSettings) {
        val dotColor = phaseDotColor(runtime.phase)
        val label = FloatingPillPolicy.pillLabel(
            phase = runtime.phase,
            remainingSeconds = runtime.remainingSeconds,
            detectionMode = settings.detectionMode,
            isEpisodeAction = runtime.isEpisodeActionPending,
            activeAppProfile = runtime.activeAppProfile,
            isAdMuted = runtime.isAdMuted
        )

        if (lastDotColor != dotColor) {
            lastDotColor = dotColor
            statusDot?.background = circleBg(dotColor)
        }
        if (lastLabel != label) {
            lastLabel = label
            statusText?.text = label
        }

        val isAutoEp = settings.detectionMode == DetectionMode.ADS_AND_EPISODES
        pillEpisodeModeChip?.text = if (isAutoEp) "Auto-Next Ep: On" else "Auto-Next Ep: Off"

        val offer = currentOffer()
        pillOfferChip?.let { chip ->
            if (offer != null && offer != renderedChipOffer) {
                chip.text = offer.chipLabel
                chip.contentDescription = offer.description
                val iconRes = when (offer) {
                    PillOffer.UNDO -> R.drawable.ic_lucide_rotate_ccw
                    PillOffer.NEVER_SKIP -> R.drawable.ic_lucide_check
                }
                applyButtonIcon(chip, iconRes, Color.parseColor("#14161A"))
            }
            renderedChipOffer = offer
            val wanted = if (offer != null) View.VISIBLE else View.GONE
            if (chip.visibility != wanted) chip.visibility = wanted
        }
        val actionOffered = offer != null

        val shouldDim = FloatingPillPolicy.shouldDimPill(
            dimPillWhileWatching = settings.dimPillWhileWatching,
            phase = runtime.phase,
            isExpanded = isExpanded,
            isDragging = isDragging,
            actionOffered = actionOffered
        )
        applyAlpha(dim = shouldDim)
    }

    private fun phaseDotColor(phase: EnginePhase): Int {
        return when (phase) {
            EnginePhase.WATCHING -> Color.parseColor("#22C55E")
            EnginePhase.USER_INTERACTING -> Color.parseColor("#94A3B8")
            EnginePhase.COUNTDOWN_ACTIVE -> Color.parseColor("#F59E0B")
            EnginePhase.SETTLING -> Color.parseColor("#F59E0B")
            EnginePhase.COOLDOWN -> Color.parseColor("#38BDF8")
            EnginePhase.PAUSED -> Color.parseColor("#94A3B8")
            else -> Color.parseColor("#64748B")
        }
    }

    private fun applyAlpha(dim: Boolean) {
        val root = rootContainer ?: return
        if (dim == isDimmed) return
        isDimmed = dim
        val targetAlpha = if (dim) 0.42f else 1.0f
        root.animate().alpha(targetAlpha).setDuration(220L).start()
    }

    private fun refreshOverlayBounds() {
        val activeView: View? = when {
            isMenuAttached -> menuContainer
            isAttached -> rootContainer
            else -> null
        }
        if (activeView == null || activeView.width <= 0 || activeView.height <= 0) {
            lastOverlayBounds = null
            return
        }
        try {
            activeView.getLocationOnScreen(locationBuffer)
            val pad = dp(8)
            val left = (locationBuffer[0] - pad).coerceAtLeast(0)
            val top = (locationBuffer[1] - pad).coerceAtLeast(0)
            val right = locationBuffer[0] + activeView.width + pad
            val bottom = locationBuffer[1] + activeView.height + pad
            lastOverlayBounds = Rect(left, top, right, bottom)
        } catch (_: Throwable) {
        }
    }

    private fun clampOffsets(rawX: Int, rawY: Int, viewW: Int, viewH: Int): Pair<Int, Int> {
        val (screenW, screenH) = getScreenDimensions()
        val maxX = (screenW - viewW - dp(8)).coerceAtLeast(dp(12))
        val maxY = (screenH - viewH - dp(48)).coerceAtLeast(dp(110))
        return rawX.coerceIn(0, maxX) to rawY.coerceIn(dp(32), maxY)
    }

    private fun getScreenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = windowManager.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun detachPill() {
        if (!isAttached) return
        try {
            rootContainer?.let { windowManager.removeView(it) }
        } catch (_: Throwable) {
        }
        rootContainer = null
        statusDot = null
        statusText = null
        expandButton = null
        actionPanel = null
        pillOfferChip = null
        renderedChipOffer = null
        layoutParams = null
        isAttached = false
        isExpanded = false
        isDragging = false
        isDimmed = false
        lastDotColor = null
        lastLabel = null
        refreshOverlayBounds()
    }

    private fun makeMenuButton(
        title: String,
        fillColor: Int,
        textColor: Int,
        @DrawableRes iconRes: Int,
        bottomMarginDp: Int,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = title
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = solidRoundedBg(fillColor, dp(8).toFloat())
            compoundDrawablePadding = dp(10)
            applyButtonIcon(this, iconRes, textColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(bottomMarginDp)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun applyButtonIcon(target: TextView, @DrawableRes iconRes: Int, tintColor: Int) {
        val icon = ContextCompat.getDrawable(context, iconRes)?.mutate()?.apply {
            setTint(tintColor)
            setBounds(0, 0, dp(16), dp(16))
        }
        target.setCompoundDrawablesRelative(icon, null, null, null)
    }

    private fun makeActionChip(
        title: String,
        colorHex: String,
        @DrawableRes iconRes: Int,
        onClick: () -> Unit
    ): TextView {
        val tintColor = Color.parseColor(colorHex)
        val icon = ContextCompat.getDrawable(context, iconRes)?.mutate()?.apply {
            setTint(tintColor)
            setBounds(0, 0, dp(15), dp(15))
        }
        return TextView(context).apply {
            text = title
            setTextColor(tintColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setCompoundDrawablesRelative(icon, null, null, null)
            compoundDrawablePadding = dp(8)
            setOnClickListener { onClick() }
        }
    }

    private fun solidRoundedBg(fillColor: Int, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
        }
    }

    private fun roundedBg(fillColor: Int, radiusPx: Float, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun circleBg(fillColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
