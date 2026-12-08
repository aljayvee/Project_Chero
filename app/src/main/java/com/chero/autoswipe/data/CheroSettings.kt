package com.chero.autoswipe.data

import android.view.KeyEvent

enum class DetectionMode(val label: String) {
    SMART_AD_COUNTDOWN("Auto-Detect Ads"),
    /** Episode auto-next runs only in TikTok and short-drama apps ([AppContentCategory.SHORT_DRAMA]). */
    ADS_AND_EPISODES("Ads + Auto-Next Episode"),
    /**
     * Everything [ADS_AND_EPISODES] does, plus auto-swiping YouTube Shorts and Facebook Reels
     * when the short loops or is about to end ([AppContentCategory.SOCIAL_SHORTS]).
     */
    ADS_EPISODES_SHORTS("Ads + Ep + Shorts"),
    FIXED_TIMER("Timed Swipe");

    /** True for the modes that advance finished episodes (and, for [ADS_EPISODES_SHORTS], shorts). */
    val isAutoNext: Boolean
        get() = this == ADS_AND_EPISODES || this == ADS_EPISODES_SHORTS

    /** Quick-menu toggle order: Ads only -> Ads + Ep -> Ads + Ep + Shorts -> Ads only. */
    fun nextAutoNextMode(): DetectionMode = when (this) {
        ADS_AND_EPISODES -> ADS_EPISODES_SHORTS
        ADS_EPISODES_SHORTS -> SMART_AD_COUNTDOWN
        SMART_AD_COUNTDOWN, FIXED_TIMER -> ADS_AND_EPISODES
    }
}

/**
 * What kind of video app a package is, which decides which auto-next features apply in it.
 */
enum class AppContentCategory {
    /** TikTok, Douyin, and vertical short-drama apps (DramaBox, ReelShort, ...). Also unknown apps. */
    SHORT_DRAMA,

    /** Social apps mixing long videos with a Shorts / Reels feed: YouTube, Facebook, Instagram. */
    SOCIAL_SHORTS,

    /** Long-form streaming apps (Bilibili, iQIYI, WeTV, Viu, Loklok). */
    LONG_FORM
}

enum class AppActionProfile(val label: String) {
    AUTO("Auto"),
    TAP_ONLY("Tap Only"),
    SWIPE_AND_TAP("Swipe + Tap");

