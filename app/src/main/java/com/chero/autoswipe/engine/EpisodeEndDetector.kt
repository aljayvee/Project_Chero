package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings
import kotlin.math.abs
import kotlin.math.roundToInt

data class EpisodeObservation(
    val timestampMs: Long,
    val contentFingerprint: String,
    val playbackProgressFraction: Float? = null,
    val playbackDurationSec: Int? = null,
    val episodeEndCue: String? = null,
    val clickableNextEpisodeTarget: ScreenNodeInfo? = null,
    val paywallReason: String? = null,
    val hasManualPauseIndicator: Boolean = false,
    val isAudioActive: Boolean? = null,
    val lastUserTapMs: Long = 0L,
    val userScrolledSinceLastScan: Boolean = false,
    val frameFingerprint: VideoFrameFingerprint? = null,
    val source: String = "Accessibility",
    /** YouTube Shorts / Facebook Reels: swipe right before the end instead of waiting for a full stop. */
    val isShortForm: Boolean = false
)

sealed interface EpisodeDetectionResult {
    data object Watching : EpisodeDetectionResult
    data class Hold(val reason: String) : EpisodeDetectionResult
    data class EndDetected(
        val reason: String,
        val tapTarget: ScreenNodeInfo? = null
    ) : EpisodeDetectionResult
}

/**
 * Pure-Kotlin stateful detector for normal short-drama episodes when auto-scroll is missing.
 *
 * Layered detection priority:
 * 1. Safety holds: paywall / coin-unlock / VIP gates and manual user pauses.
 * 2. Layer 1A (Accessibility): clickable "Next Episode" buttons or explicit "Replay" / "Watch again" cues.
 * 3. Layer 1B (Accessibility): SeekBar RangeInfo or mm:ss / mm:ss playback progress completion & loop reset.
 * 4. Layer 2 (Lightweight Audio + Visual backup on Android 11+ when Layer 1 has no SeekBar):
 *    - Frozen-frame + silence detection for episodes that stop on the final frame.
 *    - Opening-frame perceptual loop detection (2 consecutive moving frames matching early intro frames).
 */
class EpisodeEndDetector {

    companion object {
        private const val MIN_PROGRESS_WATCH_MS = 5_000L
        private const val PROGRESS_LOOP_HIGH_THRESHOLD = 0.85f
        private const val PROGRESS_LOOP_LOW_THRESHOLD = 0.15f
        private const val PROGRESS_END_STALL_THRESHOLD = 0.97f
        private const val PROGRESS_END_STALL_MS = 1_200L

        private const val MANUAL_PAUSE_TAP_WINDOW_MS = 10_000L

        private const val OPENING_CAPTURE_START_MS = 2_000L
        private const val OPENING_CAPTURE_END_MS = 10_000L
        private const val OPENING_CAPTURE_MIN_SPACING_MS = 1_500L
        private const val MAX_OPENING_FRAMES = 4

        private const val MOTION_DELTA_THRESHOLD = 0.022f
        private const val FROZEN_DELTA_THRESHOLD = 0.018f
        private const val PURE_FREEZE_EXTRA_MS = 2_500L

        // Short-form (YouTube Shorts / Facebook Reels) tuning: shorts are brief and loop forever,
        // so Chero confirms playback sooner and swipes just before the loop instead of after a stall.
        private const val SHORT_MIN_PROGRESS_WATCH_MS = 3_000L
        private const val SHORT_LOOP_HIGH_THRESHOLD = 0.70f
        private const val SHORT_LOOP_LOW_THRESHOLD = 0.20f
        private const val SHORT_NEAR_END_FRACTION = 0.94f
        private const val SHORT_NEAR_END_REMAINING_MS = 900L
        /** Predicted wakeups land this far inside the near-end window, so the check surely passes. */
        private const val SHORT_WAKEUP_INSIDE_WINDOW_MS = 200L
        private const val SHORT_MAX_PREDICTED_WAKEUP_MS = 5_000L

        // Short-form visual loop backup (e.g. Facebook Reels, which expose no SeekBar / clock):
        // capture more opening frames earlier and tolerate dark/letterboxed clips and sampling phase offset.
        private const val SHORT_OPENING_CAPTURE_START_MS = 400L
        private const val SHORT_OPENING_CAPTURE_END_MS = 8_000L
        private const val SHORT_OPENING_CAPTURE_MIN_SPACING_MS = 900L
        private const val SHORT_MAX_OPENING_FRAMES = 6
        private const val SHORT_MIN_CONTRAST_STDDEV = 0.035f
        private const val SHORT_MOTION_DELTA_THRESHOLD = 0.012f
        private const val SHORT_FROZEN_DELTA_THRESHOLD = 0.009f
        private const val SHORT_LOOP_SIMILARITY_RELAX = 0.03f
        private const val SHORT_DEPARTURE_MARGIN = 0.06f
        private const val SHORT_LOOP_BRIDGE_WINDOW_MS = 3_500L
    }

