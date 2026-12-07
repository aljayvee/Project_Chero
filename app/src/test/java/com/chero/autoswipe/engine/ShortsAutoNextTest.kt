package com.chero.autoswipe.engine

import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.AppContentCategory
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import com.chero.autoswipe.data.TargetAppCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsAutoNextTest {

    private val youtubePkg = "com.google.android.youtube"
    private val facebookPkg = "com.facebook.katana"
    private val tiktokPkg = "com.ss.android.ugc.trill"

    private val settings = CheroSettings(
        targetPackages = setOf(youtubePkg, facebookPkg, tiktokPkg),
        episodeVisualBackupEnabled = false,
        ocrFallbackEnabled = false
    )

    private val shortsContainer = ScreenNodeInfo(
        text = "",
        viewId = "com.google.android.youtube:id/reel_watch_fragment",
        width = 1080,
        height = 2200
    )

    private fun shortsObs(
        timestampMs: Long,
        progress: Float?,
        pkg: String = youtubePkg,
        container: ScreenNodeInfo? = shortsContainer,
        texts: List<String> = listOf("Cat learns to open doors", "@catchannel", "12K")
    ): ScreenObservation {
        val nodes = buildList {
            if (container != null) add(container)
            if (progress != null) {
                add(
                    ScreenNodeInfo(
                        text = "",
                        viewId = "$pkg:id/time_bar",
                        centerX = 540,
                        centerY = 2300,
                        width = 1080,
                        height = 6,
                        progressFraction = progress
                    )
                )
            }
        }
        return ScreenObservation(
            timestampMs = timestampMs,
            packageName = pkg,
            texts = texts,
            source = "Accessibility",
            nodes = nodes,
            activeAppLabel = if (pkg == youtubePkg) "YouTube" else "Facebook",
            configuredAppProfile = TargetAppCatalog.resolveConfiguredProfile(pkg, settings)
        )
    }

    /** A 20-second short sampled every heartbeat (650 ms), returning every decision. */
    private fun playShort(
        sm: AdCountdownStateMachine,
        mode: DetectionMode,
        pkg: String = youtubePkg,
        container: ScreenNodeInfo? = shortsContainer
    ): List<Pair<Float, EngineDecision>> {
        val modeSettings = settings.copy(detectionMode = mode)
        val out = ArrayList<Pair<Float, EngineDecision>>()
        var t = 1_000L
        var p = 0.02f
        while (p <= 1.0f) {
            out += p to sm.onObservation(shortsObs(t, p, pkg, container), modeSettings)
            if (out.last().second.action != EngineAction.NONE) break
            t += 650L
            p += 650f / 20_000f
        }
        return out
    }

    @Test
    fun `app categories split drama apps from YouTube and Facebook`() {
        assertEquals(AppContentCategory.SOCIAL_SHORTS, TargetAppCatalog.contentCategory(youtubePkg))
        assertEquals(AppContentCategory.SOCIAL_SHORTS, TargetAppCatalog.contentCategory(facebookPkg))
        assertEquals(AppContentCategory.SHORT_DRAMA, TargetAppCatalog.contentCategory(tiktokPkg))
        assertEquals(AppContentCategory.SHORT_DRAMA, TargetAppCatalog.contentCategory("com.storymatrix.drama"))
        assertEquals(AppContentCategory.LONG_FORM, TargetAppCatalog.contentCategory("com.iqiyi.i18n"))
    }

    @Test
    fun `quick toggle cycles ads only, episodes, episodes plus shorts`() {
        assertEquals(DetectionMode.ADS_AND_EPISODES, DetectionMode.SMART_AD_COUNTDOWN.nextAutoNextMode())
        assertEquals(DetectionMode.ADS_EPISODES_SHORTS, DetectionMode.ADS_AND_EPISODES.nextAutoNextMode())
        assertEquals(DetectionMode.SMART_AD_COUNTDOWN, DetectionMode.ADS_EPISODES_SHORTS.nextAutoNextMode())
        assertEquals(DetectionMode.ADS_AND_EPISODES, DetectionMode.FIXED_TIMER.nextAutoNextMode())
        assertTrue(DetectionMode.ADS_EPISODES_SHORTS.isAutoNext)
    }

    @Test
    fun `Ads + Ep never auto-swipes YouTube Shorts`() {
        val decisions = playShort(AdCountdownStateMachine(), DetectionMode.ADS_AND_EPISODES)
        assertTrue(decisions.none { it.second.action != EngineAction.NONE })
        assertTrue(decisions.none { it.second.phase == EnginePhase.SETTLING })
    }

    @Test
    fun `Ads + Ep + Shorts swipes a YouTube Short just before it ends`() {
        val decisions = playShort(AdCountdownStateMachine(), DetectionMode.ADS_EPISODES_SHORTS)
        val settle = decisions.first { it.second.phase == EnginePhase.SETTLING }
        assertTrue(settle.second.isEpisodeAction)
        assertEquals("Next short...", settle.second.statusDetail)

        val (progressAtSwipe, swipe) = decisions.last()
        assertEquals(EngineAction.SWIPE_UP, swipe.action)
        assertEquals(SkipTriggerType.EPISODE_END, swipe.triggerType)
        assertTrue("swiped too early at $progressAtSwipe", progressAtSwipe >= 0.9f)
        assertTrue("swiped after the loop at $progressAtSwipe", progressAtSwipe <= 1.0f)
    }

    @Test
    fun `Ads + Ep + Shorts swipes a Facebook Reel when it loops back to the start`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(detectionMode = DetectionMode.ADS_EPISODES_SHORTS)
        val reel = ScreenNodeInfo(
            text = "",
            viewId = "com.facebook.katana:id/reels_viewer_container",
            width = 1080,
            height = 2200
        )
        // Sparse samples (e.g. a busy phone): the near-end window is missed, the loop is not
        val samples = listOf(1_000L to 0.10f, 5_000L to 0.30f, 9_000L to 0.50f, 14_000L to 0.75f)
        for ((t, p) in samples) {
            val d = sm.onObservation(shortsObs(t, p, facebookPkg, reel), modeSettings)
            assertEquals(EngineAction.NONE, d.action)
            assertEquals(AppActionProfile.SWIPE_AND_TAP, d.effectiveAppProfile)
        }
        val looped = sm.onObservation(shortsObs(18_000L, 0.08f, facebookPkg, reel), modeSettings)
        assertEquals(EnginePhase.SETTLING, looped.phase)
        assertTrue(looped.logMessage!!.contains("Short looped"))

        val swiped = sm.onObservation(shortsObs(18_300L, 0.10f, facebookPkg, reel), modeSettings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
    }

    @Test
    fun `Ads + Ep + Shorts leaves regular YouTube videos on Tap Only`() {
        val decisions = playShort(
            AdCountdownStateMachine(),
            DetectionMode.ADS_EPISODES_SHORTS,
            container = null
        )
        assertTrue(decisions.none { it.second.action == EngineAction.SWIPE_UP })
        assertEquals(AppActionProfile.TAP_ONLY, decisions.last().second.effectiveAppProfile)
    }

    @Test
    fun `Shorts mode predicts a wakeup right before the short ends`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(detectionMode = DetectionMode.ADS_EPISODES_SHORTS)
        var last: EngineDecision? = null
        var t = 1_000L
        var p = 0.50f
        repeat(3) {
            last = sm.onObservation(shortsObs(t, p), modeSettings)
            t += 650L
            p += 650f / 20_000f
        }
        // 0.565 -> about 8.7 s left: too far ahead, the heartbeat covers it
        assertNull(last!!.nextWakeupDelayMs)
        repeat(7) {
            last = sm.onObservation(shortsObs(t, p), modeSettings)
            t += 650L
            p += 650f / 20_000f
        }
        // 0.7925 -> about 4.15 s left; wake up ~0.7 s before the end (inside the 0.9 s window)
        val wake = last!!.nextWakeupDelayMs
        assertNotNull(wake)
        assertTrue("wakeup $wake", wake!! in 3_000L..3_900L)
        assertEquals(EngineAction.NONE, last!!.action)
    }

    @Test
    fun `visual frames in Shorts keep the swipe profile from the last accessibility scan`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(detectionMode = DetectionMode.ADS_EPISODES_SHORTS)
        sm.onObservation(shortsObs(1_000L, 0.2f), modeSettings)
        val visual = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_300L,
                packageName = youtubePkg,
                texts = emptyList(),
                source = "VisualFrame",
                activeAppLabel = "YouTube",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(AppActionProfile.SWIPE_AND_TAP, visual.effectiveAppProfile)
    }

    @Test
    fun `progress descriptions from player accessibility labels are parsed`() {
        assertEquals(12f / 45f, CountdownParser.parseProgressDescription("0:12 of 0:45")!!, 0.001f)
        assertEquals(12f / 45f, CountdownParser.parseProgressDescription("Video progress 0:12 / 0:45")!!, 0.001f)
        assertEquals(0.27f, CountdownParser.parseProgressDescription("27%")!!, 0.001f)
        assertNull(CountdownParser.parseProgressDescription("Subscribe"))
        assertTrue(CountdownParser.isShortFeedViewId("com.google.android.youtube:id/reel_recycler"))
        assertTrue(CountdownParser.isPlaybackProgressViewId("com.google.android.youtube:id/reel_progress_bar"))
    }

    private fun texturedFrame(seed: Int, timestampMs: Long): VideoFrameFingerprint {
        val w = VideoFrameFingerprint.DEFAULT_WIDTH
        val h = VideoFrameFingerprint.DEFAULT_HEIGHT
        val bytes = ByteArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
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

    /** Exact node structure dumped from real com.facebook.katana Reels (Litho strips all view IDs). */
    private fun realFacebookReelNodes(commentsCount: Int = 23): Pair<List<String>, List<ScreenNodeInfo>> {
        val nodes = listOf(
            ScreenNodeInfo(text = "Reel", viewId = null, isClickable = false, centerX = 540, centerY = 1261, width = 1080, height = 2071),
            ScreenNodeInfo(text = "Tap to show video controls", viewId = null, isClickable = false, centerX = 540, centerY = 1261, width = 1080, height = 2071),
            ScreenNodeInfo(text = "View Himayin's reels", viewId = null, isClickable = true, centerX = 82, centerY = 2226, width = 99, height = 99),
            ScreenNodeInfo(text = "Himayin · Original audio", viewId = null, isClickable = true, centerX = 333, centerY = 2250, width = 401, height = 67),
            ScreenNodeInfo(text = "Like button. Double tap and hold to react.", viewId = null, isClickable = true, centerX = 1014, centerY = 1646, width = 132, height = 110),
            ScreenNodeInfo(text = "3.3K reactions", viewId = null, isClickable = true, centerX = 1014, centerY = 1725, width = 132, height = 65),
            ScreenNodeInfo(text = "$commentsCount comments", viewId = null, isClickable = true, centerX = 1014, centerY = 1842, width = 132, height = 168),
            ScreenNodeInfo(text = "Share, 331 shares", viewId = null, isClickable = true, centerX = 1014, centerY = 2010, width = 132, height = 168),
            ScreenNodeInfo(text = "Save, 612 saves", viewId = null, isClickable = true, centerX = 1014, centerY = 2178, width = 132, height = 168),
            ScreenNodeInfo(text = "More options", viewId = null, isClickable = true, centerX = 1014, centerY = 2279, width = 132, height = 35),
            ScreenNodeInfo(text = "Reels", viewId = null, isClickable = false, centerX = 126, centerY = 320, width = 152, height = 72),
            ScreenNodeInfo(text = "Home, tab 1 of 6", viewId = "com.facebook.katana:id/(name removed)", isClickable = true, centerX = 90, centerY = 163, width = 180, height = 121),
            ScreenNodeInfo(text = "Reels, tab 2 of 6", viewId = "com.facebook.katana:id/(name removed)", isClickable = true, centerX = 270, centerY = 163, width = 180, height = 121)
        )
        return nodes.map { it.text } to nodes
    }

    @Test
    fun `real Facebook Reels with obfuscated view IDs resolves AUTO to SWIPE_AND_TAP and enables fast visual sampling`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true
        )
        val (texts, nodes) = realFacebookReelNodes()
        val decision = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = facebookPkg,
                texts = texts,
                source = "Accessibility",
                nodes = nodes,
                activeAppLabel = "Facebook",
                isAudioActive = true,
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(AppActionProfile.SWIPE_AND_TAP, decision.effectiveAppProfile)
        assertTrue(decision.shouldRequestVisualFrame)
        assertTrue(decision.fastVisualFrameSampling)
        assertEquals("Watching Facebook Reels (auto-next on)", decision.statusDetail)
    }

    @Test
    fun `localized Facebook Reel without English labels is detected by portrait canvas and right action column`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true
        )
        val localizedNodes = listOf(
            ScreenNodeInfo(text = "Video", viewId = "com.facebook.katana:id/(name removed)", isClickable = false, centerX = 540, centerY = 1260, width = 1080, height = 2050),
            ScreenNodeInfo(text = "Me gusta", viewId = null, isClickable = true, centerX = 1014, centerY = 1640, width = 132, height = 110),
            ScreenNodeInfo(text = "42 comentarios", viewId = null, isClickable = true, centerX = 1014, centerY = 1830, width = 132, height = 160),
            ScreenNodeInfo(text = "Compartir", viewId = null, isClickable = true, centerX = 1014, centerY = 2010, width = 132, height = 160),
            ScreenNodeInfo(text = "Guardar", viewId = null, isClickable = true, centerX = 1014, centerY = 2180, width = 132, height = 160)
        )
        val decision = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = facebookPkg,
                texts = localizedNodes.map { it.text },
                source = "Accessibility",
                nodes = localizedNodes,
                activeAppLabel = "Facebook",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(AppActionProfile.SWIPE_AND_TAP, decision.effectiveAppProfile)
    }

    @Test
    fun `Facebook News Feed and Watch landscape video stay on TAP_ONLY`() {
        val smFeed = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true
        )
        val feedNodes = listOf(
            ScreenNodeInfo(text = "What's on your mind?", isClickable = true, centerX = 540, centerY = 300, width = 800, height = 100),
            ScreenNodeInfo(text = "Create story", isClickable = true, centerX = 200, centerY = 550, width = 300, height = 400),
            ScreenNodeInfo(text = "Reel", isClickable = false, centerX = 220, centerY = 1100, width = 380, height = 640),
            ScreenNodeInfo(text = "Reels", isClickable = false, centerX = 120, centerY = 740, width = 150, height = 60)
        )
        val feedDecision = smFeed.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = facebookPkg,
                texts = feedNodes.map { it.text },
                source = "Accessibility",
                nodes = feedNodes,
                activeAppLabel = "Facebook",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(AppActionProfile.TAP_ONLY, feedDecision.effectiveAppProfile)

        // Facebook Watch 16:9 landscape video (width > height)
        val smWatch = AdCountdownStateMachine()
        val watchNodes = listOf(
            ScreenNodeInfo(text = "Tap to show video controls", isClickable = false, centerX = 540, centerY = 500, width = 1080, height = 608),
            ScreenNodeInfo(text = "Like", isClickable = true, centerX = 180, centerY = 920, width = 200, height = 90),
            ScreenNodeInfo(text = "Comment", isClickable = true, centerX = 540, centerY = 920, width = 200, height = 90),
            ScreenNodeInfo(text = "Share", isClickable = true, centerX = 900, centerY = 920, width = 200, height = 90)
        )
        val watchDecision = smWatch.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = facebookPkg,
                texts = watchNodes.map { it.text },
                source = "Accessibility",
                nodes = watchNodes,
                activeAppLabel = "Facebook",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(AppActionProfile.TAP_ONLY, watchDecision.effectiveAppProfile)
    }

    @Test
    fun `10-second Facebook Reel without SeekBar auto-swipes on first visual loop despite live comment count change`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true
        )
        fun a11yAt(t: Long, comments: Int = 23): EngineDecision {
            val (texts, nodes) = realFacebookReelNodes(comments)
            return sm.onObservation(
                ScreenObservation(
                    timestampMs = t,
                    packageName = facebookPkg,
                    texts = texts,
                    source = "Accessibility",
                    nodes = nodes,
                    activeAppLabel = "Facebook",
                    isAudioActive = true,
                    configuredAppProfile = AppActionProfile.AUTO
                ),
                modeSettings
            )
        }
        fun visualAt(t: Long, seed: Int): EngineDecision {
            return sm.onObservation(
                ScreenObservation(
                    timestampMs = t,
                    packageName = facebookPkg,
                    texts = emptyList(),
                    source = "VisualFrame",
                    activeAppLabel = "Facebook",
                    isAudioActive = true,
                    frameFingerprint = texturedFrame(seed, t),
                    configuredAppProfile = AppActionProfile.AUTO
                ),
                modeSettings
            )
        }

        // Start of 10-second Reel (opening frames captured at 1.3s, 2.6s, 3.9s)
        assertEquals(EnginePhase.WATCHING, a11yAt(0L, comments = 23).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(0L, seed = 1).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(1_300L, seed = 10).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(2_600L, seed = 11).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(3_900L, seed = 12).phase)

        // Mid-Reel distinct scenes (5.2s..9.1s) + live comment count ticks from 23 -> 24
        assertEquals(EnginePhase.WATCHING, a11yAt(5_000L, comments = 24).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(5_200L, seed = 20).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(6_500L, seed = 21).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(7_800L, seed = 22).phase)
        assertEquals(EnginePhase.WATCHING, visualAt(9_100L, seed = 23).phase)

        // Reel loops at 10.0s: opening frames 10 and 11 repeat at 11.3s and 12.6s
        assertEquals(EnginePhase.WATCHING, visualAt(11_300L, seed = 10).phase)
        val loopDetected = visualAt(12_600L, seed = 11)
        assertEquals(EnginePhase.SETTLING, loopDetected.phase)
        assertEquals("Next short...", loopDetected.statusDetail)

        val swiped = a11yAt(12_900L, comments = 24)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
        assertEquals(SkipTriggerType.EPISODE_END, swiped.triggerType)
    }

    @Test
    fun `static talking-head Reel that never departs from opening frames does not false-trigger loop`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true
        )
        val (texts, nodes) = realFacebookReelNodes()
        sm.onObservation(
            ScreenObservation(
                timestampMs = 0L,
                packageName = facebookPkg,
                texts = texts,
                source = "Accessibility",
                nodes = nodes,
                activeAppLabel = "Facebook",
                isAudioActive = true,
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )

        // Alternating tiny movement between two nearly-identical talking-head frames (never departs below 0.86)
        val base = texturedFrame(10, 0L)
        fun slightVariant(t: Long, deltaVal: Int): VideoFrameFingerprint {
            val copy = base.luma.copyOf()
            for (i in copy.indices step 3) {
                val v = ((copy[i].toInt() and 0xFF) + deltaVal).coerceIn(0, 255)
                copy[i] = v.toByte()
            }
            return VideoFrameFingerprint(base.width, base.height, copy, t)
        }

        for (step in 0..10) {
            val t = step * 1_300L
            val frame = if (step % 2 == 0) slightVariant(t, 0) else slightVariant(t, 20)
            val d = sm.onObservation(
                ScreenObservation(
                    timestampMs = t,
                    packageName = facebookPkg,
                    texts = emptyList(),
                    source = "VisualFrame",
                    activeAppLabel = "Facebook",
                    isAudioActive = true,
                    frameFingerprint = frame,
                    configuredAppProfile = AppActionProfile.AUTO
                ),
                modeSettings
            )
            assertFalse("Static talking-head Reel must not false-trigger at ${t}ms", d.phase == EnginePhase.SETTLING)
            assertEquals(EngineAction.NONE, d.action)
        }
    }

    @Test
    fun `Reel Swipe up to see more accessibility hint never false-triggers ready cue and disables idle OCR`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true,
            ocrFallbackEnabled = true
        )
        val hintNodes = listOf(
            ScreenNodeInfo(text = "Reel. Swipe up to see more.", isClickable = false, centerX = 540, centerY = 1261, width = 1080, height = 2071),
            ScreenNodeInfo(text = "Tap to show video controls", isClickable = false, centerX = 540, centerY = 1261, width = 1080, height = 2071),
            ScreenNodeInfo(text = "Reels", isClickable = false, centerX = 126, centerY = 320, width = 152, height = 72)
        )
        val d = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = facebookPkg,
                texts = hintNodes.map { it.text },
                source = "Accessibility",
                nodes = hintNodes,
                activeAppLabel = "Facebook",
                isAudioActive = true,
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(AppActionProfile.SWIPE_AND_TAP, d.effectiveAppProfile)
        assertEquals(EnginePhase.WATCHING, d.phase)
        assertEquals(EngineAction.NONE, d.action)
        assertEquals(OcrCadence.NONE, d.ocrCadence)
        assertTrue(d.shouldRequestVisualFrame)
    }

    @Test
    fun `Facebook Reels mid-roll Ad never swipes away the Reel and resumes loop tracking after ad ends`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            episodeVisualBackupEnabled = true,
            autoSwipeNoCountdownAds = true,
            noCountdownSwipeDelayMs = 0L,
            muteVideoAds = true
        )
        val (reelTexts, reelNodes) = realFacebookReelNodes()

        // 1. User watches the start of the Reel (opening frames captured at 0s, 1.3s, 2.6s)
        sm.onObservation(
            ScreenObservation(0L, facebookPkg, reelTexts, "Accessibility", nodes = reelNodes, activeAppLabel = "Facebook", isAudioActive = true, configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        sm.onObservation(
            ScreenObservation(0L, facebookPkg, emptyList(), "VisualFrame", activeAppLabel = "Facebook", isAudioActive = true, frameFingerprint = texturedFrame(10, 0L), configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        sm.onObservation(
            ScreenObservation(1_300L, facebookPkg, emptyList(), "VisualFrame", activeAppLabel = "Facebook", isAudioActive = true, frameFingerprint = texturedFrame(11, 1_300L), configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        sm.onObservation(
            ScreenObservation(2_600L, facebookPkg, emptyList(), "VisualFrame", activeAppLabel = "Facebook", isAudioActive = true, frameFingerprint = texturedFrame(12, 2_600L), configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )

        // 2. Facebook shows a mid-roll "Ad" break (and even a timed "Ad · 0:05" countdown):
        //    Chero MUST NOT swipe away the Reel — it holds, optionally mutes, and waits to resume.
        val adTexts = reelTexts + listOf("Ad", "Learn more")
        val dAd1 = sm.onObservation(
            ScreenObservation(4_000L, facebookPkg, adTexts, "Accessibility", nodes = reelNodes, activeAppLabel = "Facebook", isAudioActive = true, configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        assertEquals(EngineAction.NONE, dAd1.action)
        assertEquals(EnginePhase.WATCHING, dAd1.phase)
        assertTrue(dAd1.shouldMuteAdAudio)
        assertFalse(dAd1.shouldRequestVisualFrame)
        assertTrue(dAd1.statusDetail.contains("Mid-roll ad"))

        // Timed mid-roll countdown "Ad · 0:05" -> "0:01" -> gone must also never swipe
        val dTimed = sm.onObservation(
            ScreenObservation(5_000L, facebookPkg, reelTexts + listOf("Ad · 0:05", "5s"), "Accessibility", nodes = reelNodes, activeAppLabel = "Facebook", isAudioActive = true, configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        assertEquals(EngineAction.NONE, dTimed.action)
        assertEquals(EnginePhase.WATCHING, dTimed.phase)

        // 3. Ad finishes and Facebook automatically resumes the Reel -> normal watching resumes, no swipe!
        val dResumed = sm.onObservation(
            ScreenObservation(9_000L, facebookPkg, reelTexts, "Accessibility", nodes = reelNodes, activeAppLabel = "Facebook", isAudioActive = true, configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        assertEquals(EngineAction.NONE, dResumed.action)
        assertEquals(EnginePhase.WATCHING, dResumed.phase)
        assertFalse(dResumed.shouldMuteAdAudio)
        assertTrue(dResumed.shouldRequestVisualFrame)
    }

    @Test
    fun `Facebook Reels mid-roll Ad taps clickable Skip Ad button instead of swiping`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            tapSkipButtons = true,
            autoSwipeNoCountdownAds = true,
            noCountdownSwipeDelayMs = 0L
        )
        val (reelTexts, reelNodes) = realFacebookReelNodes()
        val skipBtn = ScreenNodeInfo(
            text = "Skip Ad",
            isClickable = true,
            centerX = 900,
            centerY = 1800,
            width = 220,
            height = 90
        )
        val adNodes = reelNodes + skipBtn
        val adTexts = reelTexts + listOf("Ad", "Skip Ad")

        val settling = sm.onObservation(
            ScreenObservation(1_000L, facebookPkg, adTexts, "Accessibility", nodes = adNodes, activeAppLabel = "Facebook", configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)
        assertEquals(EngineAction.NONE, settling.action)

        val tapped = sm.onObservation(
            ScreenObservation(1_300L, facebookPkg, adTexts, "Accessibility", nodes = adNodes, activeAppLabel = "Facebook", configuredAppProfile = AppActionProfile.AUTO),
            modeSettings
        )
        assertEquals(EngineAction.TAP_TARGET, tapped.action)
        assertEquals(SkipTriggerType.SKIP_BUTTON, tapped.triggerType)
        assertEquals(skipBtn, tapped.tapTarget)
    }

    @Test
    fun `standalone Facebook Sponsored Reel still swipes up cleanly`() {
        val sm = AdCountdownStateMachine()
        val modeSettings = settings.copy(
            detectionMode = DetectionMode.ADS_EPISODES_SHORTS,
            autoSwipeNoCountdownAds = true,
            noCountdownSwipeDelayMs = 0L
        )
        val (reelTexts, reelNodes) = realFacebookReelNodes()
        val sponsoredDecision = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = facebookPkg,
                texts = reelTexts + listOf("Sponsored", "Shop now"),
                source = "Accessibility",
                nodes = reelNodes,
                activeAppLabel = "Facebook",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            modeSettings
        )
        assertEquals(EngineAction.SWIPE_UP, sponsoredDecision.action)
        assertEquals(SkipTriggerType.INSTANT_AD, sponsoredDecision.triggerType)
    }
}