    fun next(): AppActionProfile = when (this) {
        AUTO -> TAP_ONLY
        TAP_ONLY -> SWIPE_AND_TAP
        SWIPE_AND_TAP -> AUTO
    }
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class WaveSensorMode(val label: String, val shortLabel: String) {
    AUTO("Auto (Proximity + Light)", "Auto"),
    PROXIMITY_ONLY("Proximity sensor only", "Proximity"),
    LIGHT_ONLY("Light shadow only", "Light"),
    CAMERA_DIRECTIONAL("Front camera (Wave Up / Down)", "Camera")
}

/**
 * Actions that a hardware button, Bluetooth media remote, or USB/Bluetooth adaptive switch
 * can trigger inside targeted video apps.
 */
enum class SwitchAction(val label: String, val shortLabel: String) {
    NONE("Disabled", "Off"),
    NEXT_VIDEO("Next video (Swipe up)", "Next"),
    PREVIOUS_VIDEO("Previous video (Swipe down)", "Previous"),
    PLAY_PAUSE_VIDEO("Play / Pause video", "Play/Pause"),
    VOLUME_UP("Volume up", "Vol +"),
    VOLUME_DOWN("Volume down", "Vol -"),
    TOGGLE_MUTE("Mute / Unmute media", "Mute"),
    TOGGLE_AUTO_SWIPE("Pause / Resume Chero", "Pause Chero"),
    UNDO_SKIP("Undo last skip", "Undo")
}

enum class HandGesture(val label: String) {
    PALM_OPEN("Palm open"),
    PEACE_SIGN("Peace sign"),
    THREE_FINGER("3-finger sign"),
    CLOSED_PALM("Closed palm"),
    THUMB_UP("Thumb up"),
    THUMB_DOWN("Thumb down"),
    PINCH_IN("Pinch-in"),
    PINCH_OUT("Pinch-out")
}

enum class HandGestureSensitivity(
    val label: String,
    val summary: String,
    val holdConfirmMs: Long,
    val pinchHoldMs: Long,
    val cooldownMs: Long
) {
    FAST(
        label = "Fast",
        summary = "Quick response (0.25s hold, 0.8s cooldown)",
        holdConfirmMs = 250L,
        pinchHoldMs = 130L,
        cooldownMs = 800L
    ),
    BALANCED(
        label = "Balanced",
        summary = "Everyday comfort (0.40s hold, 1.0s cooldown)",
        holdConfirmMs = 400L,
        pinchHoldMs = 170L,
        cooldownMs = 1_000L
    ),
    STEADY(
        label = "Steady",
        summary = "Tremor-tolerant (0.65s hold, 1.45s cooldown)",
        holdConfirmMs = 650L,
        pinchHoldMs = 240L,
        cooldownMs = 1_450L
    )
}

enum class HeadGesture(val label: String) {
    TURN_RIGHT("Head turn right"),
    TURN_LEFT("Head turn left"),
    NOD_DOWN("Head nod down"),
    TILT_UP("Head tilt up")
}

enum class HeadMotionSensitivity(
    val label: String,
    val summary: String,
    val yawThresholdDeg: Float,
    val pitchThresholdDeg: Float,
    val holdConfirmMs: Long,
    val cooldownMs: Long
) {
    LIGHT(
        label = "Light",
        summary = "Small range of motion (13 deg turn, 11 deg nod, 0.18s hold)",
        yawThresholdDeg = 13f,
        pitchThresholdDeg = 11f,
        holdConfirmMs = 180L,
        cooldownMs = 1_100L
    ),
    BALANCED(
        label = "Balanced",
        summary = "Everyday comfort (18 deg turn, 15 deg nod, 0.26s hold)",
        yawThresholdDeg = 18f,
        pitchThresholdDeg = 15f,
        holdConfirmMs = 260L,
        cooldownMs = 1_400L
    ),
    STEADY(
        label = "Steady",
        summary = "Tremor-tolerant (24 deg turn, 20 deg nod, 0.42s hold)",
        yawThresholdDeg = 24f,
        pitchThresholdDeg = 20f,
        holdConfirmMs = 420L,
        cooldownMs = 1_800L
    )
}

object HardwareKeyLabels {
    /**
     * Reserved system keys that Chero never intercepts or binds so device navigation and
     * power controls always remain available.
     */
    val RESERVED_KEY_CODES: Set<Int> = setOf(
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_POWER,
        KeyEvent.KEYCODE_APP_SWITCH,
        KeyEvent.KEYCODE_NOTIFICATION,
        KeyEvent.KEYCODE_SLEEP,
        KeyEvent.KEYCODE_WAKEUP,
        KeyEvent.KEYCODE_SOFT_SLEEP
    )

    fun isVolumeKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

    fun isReservedKey(keyCode: Int): Boolean = keyCode in RESERVED_KEY_CODES

