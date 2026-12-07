package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoScrollDetectionTest {

    private val dramaPkg = "com.storymatrix.drama"

    private val settings = CheroSettings(
        detectionMode = DetectionMode.ADS_AND_EPISODES,
        targetPackages = setOf(dramaPkg),
        episodeVisualBackupEnabled = false,
        ocrFallbackEnabled = false
    )

    private fun obs(
        t: Long,
        texts: List<String>,
        scrolled: Boolean = false,
        lastUserTapMs: Long = 0L
    ) = ScreenObservation(
        timestampMs = t,
        packageName = dramaPkg,
        texts = texts,
        source = "Accessibility",
        activeAppLabel = "DramaBox",
        userScrolledSinceLastScan = scrolled,
        lastUserTapMs = lastUserTapMs
    )

    /** Ends episode [ep] with a "Replay" cue at time [t] and returns the settling decision. */
    private fun endEpisode(sm: AdCountdownStateMachine, t: Long, ep: Int): EngineDecision {
        val d = sm.onObservation(obs(t, listOf("Love in Time", "EP $ep", "Replay")), settings)
        assertEquals(EnginePhase.SETTLING, d.phase)
        return d
    }

    @Test
    fun `app that auto-scrolls is left alone - episode number change cancels the swipe`() {
        val sm = AdCountdownStateMachine()
        val settling = endEpisode(sm, 10_000L, 12)
        assertTrue(settling.statusDetail.startsWith("Waiting for app auto-scroll"))

        // App moved to EP 13 on its own 1.2 s later (no scroll event reported)
        val moved = sm.onObservation(obs(11_200L, listOf("Love in Time", "EP 13")), settings)
        assertEquals(EnginePhase.WATCHING, moved.phase)
        assertEquals(EngineAction.NONE, moved.action)
        assertTrue(moved.logMessage!!.contains("auto-scrolled"))

        // Nothing fires later either
        val later = sm.onObservation(obs(16_000L, listOf("Love in Time", "EP 13")), settings)
        assertEquals(EngineAction.NONE, later.action)
    }

    @Test
    fun `app scroll event during the wait counts as auto-scroll`() {
        val sm = AdCountdownStateMachine()
        endEpisode(sm, 10_000L, 3)
        val moved = sm.onObservation(obs(11_000L, listOf("Love in Time", "EP 3"), scrolled = true), settings)
        assertEquals(EnginePhase.WATCHING, moved.phase)
        assertEquals(EngineAction.NONE, moved.action)
    }

    @Test
    fun `app that does not auto-scroll gets the fallback swipe after the wait`() {
        val sm = AdCountdownStateMachine()
        endEpisode(sm, 10_000L, 5)

        // Still on EP 5 halfway through the 4 s watch window: keep waiting
        val waiting = sm.onObservation(obs(12_000L, listOf("Love in Time", "EP 5", "Replay")), settings)
        assertEquals(EnginePhase.SETTLING, waiting.phase)
        assertEquals(EngineAction.NONE, waiting.action)

        val swiped = sm.onObservation(obs(14_100L, listOf("Love in Time", "EP 5", "Replay")), settings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
        assertEquals(SkipTriggerType.EPISODE_END, swiped.triggerType)
        assertTrue(swiped.swipeReason!!.contains("did not auto-scroll"))
    }

    @Test
    fun `hybrid learning - waits longer for auto apps and stops waiting for manual ones`() {
        val learner = AutoScrollLearner()
        val base = 1_500L
        assertEquals(AutoScrollLearner.UNKNOWN_WATCH_MS, learner.watchWindowMs(dramaPkg, base))

        learner.record(dramaPkg, true)
        learner.record(dramaPkg, true)
        assertEquals(AutoScrollLearner.Tendency.USUALLY_AUTO, learner.tendency(dramaPkg))
        assertEquals(AutoScrollLearner.USUALLY_AUTO_WATCH_MS, learner.watchWindowMs(dramaPkg, base))

        // A series in the same app that does not auto-scroll: mixed, still waits a bit
        learner.record(dramaPkg, false)
        assertEquals(AutoScrollLearner.Tendency.MIXED, learner.tendency(dramaPkg))
        assertEquals(AutoScrollLearner.UNKNOWN_WATCH_MS, learner.watchWindowMs(dramaPkg, base))

        learner.record(dramaPkg, false)
        learner.record(dramaPkg, false)
        assertEquals(AutoScrollLearner.Tendency.NEVER_AUTO, learner.tendency(dramaPkg))
        assertEquals(base, learner.watchWindowMs(dramaPkg, base))
    }

    @Test
    fun `state machine shortens the wait once an app is learned to need swipes`() {
        val sm = AdCountdownStateMachine()
        var t = 10_000L
        // Three episodes in a row where the app never auto-scrolls
        repeat(3) { i ->
            endEpisode(sm, t, 20 + i)
            val swiped = sm.onObservation(obs(t + 4_100L, listOf("Love in Time", "EP ${20 + i}")), settings)
            assertEquals(EngineAction.SWIPE_UP, swiped.action)
            t += 4_100L + settings.swipeCooldownMs + 1_000L
            // Leave cooldown on the new episode
            sm.onObservation(obs(t, listOf("Love in Time", "EP ${21 + i}")), settings)
            t += 1_000L
        }
        // Fourth episode: only the normal 1.5 s settle (Balanced)
        endEpisode(sm, t, 23)
        val swiped = sm.onObservation(obs(t + 1_600L, listOf("Love in Time", "EP 23")), settings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
    }

    @Test
    fun `app autoplay countdown is waited out, never treated as an ad`() {
        val sm = AdCountdownStateMachine()
        val first = sm.onObservation(obs(10_000L, listOf("Love in Time", "EP 7", "Next episode in 3s")), settings)
        assertEquals(EnginePhase.SETTLING, first.phase)
        assertTrue(first.statusDetail.startsWith("App autoplays next"))

        // Countdown ticking: no ad countdown, no swipe
        val ticking = sm.onObservation(obs(11_000L, listOf("Love in Time", "EP 7", "Next episode in 2s")), settings)
        assertEquals(EngineAction.NONE, ticking.action)
        assertEquals(EnginePhase.SETTLING, ticking.phase)

        // App plays EP 8 by itself
        val moved = sm.onObservation(obs(13_000L, listOf("Love in Time", "EP 8")), settings)
        assertEquals(EnginePhase.WATCHING, moved.phase)
        assertEquals(EngineAction.NONE, moved.action)
    }

    @Test
    fun `stuck autoplay countdown still gets a fallback swipe`() {
        val sm = AdCountdownStateMachine()
        sm.onObservation(obs(10_000L, listOf("Love in Time", "EP 7", "Up next in 2")), settings)
        val waiting = sm.onObservation(obs(13_000L, listOf("Love in Time", "EP 7")), settings)
        assertEquals(EngineAction.NONE, waiting.action)
        val swiped = sm.onObservation(obs(14_600L, listOf("Love in Time", "EP 7")), settings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
    }

    @Test
    fun `Ads only mode no longer swipes on an app autoplay countdown`() {
        val sm = AdCountdownStateMachine()
        val adsOnly = settings.copy(detectionMode = DetectionMode.SMART_AD_COUNTDOWN)
        val d1 = sm.onObservation(obs(10_000L, listOf("EP 7", "Next episode in 3s")), adsOnly)
        val d2 = sm.onObservation(obs(11_000L, listOf("EP 7", "Next episode in 2s")), adsOnly)
        val d3 = sm.onObservation(obs(14_000L, listOf("EP 8")), adsOnly)
        listOf(d1, d2, d3).forEach {
            assertEquals(EngineAction.NONE, it.action)
            assertEquals(EnginePhase.WATCHING, it.phase)
        }
    }

    @Test
    fun `parser reads episode numbers and autoplay cues, but keeps reward timers as ads`() {
        assertEquals(12, CountdownParser.extractEpisodeNumber("EP 12"))
        assertEquals(12, CountdownParser.extractEpisodeNumber("Episode 12 | 80"))
        assertEquals(5, CountdownParser.extractEpisodeNumber("EP.5"))
        assertEquals(31, CountdownParser.extractEpisodeNumber("第31集"))
        assertNull(CountdownParser.extractEpisodeNumber("Keep 2 hearts"))

        val autoPlay = CountdownParser.parse(listOf("Next episode in 3s"), emptyList(), emptyList())
        assertEquals(3, autoPlay.autoPlayNextSeconds)
        assertNull(autoPlay.countdownSeconds)
        assertTrue(!autoPlay.hasAdIndicator)

        val labelPlusBadge = CountdownParser.parse(listOf("Up next", "4s"), emptyList(), emptyList())
        assertEquals(4, labelPlusBadge.autoPlayNextSeconds)
        assertNull(labelPlusBadge.countdownSeconds)

        val reward = CountdownParser.parse(
            listOf("Watch ad - next episode in 5s"),
            CheroSettings.DEFAULT_AD_KEYWORDS,
            emptyList()
        )
        assertNull(reward.autoPlayNextSeconds)
        assertEquals(5, reward.countdownSeconds)
    }
}