    private var episodeStartMs: Long = -1L
    private var lastObservationMs: Long = -1L
    private var lastContentFingerprint: String = ""

    // Layer 1B: Progress / SeekBar tracking
    private var sawProgressOnEpisode: Boolean = false
    private var progressStartMs: Long = -1L
    private var lastProgressFraction: Float? = null
    private var maxProgressSeen: Float = 0f
    private var progressAdvanceCount: Int = 0
    private var progressEndStallSinceMs: Long = -1L

    // Short-form playback-rate estimate (progress fraction per ms), from two progress samples
    private var rateAnchorMs: Long = -1L
    private var rateAnchorProgress: Float = 0f
    private var progressPerMs: Float = 0f
    private var lastProgressSampleMs: Long = -1L
    private var lastShortForm: Boolean = false

    // Layer 2: Lightweight visual + audio tracking
    private var activePlaybackAccumMs: Long = 0L
    private var lastPlaybackAccumMs: Long = -1L
    private var activeAudioAccumMs: Long = 0L
    private var audioSilentSinceMs: Long = -1L
    private var sawVisualMotion: Boolean = false
    private var lastFrame: VideoFrameFingerprint? = null
    private var frozenSinceMs: Long = -1L
    private var silenceWhileFrozenSinceMs: Long = -1L
    private val openingFrames = ArrayList<VideoFrameFingerprint>(SHORT_MAX_OPENING_FRAMES)
    private var lastOpeningCaptureMs: Long = -1L
    private var departedFromOpening: Boolean = false
    private var lastMatchedOpeningIndex: Int = -1
    private var lastOpeningMatchMs: Long = -1L
    private var consecutiveOpeningMatches: Int = 0

    var lastVisualDebugSummary: String? = null
        private set

    fun reset() {
        episodeStartMs = -1L
        lastObservationMs = -1L
        lastContentFingerprint = ""
        sawProgressOnEpisode = false
        progressStartMs = -1L
        lastProgressFraction = null
        maxProgressSeen = 0f
        progressAdvanceCount = 0
        progressEndStallSinceMs = -1L
        rateAnchorMs = -1L
        rateAnchorProgress = 0f
        progressPerMs = 0f
        lastProgressSampleMs = -1L
        activePlaybackAccumMs = 0L
        lastPlaybackAccumMs = -1L
        activeAudioAccumMs = 0L
        audioSilentSinceMs = -1L
        sawVisualMotion = false
        lastFrame = null
        frozenSinceMs = -1L
        silenceWhileFrozenSinceMs = -1L
        openingFrames.clear()
        lastOpeningCaptureMs = -1L
        departedFromOpening = false
        lastMatchedOpeningIndex = -1
        lastOpeningMatchMs = -1L
        consecutiveOpeningMatches = 0
        lastVisualDebugSummary = null
    }

    /**
     * Visual frame sampling is only needed when Layer 1 has not observed an active SeekBar/clock
     * on the current episode.
     */
    fun needsVisualFrameSampling(settings: CheroSettings): Boolean {
        return settings.episodeVisualBackupEnabled && !sawProgressOnEpisode
    }

