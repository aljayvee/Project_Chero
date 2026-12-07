package com.chero.autoswipe.engine

import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.AppContentCategory
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import com.chero.autoswipe.data.TargetAppCatalog

data class ScreenObservation(
    val timestampMs: Long,
    val packageName: String,
    val texts: List<String>,
    val source: String,
    val nodes: List<ScreenNodeInfo> = emptyList(),
    val isKeyboardVisible: Boolean = false,
    val hasFocusedEditableNode: Boolean = false,
    val activeAppLabel: String = "TikTok",
    val isAudioActive: Boolean? = null,
    val lastUserTapMs: Long = 0L,
    val userScrolledSinceLastScan: Boolean = false,
    val frameFingerprint: VideoFrameFingerprint? = null,
    val configuredAppProfile: AppActionProfile = AppActionProfile.SWIPE_AND_TAP,
    val visualTargetMatch: VisualMatchResult? = null,
    val screenWidthPx: Int = 1080,
    val screenHeightPx: Int = 2400
)

enum class EngineAction {
    NONE,
    SWIPE_UP,
    TAP_TARGET
}

enum class OcrCadence {
    NONE,
    IDLE_WATCHING,
    AD_CONTEXT,
    FAST_FINAL
}

data class EngineDecision(
    val phase: EnginePhase,
    val action: EngineAction = EngineAction.NONE,
    val tapTarget: ScreenNodeInfo? = null,
    val triggerType: SkipTriggerType? = null,
    val remainingSeconds: Int? = null,
    val statusDetail: String,
    val swipeReason: String? = null,
    val logMessage: String? = null,
    val ocrCadence: OcrCadence = OcrCadence.NONE,
    val nextWakeupDelayMs: Long? = null,
    val shouldRequestVisualFrame: Boolean = false,
    val fastVisualFrameSampling: Boolean = false,
    val isEpisodeAction: Boolean = false,
    val effectiveAppProfile: AppActionProfile = AppActionProfile.SWIPE_AND_TAP,
    val shouldMuteAdAudio: Boolean = false,
    val shouldRequestVisualTargetScan: Boolean = false,
    val matchedVisualTargetId: String? = null
) {
    val shouldRequestOcrFallback: Boolean
        get() = ocrCadence != OcrCadence.NONE

    val fastOcrRequested: Boolean
        get() = ocrCadence == OcrCadence.FAST_FINAL
}

/**
 * Deterministic state machine for deciding when an ad countdown has exhausted and
 * it is safe to swipe up to the next CDrama episode without double-swiping.
 */
class AdCountdownStateMachine {

    private var phase: EnginePhase = EnginePhase.WATCHING
    private var cooldownUntilMs: Long = 0L

    // Active countdown tracking
    private var initialCountdownSec: Int? = null
    private var lastCountdownSec: Int? = null
    private var lowestCountdownSec: Int? = null
    private var sawDecrement: Boolean = false
    private var sawAdContextDuringCountdown: Boolean = false
    private var lastTimerSeenMs: Long = 0L
    private var lastSignalChangeMs: Long = 0L
    private var activeCountdownSource: String? = null

    // Settling before dispatching swipe or skip-button tap
    private var settleTriggerAtMs: Long = 0L
    private var pendingSwipeReason: String? = null
    private var settlingForNoCountdownAd: Boolean = false
    private var settlingForEpisodeEnd: Boolean = false
    private var settlingVisualTargetId: String? = null
    private var settlingSource: String? = null
    private var settlingAdFingerprint: String? = null
    private var pendingTapTarget: ScreenNodeInfo? = null

    // Smart recovery & retry guard for fast non-countdown ad skips
    private var lastCooldownWasFastAdSwipe: Boolean = false
    private var lastNoCountdownFingerprint: String? = null
    private var noCountdownSwipeAttempts: Int = 0
    private var loggedStuckBackoff: Boolean = false

    // Fixed interval fallback mode tracking
    private var fixedModeStartMs: Long = 0L

    // Episode-end detection state for ADS_AND_EPISODES / ADS_EPISODES_SHORTS modes
    private val episodeEndDetector = EpisodeEndDetector()
    private var lastEpisodeHoldReasonLogged: String? = null
    private var settlingForShortEnd: Boolean = false

    // Hybrid auto-scroll handling (Ads + Ep in drama apps): after an episode ends, wait to see if
    // the app advances by itself; swipe / tap only as a fallback when it does not.
    private val autoScrollLearner = AutoScrollLearner()
    private var settlingWatchAutoScroll: Boolean = false
    private var settlingForAutoPlayCue: Boolean = false
    private var settleStartedAtMs: Long = 0L
    private var episodeNumberAtEnd: Int? = null

    // Visual-frame and OCR observations carry no view IDs, so they reuse the Shorts/Reels feed
    // state from the latest Accessibility scan instead of flipping hybrid apps back to Tap Only.
    private var lastAccessibilityShortFeed: Boolean = false

    // Deduplicated logging for Never-Skip protection & user interaction holds
    private var lastProtectedKeywordLogged: String? = null
    private var lastInteractionReasonLogged: String? = null
    private var lastInStreamAdLogged: Boolean = false

    // Hold after the user undoes an automatic swipe, so Chero does not skip the same video again
    private var undoHoldStartedMs: Long = 0L
    private var undoHoldUntilMs: Long = 0L

    val isUndoHoldActive: Boolean
        get() = undoHoldUntilMs > 0L

    val lastVisualDebugSummary: String?
        get() = episodeEndDetector.lastVisualDebugSummary

    companion object {
        private const val MAX_NO_COUNTDOWN_ATTEMPTS = 2

        /** Extra wait after an app's own "Next episode in Ns" countdown reaches 0 before swiping. */
        const val AUTOPLAY_GRACE_MS = 2_500L

        /** Short settle before swiping a finished short, so it does not replay before the swipe. */
        const val SHORT_END_SETTLE_MS = 250L

        /** Longest Chero waits after an undo before acting on its own again. */
        const val UNDO_HOLD_MAX_MS = 180_000L

        /** Scrolls this soon after the undo come from the undo swipe itself, not from the user. */
        const val UNDO_HOLD_SCROLL_GRACE_MS = 2_000L
    }

    /**
     * Called when the user undoes an automatic swipe. Cancels any pending countdown, settle or
     * cooldown and holds all automatic actions until the user swipes to another video themselves
     * (or [UNDO_HOLD_MAX_MS] passes), because the screen they went back to will usually still
     * contain whatever cue triggered the mistaken skip.
     */
    fun holdAfterUndo(nowMs: Long, maxHoldMs: Long = UNDO_HOLD_MAX_MS) {
        clearCountdownTracking()
        clearSettlingState()
        clearNoCountdownGuard()
        episodeEndDetector.reset()
        cooldownUntilMs = 0L
        lastCooldownWasFastAdSwipe = false
        undoHoldStartedMs = nowMs
        undoHoldUntilMs = nowMs + maxHoldMs
        phase = EnginePhase.USER_INTERACTING
    }

    /** Ends an undo hold early, e.g. when the undo gesture itself was cancelled by the system. */
    fun releaseUndoHold() {
        val wasHolding = isUndoHoldActive
        undoHoldStartedMs = 0L
        undoHoldUntilMs = 0L
        if (wasHolding && phase == EnginePhase.USER_INTERACTING) {
            phase = EnginePhase.WATCHING
        }
    }

    /**
     * Called when the user manually swipes via hand wave. Cancels any in-flight ad countdown,
     * settle timer, or undo hold and applies a brief cooldown so an about-to-fire automatic swipe
     * never double-swipes the next video.
     */
    fun onManualWaveSwipe(nowMs: Long, cooldownMs: Long = 1_500L) {
        releaseUndoHold()
        clearCountdownTracking()
        clearSettlingState()
        clearNoCountdownGuard()
        episodeEndDetector.reset()
        fixedModeStartMs = nowMs
        lastCooldownWasFastAdSwipe = false
        if (phase != EnginePhase.PAUSED && phase != EnginePhase.SERVICE_OFF) {
            cooldownUntilMs = maxOf(cooldownUntilMs, nowMs + cooldownMs)
            phase = EnginePhase.COOLDOWN
        }
    }

    fun reset(toPhase: EnginePhase = EnginePhase.WATCHING) {
        phase = toPhase
        undoHoldStartedMs = 0L
        undoHoldUntilMs = 0L
        clearCountdownTracking()
        clearSettlingState()
        clearNoCountdownGuard()
        episodeEndDetector.reset()
        lastEpisodeHoldReasonLogged = null
        lastAccessibilityShortFeed = false
        lastCooldownWasFastAdSwipe = false
        fixedModeStartMs = 0L
        lastProtectedKeywordLogged = null
        lastInteractionReasonLogged = null
        lastInStreamAdLogged = false
    }

