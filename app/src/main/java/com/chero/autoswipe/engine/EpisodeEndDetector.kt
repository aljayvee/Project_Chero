package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings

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
    val source: String = "Accessibility"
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

    // Layer 2: Lightweight visual + audio tracking
    private var activePlaybackAccumMs: Long = 0L
    private var activeAudioAccumMs: Long = 0L
    private var audioSilentSinceMs: Long = -1L
    private var sawVisualMotion: Boolean = false
    private var lastFrame: VideoFrameFingerprint? = null
    private var frozenSinceMs: Long = -1L
    private var silenceWhileFrozenSinceMs: Long = -1L
    private val openingFrames = ArrayList<VideoFrameFingerprint>(MAX_OPENING_FRAMES)
    private var lastOpeningCaptureMs: Long = -1L
    private var lastMatchedOpeningIndex: Int = -1
    private var consecutiveOpeningMatches: Int = 0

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
        activePlaybackAccumMs = 0L
        activeAudioAccumMs = 0L
        audioSilentSinceMs = -1L
        sawVisualMotion = false
        lastFrame = null
        frozenSinceMs = -1L
        silenceWhileFrozenSinceMs = -1L
        openingFrames.clear()
        lastOpeningCaptureMs = -1L
        lastMatchedOpeningIndex = -1
        consecutiveOpeningMatches = 0
    }

    /**
     * Visual frame sampling is only needed when Layer 1 has not observed an active SeekBar/clock
     * on the current episode.
     */
    fun needsVisualFrameSampling(settings: CheroSettings): Boolean {
        return settings.episodeVisualBackupEnabled && !sawProgressOnEpisode
    }

    fun onObservation(
        obs: EpisodeObservation,
        settings: CheroSettings
    ): EpisodeDetectionResult {
        // Reset cleanly if the user manually scrolled to a different episode
        if (obs.userScrolledSinceLastScan) {
            reset()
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

        // Guard 2: Manual pause (visible pause indicator OR recent user tap followed by audio stop mid-episode)
        val recentUserTap = obs.lastUserTapMs > 0L && (obs.timestampMs - obs.lastUserTapMs) in 0L..MANUAL_PAUSE_TAP_WINDOW_MS
        val progressNotAtEnd = (obs.playbackProgressFraction ?: maxProgressSeen) < 0.92f
        val manualPauseByTapAndSilence = recentUserTap && obs.isAudioActive == false && progressNotAtEnd
        if (obs.hasManualPauseIndicator || manualPauseByTapAndSilence) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            audioSilentSinceMs = -1L
            progressEndStallSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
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

        if (obs.episodeEndCue != null) {
            lastObservationMs = obs.timestampMs
            return EpisodeDetectionResult.EndDetected(
                reason = "Episode end cue: \"${obs.episodeEndCue}\"",
                tapTarget = null
            )
        }

        // Layer 1B: SeekBar RangeInfo or mm:ss / mm:ss playback clock tracking
        val progress = obs.playbackProgressFraction
        if (progress != null) {
            val progressResult = evaluateProgressSignal(obs.timestampMs, progress)
            if (progressResult != null) {
                lastObservationMs = obs.timestampMs
                return progressResult
            }
        }

        // Layer 2: Lightweight Audio + Visual Backup (only when Layer 1 has no SeekBar on this episode)
        if (settings.episodeVisualBackupEnabled && !sawProgressOnEpisode) {
            val deltaMs = (obs.timestampMs - lastObservationMs).coerceIn(0L, 4_000L)
            if (obs.isAudioActive == true) {
                audioSilentSinceMs = -1L
                if (deltaMs > 0L) {
                    activeAudioAccumMs += deltaMs
                    if (obs.frameFingerprint == null) {
                        activePlaybackAccumMs += deltaMs
                    }
                }
            } else if (obs.isAudioActive == false) {
                if (activeAudioAccumMs >= settings.episodeSensitivity.minWatchBeforeVisualMs) {
                    if (audioSilentSinceMs < 0L) {
                        audioSilentSinceMs = obs.timestampMs
                    } else if (obs.timestampMs - audioSilentSinceMs >= settings.episodeSensitivity.freezeConfirmMs) {
                        // Works even on FLAG_SECURE drama windows where screenshots are blank black
                        lastObservationMs = obs.timestampMs
                        return EpisodeDetectionResult.EndDetected("Episode stopped (playback audio ended)")
                    }
                }
            }

            if (obs.frameFingerprint != null) {
                val visualResult = evaluateVisualFrame(
                    frame = obs.frameFingerprint,
                    isAudioActive = obs.isAudioActive,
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

    private fun evaluateVisualFrame(
        frame: VideoFrameFingerprint,
        isAudioActive: Boolean?,
        settings: CheroSettings
    ): EpisodeDetectionResult {
        val sensitivity = settings.episodeSensitivity
        val prev = lastFrame
        lastFrame = frame

        if (prev == null) {
            return EpisodeDetectionResult.Watching
        }

        val frameGapMs = (frame.timestampMs - prev.timestampMs).coerceIn(0L, 6_000L)
        val hasDetail = VideoFrameFingerprint.hasUsefulDetail(frame)
        val prevHasDetail = VideoFrameFingerprint.hasUsefulDetail(prev)
        val delta = VideoFrameFingerprint.meanAbsDiff(prev, frame)
        val isMoving = hasDetail && delta >= MOTION_DELTA_THRESHOLD
        val isFrozen = hasDetail && prevHasDetail && delta < FROZEN_DELTA_THRESHOLD

        if (isMoving) {
            sawVisualMotion = true
        }
        if (isMoving || isAudioActive == true) {
            activePlaybackAccumMs += frameGapMs
        }

        // Blank/black frames (e.g. FLAG_SECURE DRM drama surfaces or fade-to-black) must never
        // trigger visual freeze or loop detection; audio-stop detection above handles FLAG_SECURE safely.
        if (!hasDetail) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            return EpisodeDetectionResult.Watching
        }

        // Capture opening-frame fingerprints early in the episode once video is actively playing
        val elapsedSinceStartMs = frame.timestampMs - episodeStartMs
        if (openingFrames.size < MAX_OPENING_FRAMES &&
            elapsedSinceStartMs in OPENING_CAPTURE_START_MS..OPENING_CAPTURE_END_MS &&
            isMoving &&
            (lastOpeningCaptureMs < 0L || frame.timestampMs - lastOpeningCaptureMs >= OPENING_CAPTURE_MIN_SPACING_MS)
        ) {
            openingFrames.add(frame)
            lastOpeningCaptureMs = frame.timestampMs
        }

        // Do not fire visual triggers until the episode has actively played past the watch guard
        if (activePlaybackAccumMs < sensitivity.minWatchBeforeVisualMs) {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            return EpisodeDetectionResult.Watching
        }

        // Check 1: Frozen-frame + silence detection (stopped episode)
        if (isFrozen) {
            if (frozenSinceMs < 0L) {
                frozenSinceMs = prev.timestampMs
            }
            if (isAudioActive == false) {
                if (silenceWhileFrozenSinceMs < 0L) {
                    silenceWhileFrozenSinceMs = prev.timestampMs
                }
                if (frame.timestampMs - silenceWhileFrozenSinceMs >= sensitivity.freezeConfirmMs) {
                    return EpisodeDetectionResult.EndDetected("Episode stopped (frozen frame & silent)")
                }
            } else {
                silenceWhileFrozenSinceMs = -1L
                // Longer pure-freeze fallback ONLY if we previously confirmed real visual video motion
                if (sawVisualMotion && frame.timestampMs - frozenSinceMs >= sensitivity.freezeConfirmMs + PURE_FREEZE_EXTRA_MS) {
                    return EpisodeDetectionResult.EndDetected("Episode stopped (frozen video)")
                }
            }
            // Frozen frames must never be misclassified as an active loop replay
            consecutiveOpeningMatches = 0
            lastMatchedOpeningIndex = -1
            return EpisodeDetectionResult.Watching
        } else {
            frozenSinceMs = -1L
            silenceWhileFrozenSinceMs = -1L
        }

        // Check 2: Opening-frame perceptual loop detection (2 consecutive moving frames matching intro in order)
        if (openingFrames.size >= 2 && isMoving && VideoFrameFingerprint.hasUsefulDetail(frame)) {
            var bestIdx = -1
            var bestSim = 0f
            for (i in openingFrames.indices) {
                val sim = VideoFrameFingerprint.similarity(frame, openingFrames[i])
                if (sim > bestSim) {
                    bestSim = sim
                    bestIdx = i
                }
            }

            if (bestIdx >= 0 && bestSim >= sensitivity.loopSimilarityThreshold) {
                if (consecutiveOpeningMatches == 0) {
                    consecutiveOpeningMatches = 1
                    lastMatchedOpeningIndex = bestIdx
                } else if (bestIdx >= lastMatchedOpeningIndex) {
                    consecutiveOpeningMatches += 1
                    lastMatchedOpeningIndex = bestIdx
                    if (consecutiveOpeningMatches >= 2) {
                        return EpisodeDetectionResult.EndDetected("Episode looped (opening frames repeated)")
                    }
                } else {
                    consecutiveOpeningMatches = 1
                    lastMatchedOpeningIndex = bestIdx
                }
            } else {
                consecutiveOpeningMatches = 0
                lastMatchedOpeningIndex = -1
            }
        }

        return EpisodeDetectionResult.Watching
    }
}