    /**
     * For a short-form video whose progress bar is visible, predicts how long until it reaches
     * the near-end point, so the caller can schedule a scan right then instead of waiting for the
     * next heartbeat. Returns null when there is no reliable estimate yet.
     */
    fun predictedEndDelayMs(nowMs: Long): Long? {
        if (!lastShortForm || !sawProgressOnEpisode || progressPerMs <= 0f || lastProgressSampleMs < 0L) {
            return null
        }
        val current = (lastProgressFraction ?: return null) + progressPerMs * (nowMs - lastProgressSampleMs)
        val remainingMs = ((1f - current) / progressPerMs).toLong()
        val wakeMs = remainingMs - SHORT_NEAR_END_REMAINING_MS + SHORT_WAKEUP_INSIDE_WINDOW_MS
        return if (wakeMs in 1L..SHORT_MAX_PREDICTED_WAKEUP_MS) wakeMs else null
    }

    fun onObservation(
        obs: EpisodeObservation,
        settings: CheroSettings
    ): EpisodeDetectionResult {
        // Reset cleanly if the user manually scrolled to a different episode
        if (obs.userScrolledSinceLastScan) {
            reset()
        }

        // Switching between drama episodes and Shorts/Reels uses different thresholds: start over
        if (obs.isShortForm != lastShortForm) {
            reset()
            lastShortForm = obs.isShortForm
        }

        // Reset cleanly if the Accessibility screen identity changed substantially (manual swipe without scroll event)
        if (obs.source == "Accessibility" &&
            obs.contentFingerprint.isNotEmpty() &&
            lastContentFingerprint.isNotEmpty() &&
            obs.contentFingerprint != lastContentFingerprint &&
            !sawProgressNearEnd()
        ) {
            reset()
        }

        if (episodeStartMs < 0L) {
            episodeStartMs = obs.timestampMs
            lastObservationMs = obs.timestampMs
        }
        if (obs.source == "Accessibility" && obs.contentFingerprint.isNotEmpty()) {
            lastContentFingerprint = obs.contentFingerprint
        }

        // Guard 1: Paywall / Coin-unlock / VIP screen -> hold immediately
        if (obs.paywallReason != null) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            audioSilentSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            lastObservationMs = obs.timestampMs
            return EpisodeDetectionResult.Hold("Episode locked (${obs.paywallReason})")
        }

