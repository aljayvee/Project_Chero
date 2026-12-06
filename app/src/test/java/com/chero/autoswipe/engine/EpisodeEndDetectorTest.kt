package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EpisodeSensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeEndDetectorTest {

    private val baseSettings = CheroSettings(
        detectionMode = DetectionMode.ADS_AND_EPISODES,
        episodeSensitivity = EpisodeSensitivity.BALANCED,
        episodeVisualBackupEnabled = true,
        tapNextEpisodeButtons = true
    )

    private fun texturedFrame(seed: Int, timestampMs: Long): VideoFrameFingerprint {
        val w = VideoFrameFingerprint.DEFAULT_WIDTH
        val h = VideoFrameFingerprint.DEFAULT_HEIGHT
        val bytes = ByteArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            // High-contrast distinct spatial patterns per seed
            val raw = when (seed % 4) {
                0 -> if ((x + seed) % 6 < 3) 220 else 25
                1 -> if ((y + seed) % 6 < 3) 230 else 20
                2 -> if (((x + y + seed) % 8) < 4) 210 else 30
                else -> (((x * 19 + y * 29 + seed * 47) % 220) + 15)
            }
            raw.toByte()
        }
        return VideoFrameFingerprint(w, h, bytes, timestampMs)
    }

    @Test
    fun `layer 1A taps clickable Next Episode button and swipes on Replay cue`() {
        val detector = EpisodeEndDetector()
        val nextBtn = ScreenNodeInfo(
            text = "Next Episode",
            isClickable = true,
            centerX = 540,
            centerY = 1600,
            width = 280,
            height = 96
        )

        val tapResult = detector.onObservation(
            EpisodeObservation(
                timestampMs = 10_000L,
                contentFingerprint = "ep1",
                clickableNextEpisodeTarget = nextBtn,
                episodeEndCue = "Next Episode"
            ),
            baseSettings
        )
        assertTrue(tapResult is EpisodeDetectionResult.EndDetected)
        assertEquals(nextBtn, (tapResult as EpisodeDetectionResult.EndDetected).tapTarget)

        val detector2 = EpisodeEndDetector()
        val swipeResult = detector2.onObservation(
            EpisodeObservation(
                timestampMs = 10_000L,
                contentFingerprint = "ep2",
                episodeEndCue = "Replay"
            ),
            baseSettings
        )
        assertTrue(swipeResult is EpisodeDetectionResult.EndDetected)
        assertNull((swipeResult as EpisodeDetectionResult.EndDetected).tapTarget)
    }

    @Test
    fun `layer 1B detects SeekBar loop drop-back from near end to start`() {
        val detector = EpisodeEndDetector()

        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(EpisodeObservation(1_000L, "ep1", playbackProgressFraction = 0.10f), baseSettings)
        )
        assertFalse(detector.needsVisualFrameSampling(baseSettings))
        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(EpisodeObservation(4_000L, "ep1", playbackProgressFraction = 0.45f), baseSettings)
        )
        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(EpisodeObservation(8_000L, "ep1", playbackProgressFraction = 0.90f), baseSettings)
        )

        val looped = detector.onObservation(
            EpisodeObservation(9_000L, "ep1", playbackProgressFraction = 0.04f),
            baseSettings
        )
        assertTrue("Expected loop EndDetected, got $looped", looped is EpisodeDetectionResult.EndDetected)
    }

    @Test
    fun `layer 1B detects SeekBar completion stall at 100 percent`() {
        val detector = EpisodeEndDetector()

        detector.onObservation(EpisodeObservation(1_000L, "ep1", playbackProgressFraction = 0.15f), baseSettings)
        detector.onObservation(EpisodeObservation(4_000L, "ep1", playbackProgressFraction = 0.60f), baseSettings)
        detector.onObservation(EpisodeObservation(7_500L, "ep1", playbackProgressFraction = 0.98f), baseSettings)

        // Not stalled long enough yet
        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(EpisodeObservation(8_200L, "ep1", playbackProgressFraction = 0.99f), baseSettings)
        )
        // Sustained >= 1200ms at >= 97%
        val ended = detector.onObservation(EpisodeObservation(9_000L, "ep1", playbackProgressFraction = 1.0f), baseSettings)
        assertTrue("Expected stall EndDetected, got $ended", ended is EpisodeDetectionResult.EndDetected)
    }

    @Test
    fun `layer 2 detects frozen video plus silence after balanced watch guard`() {
        val detector = EpisodeEndDetector()
        assertTrue(detector.needsVisualFrameSampling(baseSettings))

        // Simulate 16s of moving frames with active audio (every 2s)
        var t = 0L
        var seed = 10
        while (t <= 16_000L) {
            val res = detector.onObservation(
                EpisodeObservation(
                    timestampMs = t,
                    contentFingerprint = "ep_hidden",
                    isAudioActive = true,
                    frameFingerprint = texturedFrame(seed++, t),
                    source = "VisualFrame"
                ),
                baseSettings
            )
            assertEquals(EpisodeDetectionResult.Watching, res)
            t += 2_000L
        }

        // Now episode stops on final frame (seed 99) and audio becomes inactive
        val finalFrame1 = texturedFrame(99, 18_000L)
        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(
                EpisodeObservation(18_000L, "ep_hidden", isAudioActive = false, frameFingerprint = finalFrame1, source = "VisualFrame"),
                baseSettings
            )
        )
        // 2s frozen (below 3s Balanced threshold -> must still watch, protects against brief buffering)
        val finalFrame2 = texturedFrame(99, 20_000L)
        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(
                EpisodeObservation(20_000L, "ep_hidden", isAudioActive = false, frameFingerprint = finalFrame2, source = "VisualFrame"),
                baseSettings
            )
        )
        // 3.5s frozen + silent -> EndDetected!
        val finalFrame3 = texturedFrame(99, 21_500L)
        val ended = detector.onObservation(
            EpisodeObservation(21_500L, "ep_hidden", isAudioActive = false, frameFingerprint = finalFrame3, source = "VisualFrame"),
            baseSettings
        )
        assertTrue("Expected frozen+silent EndDetected, got $ended", ended is EpisodeDetectionResult.EndDetected)
    }

    @Test
    fun `layer 2 detects silent visual loop via 2 consecutive moving opening frames`() {
        val detector = EpisodeEndDetector()

        // First baseline frame at 0s
        detector.onObservation(
            EpisodeObservation(0L, "ep_loop", isAudioActive = true, frameFingerprint = texturedFrame(1, 0L), source = "VisualFrame"),
            baseSettings
        )

        // Opening frames captured at 2s, 4s, 6s, 8s (distinct high-contrast patterns: seeds 10, 11, 12, 13)
        val openingSeeds = listOf(10, 11, 12, 13)
        var t = 2_000L
        for (s in openingSeeds) {
            assertEquals(
                EpisodeDetectionResult.Watching,
                detector.onObservation(
                    EpisodeObservation(t, "ep_loop", isAudioActive = true, frameFingerprint = texturedFrame(s, t), source = "VisualFrame"),
                    baseSettings
                )
            )
            t += 2_000L
        }

        // Middle of episode (10s..18s) with distinct scenes (seeds 20..24)
        var midSeed = 20
        while (t <= 18_000L) {
            assertEquals(
                EpisodeDetectionResult.Watching,
                detector.onObservation(
                    EpisodeObservation(t, "ep_loop", isAudioActive = true, frameFingerprint = texturedFrame(midSeed++, t), source = "VisualFrame"),
                    baseSettings
                )
            )
            t += 2_000L
        }

        // Episode loops back: first matching opening frame (seed 10) -> still watching (needs 2 consecutive)
        assertEquals(
            EpisodeDetectionResult.Watching,
            detector.onObservation(
                EpisodeObservation(20_000L, "ep_loop", isAudioActive = true, frameFingerprint = texturedFrame(10, 20_000L), source = "VisualFrame"),
                baseSettings
            )
        )

        // Second consecutive moving opening frame (seed 11) -> EndDetected!
        val looped = detector.onObservation(
            EpisodeObservation(22_000L, "ep_loop", isAudioActive = true, frameFingerprint = texturedFrame(11, 22_000L), source = "VisualFrame"),
            baseSettings
        )
        assertTrue("Expected visual loop EndDetected, got $looped", looped is EpisodeDetectionResult.EndDetected)
    }

    @Test
    fun `holds on paywall and manual pause without advancing`() {
        val detector = EpisodeEndDetector()
        val nextBtn = ScreenNodeInfo(text = "Next Episode", isClickable = true, centerX = 500, centerY = 1500, width = 260, height = 90)

        // Paywall overrides Next Episode button
        val paywallHold = detector.onObservation(
            EpisodeObservation(
                timestampMs = 10_000L,
                contentFingerprint = "ep_locked",
                clickableNextEpisodeTarget = nextBtn,
                paywallReason = "unlock with coins"
            ),
            baseSettings
        )
        assertTrue(paywallHold is EpisodeDetectionResult.Hold)

        // Manual pause via recent tap + audio silence mid-episode holds
        val manualPauseHold = detector.onObservation(
            EpisodeObservation(
                timestampMs = 15_000L,
                contentFingerprint = "ep_normal",
                playbackProgressFraction = 0.40f,
                isAudioActive = false,
                lastUserTapMs = 14_000L
            ),
            baseSettings
        )
        assertTrue(manualPauseHold is EpisodeDetectionResult.Hold)
    }

    @Test
    fun `respects Fast vs Safe sensitivity presets`() {
        val fastSettings = baseSettings.copy(episodeSensitivity = EpisodeSensitivity.FAST)
        val safeSettings = baseSettings.copy(episodeSensitivity = EpisodeSensitivity.SAFE)

        assertTrue(fastSettings.episodeSensitivity.minWatchBeforeVisualMs < baseSettings.episodeSensitivity.minWatchBeforeVisualMs)
        assertTrue(baseSettings.episodeSensitivity.minWatchBeforeVisualMs < safeSettings.episodeSensitivity.minWatchBeforeVisualMs)
        assertTrue(fastSettings.episodeSensitivity.freezeConfirmMs < safeSettings.episodeSensitivity.freezeConfirmMs)
        assertTrue(fastSettings.episodeSensitivity.episodeSettleDelayMs < safeSettings.episodeSensitivity.episodeSettleDelayMs)
    }
}
