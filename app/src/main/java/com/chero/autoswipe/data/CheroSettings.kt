package com.chero.autoswipe.data

enum class DetectionMode(val label: String) {
    SMART_AD_COUNTDOWN("Auto-Detect Ads"),
    ADS_AND_EPISODES("Ads + Auto-Next Episode"),
    FIXED_TIMER("Timed Swipe")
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
    val detectionMode: DetectionMode = DetectionMode.SMART_AD_COUNTDOWN,
    val autoSwipeNoCountdownAds: Boolean = true,
    val tapSkipButtons: Boolean = true,
    val noCountdownSwipeDelayMs: Long = 500L,
    val postCountdownDelayMs: Long = 800L,
    val swipeCooldownMs: Long = 4000L,
    val swipeDurationMs: Long = 320L,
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
    val episodeSensitivity: EpisodeSensitivity = EpisodeSensitivity.BALANCED,
    val episodeVisualBackupEnabled: Boolean = true,
    val tapNextEpisodeButtons: Boolean = true,
    val sleepTimerLocksScreen: Boolean = true,
    val muteVideoAds: Boolean = false,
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
    val episodeEndCount: Int = 0,
    val fixedTimerCount: Int = 0,
    val manualOrWaveCount: Int = 0
) {
    val totalRecorded: Int
        get() = countdownCount + instantAdCount + skipButtonCount + episodeEndCount + fixedTimerCount + manualOrWaveCount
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