        // Guard 2: Manual pause (visible pause indicator OR recent user tap followed by audio stop mid-episode).
        // On muted short-form Reels that are visibly moving, a tap (like toggling controls or Chero's pill) is not a pause.
        val recentUserTap = obs.lastUserTapMs > 0L && (obs.timestampMs - obs.lastUserTapMs) in 0L..MANUAL_PAUSE_TAP_WINDOW_MS
        val progressNotAtEnd = (obs.playbackProgressFraction ?: maxProgressSeen) < 0.92f
        val visuallyPlayingMutedShort = obs.isShortForm && sawVisualMotion && frozenSinceMs < 0L
        val manualPauseByTapAndSilence = recentUserTap && obs.isAudioActive == false && progressNotAtEnd && !visuallyPlayingMutedShort
        if (obs.hasManualPauseIndicator || manualPauseByTapAndSilence) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            audioSilentSinceMs = -1L
            progressEndStallSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            lastOpeningMatchMs = -1L
            lastObservationMs = obs.timestampMs
            return EpisodeDetectionResult.Hold("Paused manually")
        }

        // Layer 1A: Explicit clickable "Next Episode" button or "Replay" / "Watch again" cue
        if (settings.tapNextEpisodeButtons && obs.clickableNextEpisodeTarget != null) {
            val label = obs.clickableNextEpisodeTarget.text.ifEmpty {
                obs.clickableNextEpisodeTarget.viewId?.substringAfterLast("/") ?: "Next Episode"
            }
            lastObservationMs = obs.timestampMs
            return EpisodeDetectionResult.EndDetected(
                reason = "Next episode button: \"$label\"",
                tapTarget = obs.clickableNextEpisodeTarget
            )
        }

        // Shorts feeds can carry a "Replay"-style label on every video, so for short-form videos
        // the cue only counts once the current short has played for a few seconds.
        val endCueAllowed = !obs.isShortForm ||
            obs.timestampMs - episodeStartMs >= SHORT_MIN_PROGRESS_WATCH_MS
        if (obs.episodeEndCue != null && endCueAllowed) {
            lastObservationMs = obs.timestampMs
            return EpisodeDetectionResult.EndDetected(
                reason = "Episode end cue: \"${obs.episodeEndCue}\"",
                tapTarget = null
            )
        }

        // Layer 1B: SeekBar RangeInfo or mm:ss / mm:ss playback clock tracking
        val progress = obs.playbackProgressFraction
        if (progress != null) {
            val progressResult = if (obs.isShortForm) {
                evaluateShortProgressSignal(obs.timestampMs, progress, obs.playbackDurationSec)
            } else {
                evaluateProgressSignal(obs.timestampMs, progress)
            }
            if (progressResult != null) {
                lastObservationMs = obs.timestampMs
                return progressResult
            }
        }

        // Layer 2: Lightweight Audio + Visual Backup (only when Layer 1 has no SeekBar on this episode)
        if (settings.episodeVisualBackupEnabled && !sawProgressOnEpisode) {
            val minWatchMs = effectiveMinWatchBeforeVisualMs(obs.isShortForm, settings.episodeSensitivity)
            val deltaMs = (obs.timestampMs - lastObservationMs).coerceIn(0L, 4_000L)
            if (obs.isAudioActive == true) {
                audioSilentSinceMs = -1L
                if (deltaMs > 0L) {
                    activeAudioAccumMs += deltaMs
                }
                if (obs.frameFingerprint == null) {
                    accumulatePlayback(obs.timestampMs)
                }
            } else if (obs.isAudioActive == false) {
                if (activeAudioAccumMs >= minWatchMs) {
                    if (audioSilentSinceMs < 0L) {
                        audioSilentSinceMs = obs.timestampMs
                    } else if (obs.timestampMs - audioSilentSinceMs >= settings.episodeSensitivity.freezeConfirmMs) {
                        // Works even on FLAG_SECURE drama windows where screenshots are blank black
                        lastObservationMs = obs.timestampMs
                        val label = if (obs.isShortForm) "Short" else "Episode"
                        return EpisodeDetectionResult.EndDetected("$label stopped (playback audio ended)")
                    }
                }
            }

            if (obs.frameFingerprint != null) {
                val visualResult = evaluateVisualFrame(
                    frame = obs.frameFingerprint,
                    isAudioActive = obs.isAudioActive,
                    isShortForm = obs.isShortForm,
                    settings = settings
                )
                lastObservationMs = obs.timestampMs
                return visualResult
            }
        }

        lastObservationMs = obs.timestampMs
        return EpisodeDetectionResult.Watching
    }

    private fun sawProgressNearEnd(): Boolean {
        return sawProgressOnEpisode && maxProgressSeen >= PROGRESS_LOOP_HIGH_THRESHOLD
    }

    private fun evaluateProgressSignal(nowMs: Long, progress: Float): EpisodeDetectionResult? {
        if (!sawProgressOnEpisode) {
            sawProgressOnEpisode = true
            progressStartMs = nowMs
            lastProgressFraction = progress
            maxProgressSeen = progress
            progressAdvanceCount = 0
            progressEndStallSinceMs = 0L
            return null
        }

        val prev = lastProgressFraction ?: progress
        val progressWatchMs = nowMs - progressStartMs

        // Detect forward playback progression
        if (progress > prev + 0.005f) {
            progressAdvanceCount += 1
        }

        val confirmedPlaying = progressAdvanceCount >= 2 && progressWatchMs >= MIN_PROGRESS_WATCH_MS

        // Case A: Episode looped back from near-end (>= 85%) to start (<= 15%)
        if (confirmedPlaying &&
            maxProgressSeen >= PROGRESS_LOOP_HIGH_THRESHOLD &&
            progress <= PROGRESS_LOOP_LOW_THRESHOLD
        ) {
            return EpisodeDetectionResult.EndDetected("Episode looped (progress reset)")
        }

        if (progress > maxProgressSeen) {
            maxProgressSeen = progress
        }

        // Case B: Episode reached >= 97% and stalled there
        if (confirmedPlaying && progress >= PROGRESS_END_STALL_THRESHOLD) {
            if (progressEndStallSinceMs < 0L) {
                progressEndStallSinceMs = nowMs
            } else if (nowMs - progressEndStallSinceMs >= PROGRESS_END_STALL_MS) {
                return EpisodeDetectionResult.EndDetected("Episode finished (progress 100%)")
            }
        } else {
            progressEndStallSinceMs = -1L
        }

        lastProgressFraction = progress
        return null
    }

    /**
     * Short-form (YouTube Shorts / Facebook Reels) progress handling. Shorts never stop: they loop.
     * So instead of waiting for a stall at 100%, Chero swipes when the short is within
     * [SHORT_NEAR_END_REMAINING_MS] of its end, or as soon as it is seen jumping back to the start.
     * The remaining time comes from the "0:12 / 0:45" clock when shown, otherwise from the
     * playback rate measured off the progress bar's accessibility RangeInfo.
     */
    private fun evaluateShortProgressSignal(
        nowMs: Long,
        progress: Float,
        durationSec: Int?
    ): EpisodeDetectionResult? {
        if (!sawProgressOnEpisode) {
            sawProgressOnEpisode = true
            progressStartMs = nowMs
            lastProgressFraction = progress
            maxProgressSeen = progress
            progressAdvanceCount = 0
            rateAnchorMs = nowMs
            rateAnchorProgress = progress
            progressPerMs = 0f
            lastProgressSampleMs = nowMs
            return null
        }

        val prev = lastProgressFraction ?: progress
        if (progress > prev + 0.005f) {
            progressAdvanceCount += 1
        }
        val confirmedPlaying = progressAdvanceCount >= 2 && nowMs - progressStartMs >= SHORT_MIN_PROGRESS_WATCH_MS

        // Loop: the short jumped back to its start after most of it had played
        if (confirmedPlaying &&
            maxProgressSeen >= SHORT_LOOP_HIGH_THRESHOLD &&
            progress <= SHORT_LOOP_LOW_THRESHOLD &&
            progress < prev
        ) {
            return EpisodeDetectionResult.EndDetected("Short looped (progress reset)")
        }

        // Playback rate from a long-lived anchor; re-anchor after a seek in either direction
        if (abs(progress - prev) > 0.25f) {
            rateAnchorMs = nowMs
            rateAnchorProgress = progress
            progressPerMs = 0f
        } else if (nowMs - rateAnchorMs >= 1_000L && progress > rateAnchorProgress) {
            progressPerMs = (progress - rateAnchorProgress) / (nowMs - rateAnchorMs).toFloat()
        }

        if (progress > maxProgressSeen) {
            maxProgressSeen = progress
        }
        lastProgressFraction = progress
        lastProgressSampleMs = nowMs

        if (!confirmedPlaying) return null

        val remainingMs: Long? = when {
            durationSec != null && durationSec > 0 -> ((1f - progress) * durationSec * 1000f).toLong()
            progressPerMs > 0f -> ((1f - progress) / progressPerMs).toLong()
            else -> null
        }
        val nearEnd = (remainingMs != null && remainingMs <= SHORT_NEAR_END_REMAINING_MS) ||
            (remainingMs == null && progress >= SHORT_NEAR_END_FRACTION) ||
            progress >= 0.985f
        if (nearEnd) {
            val pct = (progress * 100f).roundToInt().coerceIn(0, 100)
            return EpisodeDetectionResult.EndDetected("Short almost over ($pct%)")
        }
        return null
    }

    private fun effectiveMinWatchBeforeVisualMs(
        isShortForm: Boolean,
        sensitivity: com.chero.autoswipe.data.EpisodeSensitivity
    ): Long {
        if (!isShortForm) return sensitivity.minWatchBeforeVisualMs
        return when (sensitivity) {
            com.chero.autoswipe.data.EpisodeSensitivity.FAST -> 4_000L
            com.chero.autoswipe.data.EpisodeSensitivity.BALANCED -> 5_000L
            com.chero.autoswipe.data.EpisodeSensitivity.SAFE -> 7_000L
        }
    }

    private fun accumulatePlayback(nowMs: Long, fallbackPrevMs: Long = -1L) {
        if (lastPlaybackAccumMs < 0L) {
            if (fallbackPrevMs >= 0L && nowMs > fallbackPrevMs) {
                activePlaybackAccumMs += (nowMs - fallbackPrevMs).coerceIn(0L, 6_000L)
            }
            lastPlaybackAccumMs = nowMs
        } else if (nowMs > lastPlaybackAccumMs) {
            activePlaybackAccumMs += (nowMs - lastPlaybackAccumMs).coerceIn(0L, 6_000L)
            lastPlaybackAccumMs = nowMs
        }
    }

    private fun evaluateVisualFrame(
        frame: VideoFrameFingerprint,
        isAudioActive: Boolean?,
        isShortForm: Boolean,
        settings: CheroSettings
    ): EpisodeDetectionResult {
        val sensitivity = settings.episodeSensitivity
        val minWatchMs = effectiveMinWatchBeforeVisualMs(isShortForm, sensitivity)
        val prev = lastFrame
        lastFrame = frame

        if (prev == null) {
            if (isAudioActive == true) {
                accumulatePlayback(frame.timestampMs)
            }
            return EpisodeDetectionResult.Watching
        }

        val stdDev = VideoFrameFingerprint.contrastStdDev(frame)
        val prevStdDev = VideoFrameFingerprint.contrastStdDev(prev)
        val minContrast = if (isShortForm) SHORT_MIN_CONTRAST_STDDEV else VideoFrameFingerprint.MIN_CONTRAST_STDDEV
        val motionThreshold = if (isShortForm) SHORT_MOTION_DELTA_THRESHOLD else MOTION_DELTA_THRESHOLD
        val frozenThreshold = if (isShortForm) SHORT_FROZEN_DELTA_THRESHOLD else FROZEN_DELTA_THRESHOLD

        val hasDetail = stdDev >= minContrast
        val prevHasDetail = prevStdDev >= minContrast
        val delta = VideoFrameFingerprint.meanAbsDiff(prev, frame)
        val isMoving = hasDetail && delta >= motionThreshold
        val isFrozen = hasDetail && prevHasDetail && delta < frozenThreshold

        if (isMoving) {
            sawVisualMotion = true
        }
        if (isMoving || isAudioActive == true) {
            accumulatePlayback(frame.timestampMs, fallbackPrevMs = prev.timestampMs)
        }

        // Blank/black frames (e.g. FLAG_SECURE DRM drama surfaces or fade-to-black) must never
        // trigger visual freeze or loop detection; audio-stop detection above handles FLAG_SECURE safely.
        if (!hasDetail) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            lastOpeningMatchMs = -1L
            if (isShortForm) {
                lastVisualDebugSummary = "VisualShort low-detail std=%.3f delta=%.3f accum=%dms open=%d".format(
                    stdDev, delta, activePlaybackAccumMs, openingFrames.size
                )
            }
            return EpisodeDetectionResult.Watching
        }

        // Capture opening-frame fingerprints early in the episode/short once video is actively playing
        val maxOpeningFrames = if (isShortForm) SHORT_MAX_OPENING_FRAMES else MAX_OPENING_FRAMES
        val captureStartMs = if (isShortForm) SHORT_OPENING_CAPTURE_START_MS else OPENING_CAPTURE_START_MS
        val captureEndMs = if (isShortForm) SHORT_OPENING_CAPTURE_END_MS else OPENING_CAPTURE_END_MS
        val captureSpacingMs = if (isShortForm) SHORT_OPENING_CAPTURE_MIN_SPACING_MS else OPENING_CAPTURE_MIN_SPACING_MS

        val elapsedSinceStartMs = frame.timestampMs - episodeStartMs
        var capturedThisFrame = false
        // For short-form clips, also include the baseline opening frame (t ~ 0s) as soon as motion is confirmed
        if (isShortForm && openingFrames.isEmpty() && isMoving && prevHasDetail &&
            (prev.timestampMs - episodeStartMs) in 0L..captureEndMs
        ) {
            openingFrames.add(prev)
            lastOpeningCaptureMs = prev.timestampMs
        }
        if (openingFrames.size < maxOpeningFrames &&
            elapsedSinceStartMs in captureStartMs..captureEndMs &&
            isMoving &&
            (lastOpeningCaptureMs < 0L || frame.timestampMs - lastOpeningCaptureMs >= captureSpacingMs)
        ) {
            openingFrames.add(frame)
            lastOpeningCaptureMs = frame.timestampMs
            capturedThisFrame = true
        }

        val loopThreshold = if (isShortForm) {
            (sensitivity.loopSimilarityThreshold - SHORT_LOOP_SIMILARITY_RELAX).coerceAtLeast(0.86f)
        } else {
            sensitivity.loopSimilarityThreshold
        }

        // Track whether the video visually left its opening frames so static talking-head shots
        // never false-trigger as a loop before the video actually changes scenes.
        if (openingFrames.isNotEmpty() && isMoving && !departedFromOpening) {
            val firstAgeMs = frame.timestampMs - openingFrames[0].timestampMs
            if (!capturedThisFrame || (isShortForm && firstAgeMs >= 2_500L)) {
                var maxSimToOpening = 0f
                val limit = if (capturedThisFrame) (openingFrames.size - 1).coerceAtLeast(1) else openingFrames.size
                for (i in 0 until limit) {
                    val sim = VideoFrameFingerprint.similarity(frame, openingFrames[i])
                    if (sim > maxSimToOpening) maxSimToOpening = sim
                }
                if (maxSimToOpening < loopThreshold - SHORT_DEPARTURE_MARGIN) {
                    departedFromOpening = true
                }
            }
        }

        // Do not fire visual triggers until the video has actively played past the watch guard
        if (activePlaybackAccumMs < minWatchMs) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            lastOpeningMatchMs = -1L
            if (isShortForm) {
                lastVisualDebugSummary = "VisualShort warmup std=%.3f delta=%.3f accum=%d/%dms open=%d dep=%b".format(
                    stdDev, delta, activePlaybackAccumMs, minWatchMs, openingFrames.size, departedFromOpening
                )
            }
            return EpisodeDetectionResult.Watching
        }

        val contentLabel = if (isShortForm) "Short" else "Episode"

        // Check 1: Frozen-frame + silence detection (stopped episode/short)
        if (isFrozen) {
            if (frozenSinceMs < 0L) {
                frozenSinceMs = prev.timestampMs
            }
            if (isAudioActive == false) {
                if (silenceWhileFrozenSinceMs < 0L) {
                    silenceWhileFrozenSinceMs = prev.timestampMs
                }
                if (frame.timestampMs - silenceWhileFrozenSinceMs >= sensitivity.freezeConfirmMs) {
                    return EpisodeDetectionResult.EndDetected("$contentLabel stopped (frozen frame & silent)")
                }
            } else {
                silenceWhileFrozenSinceMs = -1L
                // Longer pure-freeze fallback ONLY if we previously confirmed real visual video motion
                if (sawVisualMotion && frame.timestampMs - frozenSinceMs >= sensitivity.freezeConfirmMs + PURE_FREEZE_EXTRA_MS) {
                    return EpisodeDetectionResult.EndDetected("$contentLabel stopped (frozen video)")
                }
            }
            // Frozen frames must never be misclassified as an active loop replay
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            lastOpeningMatchMs = -1L
            if (isShortForm) {
                lastVisualDebugSummary = "VisualShort frozen delta=%.3f audio=%s frozenMs=%d".format(
                    delta, isAudioActive, frame.timestampMs - frozenSinceMs
                )
            }
            return EpisodeDetectionResult.Watching
        } else {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
        }

        // Check 2: Opening-frame perceptual loop detection (2 moving frames matching intro in order)
        val canCheckLoop = openingFrames.size >= 2 &&
            isMoving &&
            hasDetail &&
            (!isShortForm || departedFromOpening)

        var debugBestIdx = -1
        var debugBestSim = 0f

        if (canCheckLoop) {
            var bestIdx = -1
            var bestSim = 0f
            for (i in openingFrames.indices) {
                // For short-form videos, only match an opening frame that is old enough to be a real loop
                if (isShortForm && frame.timestampMs - openingFrames[i].timestampMs < minWatchMs) {
                    continue
                }
                val sim = VideoFrameFingerprint.similarity(frame, openingFrames[i])
                if (sim > bestSim) {
                    bestSim = sim
                    bestIdx = i
                }
            }
            debugBestIdx = bestIdx
            debugBestSim = bestSim

            if (bestIdx >= 0 && bestSim >= loopThreshold) {
                val withinBridgeWindow = isShortForm &&
                    lastOpeningMatchMs >= 0L &&
                    (frame.timestampMs - lastOpeningMatchMs) <= SHORT_LOOP_BRIDGE_WINDOW_MS
                if (consecutiveOpeningMatches == 0 && !withinBridgeWindow) {
                    consecutiveOpeningMatches = 1
                    lastMatchedOpeningIndex = bestIdx
                    lastOpeningMatchMs = frame.timestampMs
                } else if (bestIdx >= lastMatchedOpeningIndex) {
                    consecutiveOpeningMatches += 1
                    lastMatchedOpeningIndex = bestIdx
                    lastOpeningMatchMs = frame.timestampMs
                    if (consecutiveOpeningMatches >= 2) {
                        if (isShortForm) {
                            lastVisualDebugSummary = "VisualShort LOOPED sim=%.3f idx=%d open=%d accum=%dms".format(
                                bestSim, bestIdx, openingFrames.size, activePlaybackAccumMs
                            )
                        }
                        return EpisodeDetectionResult.EndDetected("$contentLabel looped (opening frames repeated)")
                    }
                } else {
                    consecutiveOpeningMatches = 1
                    lastMatchedOpeningIndex = bestIdx
                    lastOpeningMatchMs = frame.timestampMs
                }
            } else {
                // For short-form clips, allow a single transient motion frame between match #1 and #2
                // within SHORT_LOOP_BRIDGE_WINDOW_MS before discarding the streak.
                val keepBridge = isShortForm &&
                    consecutiveOpeningMatches == 1 &&
                    lastOpeningMatchMs >= 0L &&
                    (frame.timestampMs - lastOpeningMatchMs) < SHORT_LOOP_BRIDGE_WINDOW_MS
                if (!keepBridge) {
                    consecutiveOpeningMatches = 0
                    lastMatchedOpeningIndex = -1
                    lastOpeningMatchMs = -1L
                }
            }
        }

        if (isShortForm) {
            lastVisualDebugSummary = "VisualShort std=%.3f delta=%.3f accum=%dms open=%d dep=%b best=%.3f@%d thr=%.2f streak=%d".format(
                stdDev, delta, activePlaybackAccumMs, openingFrames.size, departedFromOpening,
                debugBestSim, debugBestIdx, loopThreshold, consecutiveOpeningMatches
            )
        }

        return EpisodeDetectionResult.Watching
    }
}