    fun labelFor(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> "Volume Up"
        KeyEvent.KEYCODE_VOLUME_DOWN -> "Volume Down"
        KeyEvent.KEYCODE_VOLUME_MUTE -> "Volume Mute"
        KeyEvent.KEYCODE_SPACE -> "Space (Single Switch)"
        KeyEvent.KEYCODE_ENTER -> "Enter (Single Switch)"
        KeyEvent.KEYCODE_NUMPAD_ENTER -> "Numpad Enter"
        KeyEvent.KEYCODE_DPAD_UP -> "D-Pad Up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "D-Pad Down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "D-Pad Left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "D-Pad Right"
        KeyEvent.KEYCODE_DPAD_CENTER -> "D-Pad Center / Select"
        KeyEvent.KEYCODE_PAGE_UP -> "Page Up"
        KeyEvent.KEYCODE_PAGE_DOWN -> "Page Down"
        KeyEvent.KEYCODE_MEDIA_NEXT -> "Media Next"
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Media Previous"
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Media Play / Pause"
        KeyEvent.KEYCODE_MEDIA_PLAY -> "Media Play"
        KeyEvent.KEYCODE_MEDIA_PAUSE -> "Media Pause"
        KeyEvent.KEYCODE_HEADSETHOOK -> "Headset Button"
        KeyEvent.KEYCODE_CAMERA -> "Camera Shutter"
        KeyEvent.KEYCODE_BUTTON_A -> "Gamepad / Switch A"
        KeyEvent.KEYCODE_BUTTON_B -> "Gamepad / Switch B"
        KeyEvent.KEYCODE_BUTTON_X -> "Gamepad / Switch X"
        KeyEvent.KEYCODE_BUTTON_Y -> "Gamepad / Switch Y"
        KeyEvent.KEYCODE_BUTTON_L1 -> "Shoulder L1"
        KeyEvent.KEYCODE_BUTTON_R1 -> "Shoulder R1"
        KeyEvent.KEYCODE_TAB -> "Tab"
        KeyEvent.KEYCODE_ESCAPE -> "Escape"
        KeyEvent.KEYCODE_F1 -> "F1"
        KeyEvent.KEYCODE_F2 -> "F2"
        KeyEvent.KEYCODE_F3 -> "F3"
        KeyEvent.KEYCODE_F4 -> "F4"
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> "Key ${keyCode - KeyEvent.KEYCODE_0}"
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> "Key ${('A'.code + (keyCode - KeyEvent.KEYCODE_A)).toChar()}"
        else -> "Switch Key #$keyCode"
    }
}

enum class EpisodeSensitivity(
    val label: String,
    val summary: String,
    val minWatchBeforeVisualMs: Long,
    val freezeConfirmMs: Long,
    val episodeSettleDelayMs: Long,
    val loopSimilarityThreshold: Float
) {
    FAST(
        label = "Fast",
        summary = "10s watch guard, 2.0s freeze check, 0.9s settle",
        minWatchBeforeVisualMs = 10_000L,
        freezeConfirmMs = 2_000L,
        episodeSettleDelayMs = 900L,
        loopSimilarityThreshold = 0.91f
    ),
    BALANCED(
        label = "Balanced",
        summary = "15s watch guard, 3.0s freeze check, 1.5s settle",
        minWatchBeforeVisualMs = 15_000L,
        freezeConfirmMs = 3_000L,
        episodeSettleDelayMs = 1_500L,
        loopSimilarityThreshold = 0.93f
    ),
    SAFE(
        label = "Safe",
        summary = "22s watch guard, 4.5s freeze check, 2.2s settle",
        minWatchBeforeVisualMs = 22_000L,
        freezeConfirmMs = 4_500L,
        episodeSettleDelayMs = 2_200L,
        loopSimilarityThreshold = 0.95f
    )
}

data class CheroSettings(
    val monitoringEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = false,
    val detectionMode: DetectionMode = DetectionMode.ADS_EPISODES_SHORTS,
    val autoSwipeNoCountdownAds: Boolean = true,
    val tapSkipButtons: Boolean = true,
    val noCountdownSwipeDelayMs: Long = 500L,
    val postCountdownDelayMs: Long = 800L,
    val swipeCooldownMs: Long = 2000L,
    val swipeDurationMs: Long = 200L,
    val swipeStartYFraction: Float = 0.78f,
    val swipeEndYFraction: Float = 0.22f,
    val fixedIntervalSeconds: Int = 30,
    val ocrFallbackEnabled: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val soundOnSwipe: Boolean = true,
    val vibrateOnSwipe: Boolean = true,
    val showFloatingPill: Boolean = true,
    val onlyShowPillInTargetApp: Boolean = true,
    val dimPillWhileWatching: Boolean = true,
    val pillOffsetX: Int = -1,
    val pillOffsetY: Int = -1,
    val allowAnyAppForTesting: Boolean = false,
    val autoPauseWhileInteracting: Boolean = true,
    val proximityWaveEnabled: Boolean = false,
    val waveSensorMode: WaveSensorMode = WaveSensorMode.AUTO,
    val waveDoubleSwipeBackEnabled: Boolean = true,
    val hardwareKeysEnabled: Boolean = false,
    val volumeKeysControlEnabled: Boolean = false,
    val volumeUpAction: SwitchAction = SwitchAction.PREVIOUS_VIDEO,
    val volumeDownAction: SwitchAction = SwitchAction.NEXT_VIDEO,
    val externalSwitchesEnabled: Boolean = true,
    val switchLongPressAction: SwitchAction = SwitchAction.TOGGLE_AUTO_SWIPE,
    val switchDebounceMs: Long = 350L,
    val switchBindings: Map<Int, SwitchAction> = DEFAULT_EXTERNAL_SWITCH_BINDINGS,
    val headMotionEnabled: Boolean = false,
    val headMotionSensitivity: HeadMotionSensitivity = HeadMotionSensitivity.BALANCED,
    val headTurnRightAction: SwitchAction = SwitchAction.NEXT_VIDEO,
    val headTurnLeftAction: SwitchAction = SwitchAction.PREVIOUS_VIDEO,
    val headNodDownAction: SwitchAction = SwitchAction.PLAY_PAUSE_VIDEO,
    val headTiltUpAction: SwitchAction = SwitchAction.NONE,
    val handGestureEnabled: Boolean = false,
    /**
     * When true (recommended on 4 GB phones for minimum battery/RAM), the front camera stays off
     * while watching and wakes for an 8-second window on proximity pass or floating pill tap.
     * When false (default), the front camera stays active with the low-power luma motion gate.
     */
    val handGestureOnDemandWake: Boolean = false,
    /**
     * When true (default), keeping a Volume Up/Down gesture held smoothly slides volume until lowered.
     * When false, Volume Up/Down gestures adjust 1 step per hand raise.
     */
    val handVolumeHoldContinuous: Boolean = true,
    val handGestureSensitivity: HandGestureSensitivity = HandGestureSensitivity.BALANCED,
    val handPalmOpenAction: SwitchAction = SwitchAction.NEXT_VIDEO,
    val handPeaceSignAction: SwitchAction = SwitchAction.PLAY_PAUSE_VIDEO,
    val handThreeFingerAction: SwitchAction = SwitchAction.TOGGLE_MUTE,
    val handClosedPalmAction: SwitchAction = SwitchAction.PREVIOUS_VIDEO,
    val handThumbUpAction: SwitchAction = SwitchAction.VOLUME_UP,
    val handThumbDownAction: SwitchAction = SwitchAction.VOLUME_DOWN,
    val handPinchOutAction: SwitchAction = SwitchAction.NONE,
    val handPinchInAction: SwitchAction = SwitchAction.NONE,
    val tremorSafeWaveEnabled: Boolean = false,
    val assistiveTouchDockEnabled: Boolean = false,
    val lockOverlayPosition: Boolean = false,
    val tremorTouchDebounceMs: Long = 0L,
    val tremorTouchHoldMs: Long = 0L,
    val episodeSensitivity: EpisodeSensitivity = EpisodeSensitivity.BALANCED,
    val episodeVisualBackupEnabled: Boolean = true,
    val tapNextEpisodeButtons: Boolean = true,
    /**
     * Ads + Ep: after an episode ends, wait to see if the drama app auto-scrolls to the next one
     * by itself, and swipe only as a fallback. Learns per app, so hybrid apps work too.
     */
    val episodeAutoScrollWatch: Boolean = true,
    val sleepTimerLocksScreen: Boolean = true,
    val muteVideoAds: Boolean = false,
    val visualTargetingEnabled: Boolean = true,
    val appActionProfiles: Map<String, AppActionProfile> = emptyMap(),
    val lastActiveTargetPackage: String = "",
    val targetPackages: Set<String> = DEFAULT_TIKTOK_PACKAGES,
    val instantAdBadges: List<String> = DEFAULT_INSTANT_AD_BADGES,
    val adKeywords: List<String> = DEFAULT_AD_KEYWORDS,
    val readyKeywords: List<String> = DEFAULT_READY_KEYWORDS,
    val skipButtonKeywords: List<String> = DEFAULT_SKIP_BUTTON_KEYWORDS,
    val episodeEndKeywords: List<String> = DEFAULT_EPISODE_END_KEYWORDS,
    val neverSkipKeywords: List<String> = emptyList(),
    /** Per-app changes on top of the lists above, keyed by [AppRuleProfiles.profileKeyFor]. */
    val appRuleProfiles: Map<String, AppRuleProfile> = emptyMap()
) {
    companion object {
        val DEFAULT_TIKTOK_PACKAGES: Set<String> = setOf(
            "com.zhiliaoapp.musically",      // TikTok Global
            "com.ss.android.ugc.trill",      // TikTok Asia / SEA
            "com.zhiliaoapp.musically.go",   // TikTok Lite Global
            "com.ss.android.ugc.trill.go",   // TikTok Lite Asia
            "com.ss.android.ugc.aweme"       // Douyin
        )

        /**
         * Default external Bluetooth/USB adaptive switch, media remote, and headset bindings.
         * Volume keys are configured separately via [volumeKeysControlEnabled] so phone volume
         * stays untouched unless the user explicitly enables it.
         */
        val DEFAULT_EXTERNAL_SWITCH_BINDINGS: Map<Int, SwitchAction> = linkedMapOf(
            KeyEvent.KEYCODE_SPACE to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_ENTER to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_NUMPAD_ENTER to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_DPAD_DOWN to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_PAGE_DOWN to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_MEDIA_NEXT to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_HEADSETHOOK to SwitchAction.NEXT_VIDEO,
            KeyEvent.KEYCODE_DPAD_UP to SwitchAction.PREVIOUS_VIDEO,
            KeyEvent.KEYCODE_PAGE_UP to SwitchAction.PREVIOUS_VIDEO,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to SwitchAction.PREVIOUS_VIDEO,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to SwitchAction.PLAY_PAUSE_VIDEO,
            KeyEvent.KEYCODE_DPAD_CENTER to SwitchAction.PLAY_PAUSE_VIDEO
        )

        val DEFAULT_INSTANT_AD_BADGES: List<String> = listOf(
            "sponsored",
            "advertisement",
            "promoted",
            "ad"
        )

        val DEFAULT_AD_KEYWORDS: List<String> = listOf(
            "sponsored",
            "advertisement",
            "promoted",
            "ad",
            "learn more",
            "shop now",
            "install now",
            "download now",
            "play now",
            "get offer",
            "reward",
            "unlock next episode",
            "watch ad"
        )

        val DEFAULT_READY_KEYWORDS: List<String> = listOf(
            "swipe up to continue",
            "swipe up for next",
            "swipe up to watch",
            "you can swipe up",
            "swipe up now",
            "swipe up",
            "reward granted",
            "reward earned",
            "ad finished",
            "skip ad",
            "skip"
        )

        val DEFAULT_SKIP_BUTTON_KEYWORDS: List<String> = listOf(
            "skip ad",
            "close ad",
            "skip",
            "close",
            "dismiss",
            "no thanks"
        )

        val DEFAULT_EPISODE_END_KEYWORDS: List<String> = listOf(
            "next episode",
            "next ep",
            "watch next",
            "play next",
            "replay",
            "watch again",
            "play again"
        )
    }
}

enum class EnginePhase {
    SERVICE_OFF,
    PAUSED,
    WAITING_FOR_APP,
    USER_INTERACTING,
    WATCHING,
    COUNTDOWN_ACTIVE,
    SETTLING,
    COOLDOWN
}

enum class SkipTriggerType(val label: String) {
    COUNTDOWN("Countdown"),
    INSTANT_AD("Instant ad"),
    SKIP_BUTTON("Skip tap"),
    VISUAL_TARGET("Visual"),
    EPISODE_END("Episode"),
    FIXED_TIMER("Timed"),
    MANUAL_OR_WAVE("Wave / Manual")
}

data class DailySkipRecord(
    val dateIso: String,
    val count: Int
)

data class SkipBreakdownSnapshot(
    val last7Days: List<DailySkipRecord> = emptyList(),
    val countdownCount: Int = 0,
    val instantAdCount: Int = 0,
    val skipButtonCount: Int = 0,
    val visualTargetCount: Int = 0,
    val episodeEndCount: Int = 0,
    val fixedTimerCount: Int = 0,
    val manualOrWaveCount: Int = 0
) {
    val totalRecorded: Int
        get() = countdownCount + instantAdCount + skipButtonCount + visualTargetCount + episodeEndCount + fixedTimerCount + manualOrWaveCount
}

data class CheroRuntimeState(
    val serviceConnected: Boolean = false,
    val accessibilityButtonActive: Boolean = false,
    val phase: EnginePhase = EnginePhase.SERVICE_OFF,
    val activePackage: String = "",
    val remainingSeconds: Int? = null,
    val statusDetail: String = "Allow Chero to swipe ads for you in phone settings.",
    val lastTriggerReason: String = "None yet",
    val swipesToday: Int = 0,
    val totalSwipes: Int = 0,
    val lastScanSource: String = "Idle",
    val isEpisodeActionPending: Boolean = false,
    val activeAppProfile: AppActionProfile = AppActionProfile.SWIPE_AND_TAP,
    val isAdMuted: Boolean = false
)

data class CheroLogEntry(
    val id: Long,
    val timestampMs: Long,
    val message: String,
    val isSwipeEvent: Boolean = false,
    /** Loaded from disk: written before Chero last restarted. */
    val isFromEarlierSession: Boolean = false
)

/**
 * Set when the user asks to protect a video Chero skipped by mistake; the app then opens the
 * text inspector with Never-skip suggestions for the screen captured at that moment.
 */
data class NeverSkipTeachRequest(
    val skipReason: String,
    val requestedAtMs: Long
)

data class CapturedTextItem(
    val text: String,
    val source: String,
    val capturedAtMs: Long,
    val viewId: String? = null,
    val isClickable: Boolean = false
)