    private fun clearSettlingState() {
        settleTriggerAtMs = 0L
        pendingSwipeReason = null
        settlingForNoCountdownAd = false
        settlingForEpisodeEnd = false
        settlingForShortEnd = false
        settlingWatchAutoScroll = false
        settlingForAutoPlayCue = false
        settleStartedAtMs = 0L
        episodeNumberAtEnd = null
        settlingVisualTargetId = null
        settlingSource = null
        settlingAdFingerprint = null
        pendingTapTarget = null
    }

    private fun clearNoCountdownGuard() {
        lastNoCountdownFingerprint = null
        noCountdownSwipeAttempts = 0
        loggedStuckBackoff = false
    }

    private fun clearCountdownTracking() {
        initialCountdownSec = null
        lastCountdownSec = null
        lowestCountdownSec = null
        sawDecrement = false
        sawAdContextDuringCountdown = false
        lastTimerSeenMs = 0L
        lastSignalChangeMs = 0L
        activeCountdownSource = null
    }

    fun onObservation(obs: ScreenObservation, settings: CheroSettings): EngineDecision {
        if (!settings.monitoringEnabled) {
            reset(EnginePhase.PAUSED)
            return EngineDecision(
                phase = EnginePhase.PAUSED,
                statusDetail = "Paused - tap pill to resume"
            )
        }

        val isTargetPackage = settings.allowAnyAppForTesting ||
            settings.targetPackages.contains(obs.packageName)

        if (!isTargetPackage) {
            // An undo hold survives a short trip to another app (e.g. opening Chero to add a
            // Never-skip word), so returning to the same video doesn't trigger the same mistake.
            // It still ends when the user swipes on or UNDO_HOLD_MAX_MS passes.
            val keptHoldStart = undoHoldStartedMs
            val keptHoldUntil = undoHoldUntilMs
            reset(EnginePhase.WAITING_FOR_APP)
            if (keptHoldUntil > obs.timestampMs) {
                undoHoldStartedMs = keptHoldStart
                undoHoldUntilMs = keptHoldUntil
            }
            val waitLabel = if (obs.activeAppLabel.isNotBlank() && obs.activeAppLabel != "target app") {
                "Waiting for ${obs.activeAppLabel}"
            } else {
                "Waiting for target app"
            }
            return EngineDecision(
                phase = EnginePhase.WAITING_FOR_APP,
                statusDetail = waitLabel
            )
        }

        // Undo hold: the user just took back an automatic swipe, so stay hands-off on this video
        if (isUndoHoldActive) {
            val userMovedOn = obs.userScrolledSinceLastScan &&
                obs.timestampMs - undoHoldStartedMs >= UNDO_HOLD_SCROLL_GRACE_MS
            val timedOut = obs.timestampMs >= undoHoldUntilMs
            if (!userMovedOn && !timedOut) {
                phase = EnginePhase.USER_INTERACTING
                return EngineDecision(
                    phase = EnginePhase.USER_INTERACTING,
                    statusDetail = "Holding after undo - swipe to move on",
                    ocrCadence = OcrCadence.NONE
                )
            }
            releaseUndoHold()
            clearCountdownTracking()
            episodeEndDetector.reset()
            phase = EnginePhase.WATCHING
            fixedModeStartMs = obs.timestampMs
            return EngineDecision(
                phase = EnginePhase.WATCHING,
                statusDetail = "Watching again",
                logMessage = if (userMovedOn) {
                    "Resumed after you swiped to the next video"
                } else {
                    "Resumed: undo hold timed out"
                },
                ocrCadence = OcrCadence.NONE
            )
        }

        val appLabel = obs.activeAppLabel.ifBlank { "TikTok" }

        // Parse signals early so Interaction Guard and Never-Skip Shield work in both Smart & Fixed modes
        val isEpisodeMode = settings.detectionMode.isAutoNext
        val signals = CountdownParser.parse(
            rawTexts = obs.texts,
            adKeywords = settings.adKeywords,
            readyKeywords = settings.readyKeywords,
            instantAdBadges = settings.instantAdBadges,
            source = obs.source,
            nodes = obs.nodes,
            skipButtonKeywords = if (settings.tapSkipButtons) settings.skipButtonKeywords else emptyList(),
            neverSkipKeywords = settings.neverSkipKeywords,
            episodeEndKeywords = if (isEpisodeMode) settings.episodeEndKeywords else emptyList()
        )

        // Feature #5: Auto-Pause While Interacting (keyboard open, typing, comments/search/profile sheet)
        val interactionReason = if (settings.autoPauseWhileInteracting) {
            when {
                obs.isKeyboardVisible -> "Keyboard open"
                obs.hasFocusedEditableNode -> "Typing in field"
                signals.interactionReason != null -> signals.interactionReason
                else -> null
            }
        } else {
            null
        }
        if (interactionReason != null) {
            clearCountdownTracking()
            clearSettlingState()
            fixedModeStartMs = obs.timestampMs
            phase = EnginePhase.USER_INTERACTING
            val logOnce = if (lastInteractionReasonLogged != interactionReason) {
                lastInteractionReasonLogged = interactionReason
                "Holding swipes ($interactionReason)"
            } else null
            return EngineDecision(
                phase = EnginePhase.USER_INTERACTING,
                statusDetail = "Holding ($interactionReason)",
                logMessage = logOnce,
                ocrCadence = OcrCadence.NONE
            )
        } else {
            lastInteractionReasonLogged = null
            if (phase == EnginePhase.USER_INTERACTING) {
                phase = EnginePhase.WATCHING
                fixedModeStartMs = obs.timestampMs
            }
        }

        // Feature #6: Strict Never-Skip Exclusion Shield
        if (signals.matchedNeverSkipKeyword != null) {
            val kw = signals.matchedNeverSkipKeyword
            clearCountdownTracking()
            clearSettlingState()
            clearNoCountdownGuard()
            fixedModeStartMs = obs.timestampMs
            phase = EnginePhase.WATCHING
            val logOnce = if (lastProtectedKeywordLogged != kw) {
                lastProtectedKeywordLogged = kw
                "Never-skip shield active (\"$kw\")"
            } else null
            return EngineDecision(
                phase = EnginePhase.WATCHING,
                statusDetail = "Protected (\"$kw\")",
                logMessage = logOnce,
                ocrCadence = OcrCadence.NONE
            )
        } else {
            lastProtectedKeywordLogged = null
        }

        // Resolve effective per-app action profile (AUTO switches between Tap Only and Swipe + Tap on YouTube/Facebook)
        val inShortFeed = when (obs.source) {
            "Accessibility" -> signals.isVerticalShortFeed.also { lastAccessibilityShortFeed = it }
            else -> lastAccessibilityShortFeed
        }
        val effectiveProfile = when (obs.configuredAppProfile) {
            AppActionProfile.SWIPE_AND_TAP -> AppActionProfile.SWIPE_AND_TAP
            AppActionProfile.TAP_ONLY -> AppActionProfile.TAP_ONLY
            AppActionProfile.AUTO -> if (inShortFeed) {
                AppActionProfile.SWIPE_AND_TAP
            } else {
                AppActionProfile.TAP_ONLY
            }
        }

        // Which auto-next applies here:
        // - Ads + Ep: episode auto-next in TikTok / short-drama apps only, never in YouTube or Facebook.
        // - Ads + Ep + Shorts: the same, plus swiping YouTube Shorts / Facebook Reels that loop or end.
        val appCategory = TargetAppCatalog.contentCategory(obs.packageName)
        val isShortsAutoNext = settings.detectionMode == DetectionMode.ADS_EPISODES_SHORTS &&
            appCategory == AppContentCategory.SOCIAL_SHORTS &&
            effectiveProfile == AppActionProfile.SWIPE_AND_TAP
        val isDramaAutoNext = isEpisodeMode && appCategory != AppContentCategory.SOCIAL_SHORTS
        val autoNextActive = isDramaAutoNext || isShortsAutoNext

        // Cooldown protection: prevents ever double-swiping or double-tapping
        if (obs.timestampMs < cooldownUntilMs) {
            // Smart recovery: if a fast no-countdown swipe was blocked by a late-loading countdown ad,
            // immediately cancel cooldown as soon as the countdown timer appears!
            val isSmartMode = settings.detectionMode != DetectionMode.FIXED_TIMER
            if (effectiveProfile == AppActionProfile.SWIPE_AND_TAP && lastCooldownWasFastAdSwipe && isSmartMode) {
                val sec = signals.countdownSeconds
                if (sec != null && sec > 0 && (signals.hasAdIndicator || signals.isExplicitCountdownPhrase)) {
                    cooldownUntilMs = 0L
                    lastCooldownWasFastAdSwipe = false
                    clearNoCountdownGuard()
                    return enterOrUpdateCountdown(obs, sec, signals)
                }
            }
            val leftSec = ((cooldownUntilMs - obs.timestampMs + 999L) / 1000L).toInt().coerceAtLeast(1)
            phase = EnginePhase.COOLDOWN
            val muteDuringCooldown = effectiveProfile == AppActionProfile.TAP_ONLY &&
                settings.muteVideoAds &&
                (signals.hasActiveVideoAd || signals.countdownSeconds != null)
            return EngineDecision(
                phase = EnginePhase.COOLDOWN,
                remainingSeconds = leftSec,
                statusDetail = if (effectiveProfile == AppActionProfile.TAP_ONLY) {
                    "Tap cooldown (${leftSec}s)"
                } else {
                    "Episode cooldown (${leftSec}s)"
                },
                ocrCadence = if (effectiveProfile == AppActionProfile.SWIPE_AND_TAP &&
                    lastCooldownWasFastAdSwipe &&
                    settings.ocrFallbackEnabled
                ) {
                    OcrCadence.AD_CONTEXT
                } else {
                    OcrCadence.NONE
                },
                effectiveAppProfile = effectiveProfile,
                shouldMuteAdAudio = muteDuringCooldown
            )
        } else if (phase == EnginePhase.COOLDOWN) {
            phase = EnginePhase.WATCHING
            lastCooldownWasFastAdSwipe = false
            clearCountdownTracking()
            episodeEndDetector.reset()
            fixedModeStartMs = obs.timestampMs
        }

        // Visual Image-Target Match (works across both Tap-Only and Swipe+Tap apps,
        // protected by Interaction Guard, Undo Hold, Never-Skip Shield, and Cooldown above!)
        val visualMatch = obs.visualTargetMatch
        if (visualMatch != null && settings.visualTargetingEnabled && phase != EnginePhase.SETTLING) {
            val pctScore = (visualMatch.score * 100f).toInt().coerceIn(0, 100)
            if (visualMatch.rule.action == VisualTargetAction.TAP_TARGET) {
                val tapX = (visualMatch.matchedXFrac * obs.screenWidthPx.coerceAtLeast(100)).toInt()
                val tapY = (visualMatch.matchedYFrac * obs.screenHeightPx.coerceAtLeast(100)).toInt()
                val targetW = (visualMatch.rule.boxWidthFrac * obs.screenWidthPx.coerceAtLeast(100)).toInt().coerceAtLeast(24)
                val targetH = (visualMatch.rule.boxHeightFrac * obs.screenHeightPx.coerceAtLeast(100)).toInt().coerceAtLeast(24)
                val node = ScreenNodeInfo(
                    text = visualMatch.rule.label,
                    isClickable = true,
                    centerX = tapX,
                    centerY = tapY,
                    width = targetW,
                    height = targetH
                )
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "Visual target \"${visualMatch.rule.label}\" ($pctScore%)",
                    delayOverrideMs = 220L,
                    tapTarget = node,
                    visualTargetId = visualMatch.rule.id
                ).copy(effectiveAppProfile = effectiveProfile)
            } else if (visualMatch.rule.action == VisualTargetAction.SWIPE_UP &&
                effectiveProfile == AppActionProfile.SWIPE_AND_TAP
            ) {
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "Visual ad badge \"${visualMatch.rule.label}\" ($pctScore%)",
                    delayOverrideMs = 250L,
                    visualTargetId = visualMatch.rule.id
                ).copy(effectiveAppProfile = effectiveProfile)
            }
        }

        // Dedicated Tap-Skip-Only branch for YouTube regular videos, Facebook Watch, and long-form streaming apps:
        // Strictly NEVER dispatches vertical SWIPE_UP gestures.
        if (effectiveProfile == AppActionProfile.TAP_ONLY) {
            return handleTapOnlyMode(obs, signals, settings, appLabel)
        }

        // Optional Fixed Timer Loop mode
        if (settings.detectionMode == DetectionMode.FIXED_TIMER) {
            episodeEndDetector.reset()
            return handleFixedTimerMode(obs, settings)
        }

        // Facebook Reels / YouTube Shorts mid-roll & overlay ads ("Ad", "Ad · 0:05", "Ad break",
        // "Your video will resume after ad", "Skip Ad"): once finished, the app resumes the Reel
        // automatically. Never swipe up (which would abandon the user's Reel); tap Skip/Close if
        // available, otherwise hold and wait until the video resumes.
        // Standalone "Sponsored" / "Promoted" feed Reels do NOT match this and still swipe cleanly.
        val isNonSwipeableInStreamAd = appCategory == AppContentCategory.SOCIAL_SHORTS && (
            signals.isInStreamAd ||
                (signals.hasAdIndicator && signals.countdownSeconds != null)
            )
        if (isNonSwipeableInStreamAd) {
            return handleInStreamReelAd(obs, signals, settings, appLabel, effectiveProfile)
        } else {
            lastInStreamAdLogged = false
        }

        // Paywall / Coin-unlock / VIP Hold in auto-next modes:
        // Never swipe or tap purchase/unlock controls on locked episode screens unless an active ad timer is playing.
        if (autoNextActive &&
            signals.paywallReason != null &&
            signals.countdownSeconds == null &&
            signals.strictInstantAdBadge == null &&
            phase != EnginePhase.COUNTDOWN_ACTIVE
        ) {
            clearSettlingState()
            episodeEndDetector.reset()
            phase = EnginePhase.USER_INTERACTING
            val holdReason = "Episode locked (${signals.paywallReason})"
            val logOnce = if (lastEpisodeHoldReasonLogged != holdReason) {
                lastEpisodeHoldReasonLogged = holdReason
                "Holding auto-next ($holdReason)"
            } else null
            return EngineDecision(
                phase = EnginePhase.USER_INTERACTING,
                statusDetail = "Holding (Episode locked)",
                logMessage = logOnce,
                ocrCadence = OcrCadence.NONE,
                shouldRequestVisualFrame = false
            )
        }

        // If already settling before swipe or tap, check if delay elapsed
        if (phase == EnginePhase.SETTLING) {
            // If a countdown appeared while settling, cancel settling and track it!
            val sec = signals.countdownSeconds
            if (sec != null && sec > 0 && (settlingForNoCountdownAd || settlingForEpisodeEnd || sec >= 4) &&
                (signals.hasAdIndicator || signals.isExplicitCountdownPhrase)
            ) {
                clearSettlingState()
                clearNoCountdownGuard()
                return enterOrUpdateCountdown(obs, sec, signals)
            }

            if (settlingForEpisodeEnd) {
                // Hybrid auto-scroll: did the app move to the next episode by itself?
                if (settlingWatchAutoScroll) {
                    val evidence = autoAdvanceEvidence(obs, signals)
                    if (evidence != null) {
                        return onAppAutoScrolled(obs, appLabel, evidence)
                    }
                    // While the app's own autoplay countdown is showing, never swipe before it ends
                    val autoPlaySec = signals.autoPlayNextSeconds
                    if (autoPlaySec != null) {
                        settleTriggerAtMs = maxOf(
                            settleTriggerAtMs,
                            obs.timestampMs + autoPlaySec * 1000L + AUTOPLAY_GRACE_MS
                        )
                    }
                }

                // Abort pending episode advance if user manually scrolled, paused, or switched out of episode mode.
                // While watching for auto-scroll, the end screen's own play / replay icon is not a pause:
                // only a pause the user tapped after the episode ended counts.
                val stillAllowed = if (settlingForShortEnd) isShortsAutoNext else autoNextActive
                val pausedByUser = if (settlingWatchAutoScroll) {
                    signals.hasManualPauseIndicator && obs.lastUserTapMs >= settleStartedAtMs
                } else {
                    signals.hasManualPauseIndicator
                }
                if (!stillAllowed || obs.userScrolledSinceLastScan || pausedByUser) {
                    val wasShort = settlingForShortEnd
                    clearSettlingState()
                    episodeEndDetector.reset()
                    phase = EnginePhase.WATCHING
                    return EngineDecision(
                        phase = EnginePhase.WATCHING,
                        statusDetail = "Watching $appLabel",
                        logMessage = if (wasShort) {
                            "Canceled auto-next short (screen changed or paused)"
                        } else {
                            "Canceled auto-next episode (screen changed or paused)"
                        }
                    )
                }
                if (pendingTapTarget != null && signals.clickableNextEpisodeTarget != null) {
                    pendingTapTarget = signals.clickableNextEpisodeTarget
                }
            } else if (settlingVisualTargetId == null) {
                // Refresh tap target coordinates if the skip button moved slightly while settling
                if (pendingTapTarget != null && signals.clickableSkipTarget != null) {
                    pendingTapTarget = signals.clickableSkipTarget
                } else if (pendingTapTarget != null &&
                    obs.source != "OCR" &&
                    obs.texts.isNotEmpty() &&
                    !signals.hasAdIndicator &&
                    signals.readyCue == null
                ) {
                    clearSettlingState()
                    clearNoCountdownGuard()
                    phase = EnginePhase.WATCHING
                    return EngineDecision(
                        phase = EnginePhase.WATCHING,
                        statusDetail = "Watching $appLabel",
                        logMessage = "Skip button cleared before tap"
                    )
                }

                // For non-countdown ads: if the ad badge vanished before the settle delay elapsed
                // (e.g., user manually swiped to a CDrama episode), abort the pending swipe!
                if (settlingForNoCountdownAd &&
                    signals.strictInstantAdBadge == null &&
                    (settlingSource != "OCR" || obs.source == "OCR")
                ) {
                    clearSettlingState()
                    clearNoCountdownGuard()
                    phase = EnginePhase.WATCHING
                    return EngineDecision(
                        phase = EnginePhase.WATCHING,
                        statusDetail = "Watching $appLabel",
                        logMessage = "No-countdown ad cleared before swipe"
                    )
                }
            }

            if (obs.timestampMs >= settleTriggerAtMs) {
                var reason = pendingSwipeReason ?: if (settlingForEpisodeEnd) "Episode finished" else "Ad countdown finished"
                if (settlingWatchAutoScroll) {
                    // Fallback: the app stayed on the finished episode, so Chero advances it
                    autoScrollLearner.record(obs.packageName, appAutoScrolled = false)
                    reason += " - app did not auto-scroll (${autoScrollLearner.summary(obs.packageName)})"
                }
                val wasNoCountdown = settlingForNoCountdownAd
                val wasEpisodeEnd = settlingForEpisodeEnd
                val wasShortEnd = settlingForShortEnd
                val visualId = settlingVisualTargetId
                val adFingerprint = settlingAdFingerprint
                val tapTarget = pendingTapTarget
                val overrideType = when {
                    visualId != null -> SkipTriggerType.VISUAL_TARGET
                    wasEpisodeEnd -> SkipTriggerType.EPISODE_END
                    else -> null
                }
                if (tapTarget != null) {
                    return triggerTap(
                        nowMs = obs.timestampMs,
                        settings = settings,
                        target = tapTarget,
                        reason = reason,
                        triggerTypeOverride = overrideType
                    ).copy(matchedVisualTargetId = visualId)
                }
                return triggerSwipe(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = reason,
                    isFastNoCountdownSwipe = wasNoCountdown,
                    isShortAutoNextSwipe = wasShortEnd,
                    noCountdownFingerprint = adFingerprint,
                    triggerTypeOverride = overrideType
                ).copy(matchedVisualTargetId = visualId)
            }
            val waitLeftSec = ((settleTriggerAtMs - obs.timestampMs + 999L) / 1000L).coerceAtLeast(1L)
            val settlingStatus = when {
                settlingVisualTargetId != null -> "Visual tap..."
                settlingForShortEnd -> "Next short..."
                settlingForAutoPlayCue -> "App autoplays next - backup swipe in ${waitLeftSec}s"
                settlingWatchAutoScroll -> "Waiting for app auto-scroll (${waitLeftSec}s)"
                settlingForEpisodeEnd && pendingTapTarget != null -> "Tapping Next Episode..."
                settlingForEpisodeEnd -> "Next episode..."
                pendingTapTarget != null -> "Tapping skip..."
                settlingForNoCountdownAd -> "Ad found, swiping..."
                else -> "Ready, swiping up..."
            }
            return EngineDecision(
                phase = EnginePhase.SETTLING,
                statusDetail = settlingStatus,
                nextWakeupDelayMs = (settleTriggerAtMs - obs.timestampMs).coerceAtLeast(1L),
                isEpisodeAction = settlingForEpisodeEnd,
                matchedVisualTargetId = settlingVisualTargetId
            )
        }

        // Handle active countdown observations
        val observedSeconds = signals.countdownSeconds
        if (observedSeconds != null) {
            // Case 1: Timer explicitly hit 0s while we already had an active countdown > 0
            if (observedSeconds == 0 && phase == EnginePhase.COUNTDOWN_ACTIVE && isCountdownConfirmed()) {
                val skipBtn = if (settings.tapSkipButtons) signals.clickableSkipTarget else null
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = if (skipBtn != null) "Timer reached 0s - tap \"${skipBtn.text.ifEmpty { "Skip" }}\"" else "Timer reached 0s",
                    tapTarget = skipBtn
                )
            }

            // Case 2: Ongoing or new positive countdown
            if (observedSeconds > 0) {
                return enterOrUpdateCountdown(obs, observedSeconds, signals)
            }
        }

        // Case 3: No countdown visible right now, check if we WERE tracking a countdown
        if (phase == EnginePhase.COUNTDOWN_ACTIVE) {
            // 3a-btn: Clickable Skip/Close button appeared right after a confirmed countdown
            if (settings.tapSkipButtons && signals.clickableSkipTarget != null && isCountdownConfirmed()) {
                val btnLabel = signals.clickableSkipTarget.text.ifEmpty { signals.clickableSkipTarget.viewId ?: "Skip" }
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "Skip button after countdown: \"$btnLabel\"",
                    tapTarget = signals.clickableSkipTarget
                )
            }

            // 3a: Ready cue appeared after a confirmed countdown (e.g., "Swipe up", "Skip")
            if (signals.readyCue != null && isCountdownConfirmed()) {
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "Ready cue after countdown: \"${signals.readyCue}\""
                )
            }

            // If this countdown is being tracked via OCR, do not let an empty Accessibility scan
            // falsely declare the timer vanished before the next OCR frame arrives.
            if (activeCountdownSource == "OCR" && obs.source != "OCR") {
                val elapsedSinceOcrMs = obs.timestampMs - lastTimerSeenMs
                if (elapsedSinceOcrMs < 5500L) {
                    val nearZero = (lastCountdownSec ?: Int.MAX_VALUE) <= 4
                    return EngineDecision(
                        phase = EnginePhase.COUNTDOWN_ACTIVE,
                        remainingSeconds = lastCountdownSec,
                        statusDetail = "Ad timer: ${lastCountdownSec ?: 0}s (OCR)",
                        ocrCadence = when {
                            !settings.ocrFallbackEnabled -> OcrCadence.NONE
                            nearZero -> OcrCadence.FAST_FINAL
                            else -> OcrCadence.AD_CONTEXT
                        }
                    )
                }
            }

            val elapsedSinceLastTimerMs = obs.timestampMs - lastTimerSeenMs
            val lowest = lowestCountdownSec ?: Int.MAX_VALUE
            val lastSec = lastCountdownSec ?: Int.MAX_VALUE

            // 3b: Timer counted down to near zero (<= 3s) and has now disappeared!
            val disappearDebounceMs = if (lowest <= 1) 250L else 450L
            if (isCountdownConfirmed() && lowest <= 3 && elapsedSinceLastTimerMs >= disappearDebounceMs) {
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "Countdown finished after ${lowest}s"
                )
            }

            // 3c: Timer disappeared while ad badge is still on screen AND enough time passed for remaining seconds to exhaust
            val expectedExhaustMs = (lastSec.coerceAtLeast(1) * 1000L) + 500L
            if (isCountdownConfirmed() && signals.hasAdIndicator && lastSec <= 20 && elapsedSinceLastTimerMs >= expectedExhaustMs) {
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "Ad timer (${lastSec}s) exhausted"
                )
            }

            // 3d: Stale or manually swiped away early
            val staleLimitMs = if (signals.hasAdIndicator) 6000L else 2800L
            if (elapsedSinceLastTimerMs > staleLimitMs) {
                clearCountdownTracking()
                phase = EnginePhase.WATCHING
                return EngineDecision(
                    phase = EnginePhase.WATCHING,
                    statusDetail = "Watching $appLabel",
                    logMessage = "Countdown cleared before finishing (manual swipe or screen change)"
                )
            }

            // Still waiting briefly (timer might flicker between frames / OCR scans).
            // Schedule an exact wakeup right when the disappear debounce elapses so we never wait a full heartbeat.
            val wakeupForDisappear = if (isCountdownConfirmed() && lowest <= 3) {
                (disappearDebounceMs - elapsedSinceLastTimerMs).coerceAtLeast(50L)
            } else null

            return EngineDecision(
                phase = EnginePhase.COUNTDOWN_ACTIVE,
                remainingSeconds = lastCountdownSec,
                statusDetail = "Ad timer: ${lastCountdownSec ?: 0}s",
                ocrCadence = when {
                    !settings.ocrFallbackEnabled -> OcrCadence.NONE
                    lowest <= 4 -> OcrCadence.FAST_FINAL
                    else -> OcrCadence.AD_CONTEXT
                },
                nextWakeupDelayMs = wakeupForDisappear
            )
        }

        // Case 4a: Clickable Skip/Close button on an ad screen (or unambiguous "Skip ad" / "Close ad" / id: rule)
        if (settings.tapSkipButtons && signals.clickableSkipTarget != null &&
            (signals.isHighConfidenceSkipTarget || signals.hasAdIndicator)
        ) {
            val btnLabel = signals.clickableSkipTarget.text.ifEmpty { signals.clickableSkipTarget.viewId ?: "Skip" }
            return beginSettling(
                nowMs = obs.timestampMs,
                settings = settings,
                reason = "Skip button detected: \"$btnLabel\"",
                tapTarget = signals.clickableSkipTarget
            )
        }

        // Case 4b: Not currently in countdown, but an unmistakable post-ad ready cue is shown
        // (e.g., user enabled Chero right when the countdown already ended)
        if (signals.readyCue != null && (signals.isHighConfidenceReadyCue || signals.hasAdIndicator)) {
            return beginSettling(
                nowMs = obs.timestampMs,
                settings = settings,
                reason = "Ready cue detected: \"${signals.readyCue}\""
            )
        }

        // Case 5: Non-countdown ad detected via strict ad badge ("Sponsored", "Ad", etc.)
        if (settings.autoSwipeNoCountdownAds && signals.strictInstantAdBadge != null) {
            val fingerprint = computeScreenFingerprint(obs.texts, signals.strictInstantAdBadge)
            if (fingerprint != lastNoCountdownFingerprint) {
                lastNoCountdownFingerprint = fingerprint
                noCountdownSwipeAttempts = 0
                loggedStuckBackoff = false
            }

            if (noCountdownSwipeAttempts < MAX_NO_COUNTDOWN_ATTEMPTS) {
                val attemptLabel = if (noCountdownSwipeAttempts == 0) "" else " (retry)"
                return beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "No-countdown ad (${signals.strictInstantAdBadge})$attemptLabel",
                    delayOverrideMs = settings.noCountdownSwipeDelayMs,
                    isNoCountdownAd = true,
                    source = obs.source,
                    adFingerprint = fingerprint
                )
            } else {
                phase = EnginePhase.WATCHING
                val logOnce = if (!loggedStuckBackoff) {
                    loggedStuckBackoff = true
                    "Ad stayed stuck after $MAX_NO_COUNTDOWN_ATTEMPTS swipes - waiting for screen change"
                } else null
                return EngineDecision(
                    phase = EnginePhase.WATCHING,
                    statusDetail = "Ad stuck - waiting for change",
                    logMessage = logOnce,
                    ocrCadence = if (settings.ocrFallbackEnabled) OcrCadence.AD_CONTEXT else OcrCadence.NONE
                )
            }
        }

        // Normal CDrama episode screen: reset stuck-ad retry guard when no ad badge is present
        if (signals.strictInstantAdBadge == null && !signals.hasAdIndicator && obs.texts.isNotEmpty()) {
            clearNoCountdownGuard()
        }

        // Case 6: Hands-free Auto-Next (episodes in drama apps, Shorts/Reels in YouTube & Facebook) when no ad is active
        val watchDramaAutoScroll = isDramaAutoNext && !isShortsAutoNext && settings.episodeAutoScrollWatch
        if (autoNextActive && !signals.hasAdIndicator) {
            // The app announced its own autoplay ("Next episode in 3s"): it auto-scrolls by itself.
            // Wait for it; swipe only if the countdown ends and the app still did not move on.
            val autoPlaySec = signals.autoPlayNextSeconds
            if (watchDramaAutoScroll && autoPlaySec != null) {
                val decision = beginSettling(
                    nowMs = obs.timestampMs,
                    settings = settings,
                    reason = "App autoplay countdown (\"${signals.autoPlayNextCue ?: "${autoPlaySec}s"}\")",
                    delayOverrideMs = autoPlaySec * 1000L + AUTOPLAY_GRACE_MS,
                    isEpisodeEnd = true
                )
                if (decision.phase == EnginePhase.SETTLING) {
                    startAutoScrollWatch(obs, signals, fromAutoPlayCue = true)
                    return decision.copy(
                        statusDetail = "App autoplays next - backup swipe in ${autoPlaySec + AUTOPLAY_GRACE_MS / 1000L}s"
                    )
                }
                return decision
            }

            val epObs = EpisodeObservation(
                timestampMs = obs.timestampMs,
                contentFingerprint = computeEpisodeContentFingerprint(obs.texts),
                playbackProgressFraction = signals.playbackProgressFraction,
                playbackDurationSec = signals.playbackDurationSec,
                episodeEndCue = signals.episodeEndCue,
                clickableNextEpisodeTarget = signals.clickableNextEpisodeTarget,
                paywallReason = signals.paywallReason,
                hasManualPauseIndicator = signals.hasManualPauseIndicator,
                isAudioActive = obs.isAudioActive,
                lastUserTapMs = obs.lastUserTapMs,
                userScrolledSinceLastScan = obs.userScrolledSinceLastScan,
                frameFingerprint = obs.frameFingerprint,
                source = obs.source,
                isShortForm = isShortsAutoNext
            )
            when (val epResult = episodeEndDetector.onObservation(epObs, settings)) {
                is EpisodeDetectionResult.Hold -> {
                    phase = EnginePhase.USER_INTERACTING
                    val logOnce = if (lastEpisodeHoldReasonLogged != epResult.reason) {
                        lastEpisodeHoldReasonLogged = epResult.reason
                        "Holding auto-next (${epResult.reason})"
                    } else null
                    return EngineDecision(
                        phase = EnginePhase.USER_INTERACTING,
                        statusDetail = "Holding (${epResult.reason})",
                        logMessage = logOnce,
                        ocrCadence = OcrCadence.NONE,
                        shouldRequestVisualFrame = false
                    )
                }
                is EpisodeDetectionResult.EndDetected -> {
                    lastEpisodeHoldReasonLogged = null
                    val baseSettleMs = settings.episodeSensitivity.episodeSettleDelayMs
                    val decision = beginSettling(
                        nowMs = obs.timestampMs,
                        settings = settings,
                        reason = epResult.reason,
                        delayOverrideMs = when {
                            isShortsAutoNext -> SHORT_END_SETTLE_MS
                            // Hybrid apps: give the app time to auto-scroll first (learned per app)
                            watchDramaAutoScroll -> autoScrollLearner.watchWindowMs(obs.packageName, baseSettleMs)
                            else -> baseSettleMs
                        },
                        tapTarget = epResult.tapTarget,
                        isEpisodeEnd = true
                    )
                    if (isShortsAutoNext && decision.phase == EnginePhase.SETTLING) {
                        settlingForShortEnd = true
                        return decision.copy(statusDetail = "Next short...")
                    }
                    if (watchDramaAutoScroll && decision.phase == EnginePhase.SETTLING) {
                        startAutoScrollWatch(obs, signals, fromAutoPlayCue = false)
                        val tendency = autoScrollLearner.tendency(obs.packageName)
                        val waitSec = (settleTriggerAtMs - obs.timestampMs + 999L) / 1000L
                        return decision.copy(
                            statusDetail = "Waiting for app auto-scroll (${waitSec}s)",
                            logMessage = "${decision.logMessage} [$appLabel ${tendency.label}]"
                        )
                    }
                    return decision
                }
                EpisodeDetectionResult.Watching -> {
                    lastEpisodeHoldReasonLogged = null
                }
            }
        } else if (!autoNextActive) {
            episodeEndDetector.reset()
            lastEpisodeHoldReasonLogged = null
        }

        // Default: watching normal CDrama episode or Short/Reel
        phase = EnginePhase.WATCHING
        // Request gentle OCR fallback during normal watching, or faster cadence if an ad badge is visible.
        // In Shorts/Reels auto-next without an ad badge, skip idle OCR so it neither steals Android's
        // 1s takeScreenshot() slot from visual loop detection nor hallucinates timers from video text.
        val ocrCadence = when {
            !settings.ocrFallbackEnabled || signals.countdownSeconds != null -> OcrCadence.NONE
            signals.hasAdIndicator -> OcrCadence.AD_CONTEXT
            isShortsAutoNext -> OcrCadence.NONE
            else -> OcrCadence.IDLE_WATCHING
        }
        val wantVisualFrame = autoNextActive &&
            !signals.hasAdIndicator &&
            episodeEndDetector.needsVisualFrameSampling(settings)
        // When a short's end can be predicted from its progress bar, wake up right before it ends
        val shortEndWakeupMs = if (isShortsAutoNext && !signals.hasAdIndicator) {
            episodeEndDetector.predictedEndDelayMs(obs.timestampMs)
        } else {
            null
        }
        return EngineDecision(
            phase = EnginePhase.WATCHING,
            statusDetail = when {
                signals.hasAdIndicator -> "Ad detected - checking timer"
                isShortsAutoNext -> {
                    val feedWord = if (obs.packageName.contains("facebook") || obs.packageName.contains("instagram")) {
                        "Reels"
                    } else {
                        "Shorts"
                    }
                    "Watching $appLabel $feedWord (auto-next on)"
                }
                isDramaAutoNext -> "Watching $appLabel (auto-next on)"
                else -> "Watching $appLabel"
            },
            ocrCadence = ocrCadence,
            nextWakeupDelayMs = shortEndWakeupMs,
            shouldRequestVisualFrame = wantVisualFrame,
            fastVisualFrameSampling = wantVisualFrame && isShortsAutoNext,
            shouldRequestVisualTargetScan = settings.visualTargetingEnabled
        )
    }

    private fun enterOrUpdateCountdown(
        obs: ScreenObservation,
        observedSeconds: Int,
        signals: ParsedScreenSignals
    ): EngineDecision {
        val wasActive = phase == EnginePhase.COUNTDOWN_ACTIVE
        val prevSec = lastCountdownSec

        if (!wasActive) {
            phase = EnginePhase.COUNTDOWN_ACTIVE
            initialCountdownSec = observedSeconds
            lastCountdownSec = observedSeconds
            lowestCountdownSec = observedSeconds
            sawDecrement = false
            sawAdContextDuringCountdown = signals.hasAdIndicator || signals.isExplicitCountdownPhrase
            if (sawAdContextDuringCountdown) {
                episodeEndDetector.reset()
            }
            lastTimerSeenMs = obs.timestampMs
            lastSignalChangeMs = obs.timestampMs
            activeCountdownSource = obs.source

            val logMsg = if (sawAdContextDuringCountdown) {
                "Ad countdown started: ${observedSeconds}s (${signals.countdownRawText ?: "${observedSeconds}s"})"
            } else {
                "Potential timer spotted: ${observedSeconds}s (verifying countdown)"
            }
            return EngineDecision(
                phase = EnginePhase.COUNTDOWN_ACTIVE,
                remainingSeconds = observedSeconds,
                statusDetail = "Ad timer: ${observedSeconds}s",
                logMessage = logMsg
            )
        }

        // Already tracking a countdown: check monotonic decrease
        if (prevSec != null && observedSeconds < prevSec && (prevSec - observedSeconds) <= 5) {
            sawDecrement = true
            lastSignalChangeMs = obs.timestampMs
        } else if (prevSec != null && observedSeconds > prevSec + 3) {
            // A different larger number appeared (likely a new ad)
            initialCountdownSec = observedSeconds
            lowestCountdownSec = observedSeconds
            sawDecrement = false
            lastSignalChangeMs = obs.timestampMs
        }

        if (signals.hasAdIndicator || signals.isExplicitCountdownPhrase) {
            sawAdContextDuringCountdown = true
        }
        if (isCountdownConfirmed()) {
            episodeEndDetector.reset()
        }

        lastCountdownSec = observedSeconds
        lowestCountdownSec = minOf(lowestCountdownSec ?: observedSeconds, observedSeconds)
        lastTimerSeenMs = obs.timestampMs
        activeCountdownSource = obs.source

        // Guard: if a static non-ad number sits unchanged for > 4.5s (e.g. a video label "15s"), ignore it
        if (!sawAdContextDuringCountdown && !sawDecrement && (obs.timestampMs - lastSignalChangeMs) > 4500L) {
            clearCountdownTracking()
            phase = EnginePhase.WATCHING
            return EngineDecision(
                phase = EnginePhase.WATCHING,
                statusDetail = "Watching ${obs.activeAppLabel.ifBlank { "TikTok" }}"
            )
        }

        val confirmedLabel = if (isCountdownConfirmed()) "Ad timer: ${observedSeconds}s" else "Checking timer: ${observedSeconds}s"
        return EngineDecision(
            phase = EnginePhase.COUNTDOWN_ACTIVE,
            remainingSeconds = observedSeconds,
            statusDetail = confirmedLabel
        )
    }

    private fun isCountdownConfirmed(): Boolean {
        return sawAdContextDuringCountdown || sawDecrement
    }

    private fun startAutoScrollWatch(
        obs: ScreenObservation,
        signals: ParsedScreenSignals,
        fromAutoPlayCue: Boolean
    ) {
        settlingWatchAutoScroll = true
        settlingForAutoPlayCue = fromAutoPlayCue
        settleStartedAtMs = obs.timestampMs
        episodeNumberAtEnd = if (obs.source == "Accessibility") signals.episodeNumber else null
    }

    /**
     * Signs that the app itself moved on to another episode while Chero was waiting:
     * a scroll Chero did not make, or the on-screen episode number changing ("Ep 12" -> "Ep 13").
     */
    private fun autoAdvanceEvidence(obs: ScreenObservation, signals: ParsedScreenSignals): String? {
        if (obs.userScrolledSinceLastScan) return "feed scrolled"
        val before = episodeNumberAtEnd
        val now = signals.episodeNumber
        if (obs.source == "Accessibility" && now != null) {
            if (before == null) {
                episodeNumberAtEnd = now
            } else if (now != before) {
                return "Ep $before -> Ep $now"
            }
        }
        return null
    }

    private fun onAppAutoScrolled(obs: ScreenObservation, appLabel: String, evidence: String): EngineDecision {
        autoScrollLearner.record(obs.packageName, appAutoScrolled = true)
        val summary = autoScrollLearner.summary(obs.packageName)
        clearSettlingState()
        clearCountdownTracking()
        episodeEndDetector.reset()
        phase = EnginePhase.WATCHING
        return EngineDecision(
            phase = EnginePhase.WATCHING,
            statusDetail = "$appLabel moved to the next episode itself",
            logMessage = "$appLabel auto-scrolled to the next episode ($evidence) - no swipe needed ($summary)"
        )
    }

    private fun beginSettling(
        nowMs: Long,
        settings: CheroSettings,
        reason: String,
        delayOverrideMs: Long? = null,
        isNoCountdownAd: Boolean = false,
        source: String? = null,
        adFingerprint: String? = null,
        tapTarget: ScreenNodeInfo? = null,
        isEpisodeEnd: Boolean = false,
        visualTargetId: String? = null
    ): EngineDecision {
        clearCountdownTracking()
        val delayMs = (delayOverrideMs ?: settings.postCountdownDelayMs).coerceAtLeast(0L)
        if (delayMs <= 0L) {
            val overrideType = when {
                visualTargetId != null -> SkipTriggerType.VISUAL_TARGET
                isEpisodeEnd -> SkipTriggerType.EPISODE_END
                else -> null
            }
            if (tapTarget != null) {
                return triggerTap(
                    nowMs = nowMs,
                    settings = settings,
                    target = tapTarget,
                    reason = reason,
                    triggerTypeOverride = overrideType
                ).copy(matchedVisualTargetId = visualTargetId)
            }
            return triggerSwipe(
                nowMs = nowMs,
                settings = settings,
                reason = reason,
                isFastNoCountdownSwipe = isNoCountdownAd,
                noCountdownFingerprint = adFingerprint,
                triggerTypeOverride = overrideType
            ).copy(matchedVisualTargetId = visualTargetId)
        }
        phase = EnginePhase.SETTLING
        settleTriggerAtMs = nowMs + delayMs
        pendingSwipeReason = reason
        settlingForNoCountdownAd = isNoCountdownAd
        settlingForEpisodeEnd = isEpisodeEnd
        settlingVisualTargetId = visualTargetId
        settlingSource = source
        settlingAdFingerprint = adFingerprint
        pendingTapTarget = tapTarget
        val status = when {
            visualTargetId != null -> "Visual tap..."
            isEpisodeEnd && tapTarget != null -> "Tapping Next Episode..."
            isEpisodeEnd -> "Next episode..."
            tapTarget != null -> "Tapping skip..."
            isNoCountdownAd -> "Ad found, swiping..."
            else -> "Ready, swiping up..."
        }
        return EngineDecision(
            phase = EnginePhase.SETTLING,
            statusDetail = status,
            logMessage = "$reason -> waiting ${delayMs}ms before ${if (tapTarget != null) "tap" else "swipe"}",
            nextWakeupDelayMs = delayMs,
            isEpisodeAction = isEpisodeEnd,
            matchedVisualTargetId = visualTargetId
        )
    }

    private fun triggerTap(
        nowMs: Long,
        settings: CheroSettings,
        target: ScreenNodeInfo,
        reason: String,
        triggerTypeOverride: SkipTriggerType? = null
    ): EngineDecision {
        clearCountdownTracking()
        clearSettlingState()
        clearNoCountdownGuard()
        episodeEndDetector.reset()
        phase = EnginePhase.COOLDOWN
        val isEpisode = triggerTypeOverride == SkipTriggerType.EPISODE_END
        lastCooldownWasFastAdSwipe = !isEpisode

        val effectiveCooldownMs = if (isEpisode) settings.swipeCooldownMs else minOf(settings.swipeCooldownMs, 2500L)
        cooldownUntilMs = nowMs + effectiveCooldownMs
        fixedModeStartMs = nowMs + effectiveCooldownMs
        val resolvedType = triggerTypeOverride ?: SkipTriggerType.SKIP_BUTTON
        return EngineDecision(
            phase = EnginePhase.COOLDOWN,
            action = EngineAction.TAP_TARGET,
            tapTarget = target,
            triggerType = resolvedType,
            remainingSeconds = ((effectiveCooldownMs + 999L) / 1000L).toInt(),
            statusDetail = if (isEpisode) "Next episode!" else "Tapped skip!",
            swipeReason = reason,
            logMessage = "Triggering ${if (isEpisode) "next-episode" else "skip"} tap (${target.centerX},${target.centerY}): $reason",
            isEpisodeAction = isEpisode
        )
    }

    private fun triggerSwipe(
        nowMs: Long,
        settings: CheroSettings,
        reason: String,
        isFastNoCountdownSwipe: Boolean = false,
        isShortAutoNextSwipe: Boolean = false,
        noCountdownFingerprint: String? = null,
        triggerTypeOverride: SkipTriggerType? = null
    ): EngineDecision {
        clearCountdownTracking()
        clearSettlingState()
        episodeEndDetector.reset()
        phase = EnginePhase.COOLDOWN

        val effectiveCooldownMs = if (isFastNoCountdownSwipe) {
            if (noCountdownFingerprint != null && noCountdownFingerprint == lastNoCountdownFingerprint) {
                noCountdownSwipeAttempts += 1
            } else {
                lastNoCountdownFingerprint = noCountdownFingerprint
                noCountdownSwipeAttempts = 1
                loggedStuckBackoff = false
            }
            lastCooldownWasFastAdSwipe = true
            minOf(settings.swipeCooldownMs, 2500L)
        } else if (isShortAutoNextSwipe) {
            lastCooldownWasFastAdSwipe = false
            clearNoCountdownGuard()
            // Short cooldown after advancing a Short/Reel so opening-frame capture starts early on the next clip
            minOf(settings.swipeCooldownMs, 1800L)
        } else {
            lastCooldownWasFastAdSwipe = false
            clearNoCountdownGuard()
            settings.swipeCooldownMs
        }

        cooldownUntilMs = nowMs + effectiveCooldownMs
        fixedModeStartMs = nowMs + effectiveCooldownMs
        val resolvedType = triggerTypeOverride ?: if (isFastNoCountdownSwipe) {
            SkipTriggerType.INSTANT_AD
        } else {
            SkipTriggerType.COUNTDOWN
        }
        val isEpisode = resolvedType == SkipTriggerType.EPISODE_END
        return EngineDecision(
            phase = EnginePhase.COOLDOWN,
            action = EngineAction.SWIPE_UP,
            triggerType = resolvedType,
            remainingSeconds = ((effectiveCooldownMs + 999L) / 1000L).toInt(),
            statusDetail = if (isEpisode) "Next episode!" else "Swiped up!",
            swipeReason = reason,
            logMessage = "Triggering swipe-up: $reason",
            isEpisodeAction = isEpisode
        )
    }

    private fun computeEpisodeContentFingerprint(texts: List<String>): String {
        val dynamicPattern = Regex("""^\d+(?:[:.,]\d+)?(?:\s*/\s*\d+:\d+)?[kmb]?$""")
        val engagementCounterPattern = Regex(
            """^(?:\d[\d.,]*[kmb]?\s+(?:likes?|reactions?|comments?|shares?|saves?|views?|reposts?)|(?:share|save|like|comment),\s*\d[\d.,]*[kmb]?\s+\w+)$"""
        )
        val stableTokens = texts
            .map { it.trim().lowercase().replace(Regex("\\s+"), " ") }
            .filter {
                it.length in 3..80 &&
                    !dynamicPattern.matches(it) &&
                    !engagementCounterPattern.matches(it)
            }
            .distinct()
            .sorted()
            .take(6)
        return stableTokens.joinToString("|")
    }

    private fun computeScreenFingerprint(texts: List<String>, badge: String): String {
        val counterPattern = Regex("""^\d+(?:[.,]\d+)?[kmb]?$""")
        val stableTokens = texts
            .map { it.trim().lowercase().replace(Regex("\\s+"), " ") }
            .filter { it.length in 2..60 && !counterPattern.matches(it) }
            .distinct()
            .sorted()
            .take(8)
        return if (stableTokens.isEmpty()) badge.lowercase() else stableTokens.joinToString("|")
    }

    private fun handleFixedTimerMode(obs: ScreenObservation, settings: CheroSettings): EngineDecision {
        if (fixedModeStartMs == 0L) {
            fixedModeStartMs = obs.timestampMs
        }
        val intervalMs = settings.fixedIntervalSeconds.coerceAtLeast(5) * 1000L
        val elapsed = obs.timestampMs - fixedModeStartMs
        if (elapsed >= intervalMs) {
            return triggerSwipe(
                nowMs = obs.timestampMs,
                settings = settings,
                reason = "Fixed timer (${settings.fixedIntervalSeconds}s)",
                triggerTypeOverride = SkipTriggerType.FIXED_TIMER
            )
        }
        val remaining = ((intervalMs - elapsed + 999L) / 1000L).toInt().coerceAtLeast(1)
        phase = EnginePhase.COUNTDOWN_ACTIVE
        return EngineDecision(
            phase = EnginePhase.COUNTDOWN_ACTIVE,
            remainingSeconds = remaining,
            statusDetail = "Next swipe in ${remaining}s"
        )
    }

    /**
     * Mid-roll / overlay ad handler for SOCIAL_SHORTS (Facebook Reels, YouTube Shorts, Instagram).
     * Never dispatches SWIPE_UP so the user's Reel resumes automatically after the ad finishes.
     * Taps clickable Skip/Close buttons when available, and pauses visual loop tracking without
     * wiping the Reel's captured opening frames.
     */
    private fun handleInStreamReelAd(
        obs: ScreenObservation,
        signals: ParsedScreenSignals,
        settings: CheroSettings,
        appLabel: String,
        effectiveProfile: AppActionProfile
    ): EngineDecision {
        clearCountdownTracking()
        clearNoCountdownGuard()

        val shouldMute = settings.muteVideoAds

        // If already settling to TAP a Skip/Close button on this mid-roll ad, complete the tap
        if (phase == EnginePhase.SETTLING && pendingTapTarget != null) {
            if (signals.clickableSkipTarget != null) {
                pendingTapTarget = signals.clickableSkipTarget
            }
            if (obs.timestampMs >= settleTriggerAtMs) {
                val target = pendingTapTarget ?: signals.clickableSkipTarget
                if (target != null) {
                    val reason = pendingSwipeReason ?: "Tap Skip button ($appLabel mid-roll ad)"
                    return triggerTap(
                        nowMs = obs.timestampMs,
                        settings = settings,
                        target = target,
                        reason = reason,
                        triggerTypeOverride = SkipTriggerType.SKIP_BUTTON
                    ).copy(
                        effectiveAppProfile = effectiveProfile,
                        shouldMuteAdAudio = false
                    )
                }
            }
            return EngineDecision(
                phase = EnginePhase.SETTLING,
                statusDetail = "Tapping skip...",
                nextWakeupDelayMs = (settleTriggerAtMs - obs.timestampMs).coerceAtLeast(1L),
                effectiveAppProfile = effectiveProfile,
                shouldMuteAdAudio = shouldMute,
                shouldRequestVisualFrame = false,
                ocrCadence = OcrCadence.NONE
            )
        } else if (phase == EnginePhase.SETTLING) {
            // Cancel any pending swipe-up immediately so we never skip away from the user's Reel
            clearSettlingState()
        }

        // Priority 1: Tap clickable Skip Ad / Close Ad button to resume the Reel immediately
        if (settings.tapSkipButtons && signals.clickableSkipTarget != null) {
            val btnLabel = signals.clickableSkipTarget.text.ifEmpty {
                signals.clickableSkipTarget.viewId?.substringAfterLast("/") ?: "Skip"
            }
            return beginSettling(
                nowMs = obs.timestampMs,
                settings = settings,
                reason = "Skip mid-roll ad ($appLabel): \"$btnLabel\"",
                delayOverrideMs = 250L,
                tapTarget = signals.clickableSkipTarget,
                isEpisodeEnd = false
            ).copy(
                effectiveAppProfile = effectiveProfile,
                shouldMuteAdAudio = shouldMute,
                shouldRequestVisualFrame = false,
                ocrCadence = OcrCadence.NONE
            )
        }

        // Priority 2: Wait patiently for the mid-roll ad to finish and auto-resume the Reel
        phase = EnginePhase.WATCHING
        val logOnce = if (!lastInStreamAdLogged) {
            lastInStreamAdLogged = true
            "Mid-roll ad detected ($appLabel) - holding swipe until video resumes"
        } else null
        val statusText = when {
            shouldMute -> "Mid-roll ad muted - waiting to resume"
            signals.countdownSeconds != null -> "Mid-roll ad (${signals.countdownSeconds}s) - waiting to resume"
            else -> "Mid-roll ad - waiting to resume"
        }
        return EngineDecision(
            phase = EnginePhase.WATCHING,
            remainingSeconds = signals.countdownSeconds,
            statusDetail = statusText,
            logMessage = logOnce,
            ocrCadence = OcrCadence.NONE,
            effectiveAppProfile = effectiveProfile,
            shouldMuteAdAudio = shouldMute,
            shouldRequestVisualFrame = false
        )
    }

    /**
     * Safe Tap-Skip-Only handler for YouTube regular videos, Facebook Watch, and streaming apps
     * (Bilibili, iQIYI, WeTV, Viu, Loklok). Never dispatches SWIPE_UP.
     */
    private fun handleTapOnlyMode(
        obs: ScreenObservation,
        signals: ParsedScreenSignals,
        settings: CheroSettings,
        appLabel: String
    ): EngineDecision {
        clearCountdownTracking()
        episodeEndDetector.reset()

        val activeAdForMute = settings.muteVideoAds &&
            (signals.hasActiveVideoAd || (signals.hasAdIndicator && signals.countdownSeconds != null))

        // If already settling for a tap target in Tap-Only mode
        if (phase == EnginePhase.SETTLING && pendingTapTarget != null) {
            val visualId = settlingVisualTargetId
            val refreshedSkip = if (settings.tapSkipButtons) signals.clickableSkipTarget else null
            val refreshedContinuity = signals.clickableContinuityTarget
            val currentTarget = refreshedSkip ?: refreshedContinuity

            if (visualId == null) {
                if (currentTarget != null) {
                    pendingTapTarget = currentTarget
                } else if (obs.source != "OCR" && obs.texts.isNotEmpty() && !signals.hasAdIndicator) {
                    clearSettlingState()
                    phase = EnginePhase.WATCHING
                    return EngineDecision(
                        phase = EnginePhase.WATCHING,
                        statusDetail = "Watching $appLabel (Tap Skip Only)",
                        logMessage = "Tap target cleared before tap",
                        effectiveAppProfile = AppActionProfile.TAP_ONLY,
                        shouldMuteAdAudio = activeAdForMute,
                        shouldRequestVisualTargetScan = settings.visualTargetingEnabled
                    )
                }
            }

            if (obs.timestampMs >= settleTriggerAtMs) {
                val target = pendingTapTarget ?: currentTarget
                if (target != null) {
                    val reason = pendingSwipeReason ?: "Tap Skip button"
                    val wasEpisode = settlingForEpisodeEnd
                    val triggerType = when {
                        visualId != null -> SkipTriggerType.VISUAL_TARGET
                        wasEpisode -> SkipTriggerType.EPISODE_END
                        else -> SkipTriggerType.SKIP_BUTTON
                    }
                    return triggerTap(
                        nowMs = obs.timestampMs,
                        settings = settings,
                        target = target,
                        reason = reason,
                        triggerTypeOverride = triggerType
                    ).copy(
                        effectiveAppProfile = AppActionProfile.TAP_ONLY,
                        shouldMuteAdAudio = false,
                        matchedVisualTargetId = visualId
                    )
                }
            }

            return EngineDecision(
                phase = EnginePhase.SETTLING,
                statusDetail = when {
                    visualId != null -> "Visual tap..."
                    settlingForEpisodeEnd -> "Tapping next..."
                    else -> "Tapping skip..."
                },
                nextWakeupDelayMs = (settleTriggerAtMs - obs.timestampMs).coerceAtLeast(1L),
                isEpisodeAction = settlingForEpisodeEnd,
                effectiveAppProfile = AppActionProfile.TAP_ONLY,
                shouldMuteAdAudio = activeAdForMute,
                matchedVisualTargetId = visualId
            )
        } else if (phase == EnginePhase.SETTLING) {
            // Clear any swipe-based settling state if we transitioned into Tap-Only mode
            clearSettlingState()
        }

        // Priority 1: Clickable Skip / Close Ad button
        if (settings.tapSkipButtons && signals.clickableSkipTarget != null &&
            (signals.isHighConfidenceSkipTarget || signals.hasAdIndicator || signals.hasActiveVideoAd)
        ) {
            val btnLabel = signals.clickableSkipTarget.text.ifEmpty {
                signals.clickableSkipTarget.viewId?.substringAfterLast("/") ?: "Skip"
            }
            return beginSettling(
                nowMs = obs.timestampMs,
                settings = settings,
                reason = "Skip button detected ($appLabel): \"$btnLabel\"",
                delayOverrideMs = 250L,
                tapTarget = signals.clickableSkipTarget,
                isEpisodeEnd = false
            ).copy(
                effectiveAppProfile = AppActionProfile.TAP_ONLY,
                shouldMuteAdAudio = activeAdForMute
            )
        }

        // Priority 2: Always-on hands-free continuity & promo-dismiss buttons
        // (Skip Intro, Skip Recap, Next Episode, Are you still watching -> Yes/Continue, promo Dismiss/No thanks)
        if (signals.clickableContinuityTarget != null) {
            val label = signals.continuityTargetLabel ?: "Continue"
            val isPromo = signals.continuityIsPromoDismiss
            return beginSettling(
                nowMs = obs.timestampMs,
                settings = settings,
                reason = if (isPromo) "Dismiss promo ($appLabel): \"$label\"" else "Hands-free tap ($appLabel): \"$label\"",
                delayOverrideMs = 350L,
                tapTarget = signals.clickableContinuityTarget,
                isEpisodeEnd = !isPromo
            ).copy(
                effectiveAppProfile = AppActionProfile.TAP_ONLY,
                shouldMuteAdAudio = activeAdForMute
            )
        }

        // Active unskippable / pre-skip video ad: wait patiently for Skip button (and optionally mute audio)
        if (signals.hasActiveVideoAd || (signals.hasAdIndicator && signals.countdownSeconds != null)) {
            phase = EnginePhase.WATCHING
            val statusText = when {
                activeAdForMute -> "Ad muted - waiting for Skip"
                signals.countdownSeconds != null -> "Ad (${signals.countdownSeconds}s) - waiting for Skip"
                else -> "Ad playing - waiting for Skip"
            }
            return EngineDecision(
                phase = EnginePhase.WATCHING,
                remainingSeconds = signals.countdownSeconds,
                statusDetail = statusText,
                ocrCadence = OcrCadence.NONE,
                effectiveAppProfile = AppActionProfile.TAP_ONLY,
                shouldMuteAdAudio = activeAdForMute
            )
        }

        phase = EnginePhase.WATCHING
        return EngineDecision(
            phase = EnginePhase.WATCHING,
            statusDetail = "Watching $appLabel (Tap Skip Only)",
            ocrCadence = OcrCadence.NONE,
            effectiveAppProfile = AppActionProfile.TAP_ONLY,
            shouldMuteAdAudio = false,
            shouldRequestVisualTargetScan = settings.visualTargetingEnabled
        )
    }
}
