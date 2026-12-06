package com.chero.autoswipe.engine

import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.service.AdAudioMuteAction
import com.chero.autoswipe.service.AdAudioMutePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapSkipOnlyModeTest {

    private val youtubePkg = "com.google.android.youtube"
    private val facebookPkg = "com.facebook.katana"
    private val bilibiliPkg = "com.bstar.intl"

    private val baseSettings = CheroSettings(
        detectionMode = DetectionMode.ADS_AND_EPISODES,
        autoSwipeNoCountdownAds = true,
        tapSkipButtons = true,
        muteVideoAds = true,
        targetPackages = setOf(youtubePkg, facebookPkg, bilibiliPkg)
    )

    @Test
    fun `YouTube regular video in AUTO resolves to TAP_ONLY, never swipes, waits during pre-skip, and taps Skip`() {
        val sm = AdCountdownStateMachine()

        // 1. Pre-skip countdown: "Skip in 4" with skip_ad_button viewId -> must NOT tap early, must NOT swipe, SHOULD mute
        val preSkipBtn = ScreenNodeInfo(
            text = "Skip in 4",
            viewId = "com.google.android.youtube:id/skip_ad_button",
            isClickable = true,
            centerX = 950,
            centerY = 620,
            width = 180,
            height = 70
        )
        val preSkip = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = youtubePkg,
                texts = listOf("Sponsored", "Skip in 4", "0:04"),
                source = "Accessibility",
                nodes = listOf(preSkipBtn),
                activeAppLabel = "YouTube",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            baseSettings
        )
        assertEquals(AppActionProfile.TAP_ONLY, preSkip.effectiveAppProfile)
        assertEquals(EngineAction.NONE, preSkip.action)
        assertEquals(EnginePhase.WATCHING, preSkip.phase)
        assertTrue(preSkip.shouldMuteAdAudio)

        // 2. Skip button becomes ready ("Skip") -> enters snappy 250ms settle
        val readySkipBtn = preSkipBtn.copy(text = "Skip")
        val settling = sm.onObservation(
            ScreenObservation(
                timestampMs = 5_000L,
                packageName = youtubePkg,
                texts = listOf("Sponsored", "Skip"),
                source = "Accessibility",
                nodes = listOf(readySkipBtn),
                activeAppLabel = "YouTube",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            baseSettings
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)
        assertEquals(EngineAction.NONE, settling.action)

        // 3. After 250ms settle -> TAP_TARGET with SKIP_BUTTON and unmute
        val tapped = sm.onObservation(
            ScreenObservation(
                timestampMs = 5_300L,
                packageName = youtubePkg,
                texts = listOf("Sponsored", "Skip"),
                source = "Accessibility",
                nodes = listOf(readySkipBtn),
                activeAppLabel = "YouTube",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            baseSettings
        )
        assertEquals(EngineAction.TAP_TARGET, tapped.action)
        assertEquals(SkipTriggerType.SKIP_BUTTON, tapped.triggerType)
        assertEquals(readySkipBtn, tapped.tapTarget)
        assertFalse(tapped.shouldMuteAdAudio)
    }

    @Test
    fun `TAP_ONLY never dispatches SWIPE_UP even in FIXED_TIMER mode on unskippable ads`() {
        val sm = AdCountdownStateMachine()
        val fixedSettings = baseSettings.copy(detectionMode = DetectionMode.FIXED_TIMER, fixedIntervalSeconds = 5)

        val d1 = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = bilibiliPkg,
                texts = listOf("Sponsored", "Watch video"),
                source = "Accessibility",
                activeAppLabel = "Bilibili",
                configuredAppProfile = AppActionProfile.TAP_ONLY
            ),
            fixedSettings
        )
        val d2 = sm.onObservation(
            ScreenObservation(
                timestampMs = 12_000L,
                packageName = bilibiliPkg,
                texts = listOf("Sponsored", "Watch video"),
                source = "Accessibility",
                activeAppLabel = "Bilibili",
                configuredAppProfile = AppActionProfile.TAP_ONLY
            ),
            fixedSettings
        )
        assertEquals(EngineAction.NONE, d1.action)
        assertEquals(EngineAction.NONE, d2.action)
        assertEquals(AppActionProfile.TAP_ONLY, d2.effectiveAppProfile)
    }

    @Test
    fun `hybrid AUTO switches to SWIPE_AND_TAP inside YouTube Shorts and Facebook Reels`() {
        val sm = AdCountdownStateMachine()
        val shortsContainer = ScreenNodeInfo(
            text = "",
            viewId = "com.google.android.youtube:id/reel_watch_fragment",
            isClickable = false,
            width = 1080,
            height = 2200
        )

        val settling = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = youtubePkg,
                texts = listOf("Sponsored", "Shop now"),
                source = "Accessibility",
                nodes = listOf(shortsContainer),
                activeAppLabel = "YouTube",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            baseSettings.copy(noCountdownSwipeDelayMs = 300L)
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)

        val swiped = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_400L,
                packageName = youtubePkg,
                texts = listOf("Sponsored", "Shop now"),
                source = "Accessibility",
                nodes = listOf(shortsContainer),
                activeAppLabel = "YouTube",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            baseSettings.copy(noCountdownSwipeDelayMs = 300L)
        )
        assertEquals(EngineAction.SWIPE_UP, swiped.action)

        // Facebook Reels detection
        val smFb = AdCountdownStateMachine()
        val fbReelNode = ScreenNodeInfo(
            text = "",
            viewId = "com.facebook.katana:id/fb_shorts_viewer",
            width = 1080,
            height = 2200
        )
        val fbRes = smFb.onObservation(
            ScreenObservation(
                timestampMs = 2_000L,
                packageName = facebookPkg,
                texts = listOf("Sponsored"),
                source = "Accessibility",
                nodes = listOf(fbReelNode),
                activeAppLabel = "Facebook",
                configuredAppProfile = AppActionProfile.AUTO
            ),
            baseSettings.copy(noCountdownSwipeDelayMs = 0L)
        )
        assertEquals(EngineAction.SWIPE_UP, fbRes.action)
    }

    @Test
    fun `TAP_ONLY taps Skip Intro, Next Episode, Still Watching Yes, and promo No thanks with strict guards`() {
        // 1. Skip Intro on streaming app
        val smIntro = AdCountdownStateMachine()
        val introBtn = ScreenNodeInfo(text = "Skip Intro", isClickable = true, centerX = 880, centerY = 1800, width = 200, height = 80)
        smIntro.onObservation(
            ScreenObservation(1_000L, bilibiliPkg, listOf("Skip Intro"), "Accessibility", nodes = listOf(introBtn), configuredAppProfile = AppActionProfile.TAP_ONLY),
            baseSettings
        )
        val introTap = smIntro.onObservation(
            ScreenObservation(1_400L, bilibiliPkg, listOf("Skip Intro"), "Accessibility", nodes = listOf(introBtn), configuredAppProfile = AppActionProfile.TAP_ONLY),
            baseSettings
        )
        assertEquals(EngineAction.TAP_TARGET, introTap.action)
        assertEquals(SkipTriggerType.EPISODE_END, introTap.triggerType)

        // 2. Standalone "Yes" WITHOUT "still watching" context MUST NOT be tapped
        val smGuard = AdCountdownStateMachine()
        val yesBtn = ScreenNodeInfo(text = "Yes", isClickable = true, centerX = 700, centerY = 1200, width = 160, height = 80)
        val ignoredYes = smGuard.onObservation(
            ScreenObservation(2_000L, youtubePkg, listOf("Delete history?", "Yes", "Cancel"), "Accessibility", nodes = listOf(yesBtn), configuredAppProfile = AppActionProfile.TAP_ONLY),
            baseSettings
        )
        assertEquals(EngineAction.NONE, ignoredYes.action)
        assertEquals(EnginePhase.WATCHING, ignoredYes.phase)

        // 3. "Yes" WITH "Are you still watching?" context IS tapped
        smGuard.onObservation(
            ScreenObservation(3_000L, youtubePkg, listOf("Video paused. Continue watching?", "Yes"), "Accessibility", nodes = listOf(yesBtn), configuredAppProfile = AppActionProfile.TAP_ONLY),
            baseSettings
        )
        val stillWatchingTap = smGuard.onObservation(
            ScreenObservation(3_400L, youtubePkg, listOf("Video paused. Continue watching?", "Yes"), "Accessibility", nodes = listOf(yesBtn), configuredAppProfile = AppActionProfile.TAP_ONLY),
            baseSettings
        )
        assertEquals(EngineAction.TAP_TARGET, stillWatchingTap.action)

        // 4. Promo popup: taps "No thanks" and ignores "Start free trial"
        val smPromo = AdCountdownStateMachine()
        val trialBtn = ScreenNodeInfo(text = "Start free trial", isClickable = true, centerX = 540, centerY = 1400, width = 400, height = 96)
        val noThanksBtn = ScreenNodeInfo(text = "No thanks", isClickable = true, centerX = 540, centerY = 1540, width = 300, height = 88)
        smPromo.onObservation(
            ScreenObservation(
                timestampMs = 4_000L,
                packageName = youtubePkg,
                texts = listOf("Try YouTube Premium", "Start free trial", "No thanks"),
                source = "Accessibility",
                nodes = listOf(trialBtn, noThanksBtn),
                configuredAppProfile = AppActionProfile.TAP_ONLY
            ),
            baseSettings
        )
        val promoTap = smPromo.onObservation(
            ScreenObservation(
                timestampMs = 4_400L,
                packageName = youtubePkg,
                texts = listOf("Try YouTube Premium", "Start free trial", "No thanks"),
                source = "Accessibility",
                nodes = listOf(trialBtn, noThanksBtn),
                configuredAppProfile = AppActionProfile.TAP_ONLY
            ),
            baseSettings
        )
        assertEquals(EngineAction.TAP_TARGET, promoTap.action)
        assertEquals(noThanksBtn, promoTap.tapTarget)
    }

    @Test
    fun `AdAudioMutePolicy mutes and restores safely without touching user-muted audio`() {
        val policy = AdAudioMutePolicy()

        // Already muted by user -> do NOT claim ownership and do NOT unmute later
        assertEquals(AdAudioMuteAction.NONE, policy.decide(wantMute = true, isSystemStreamAlreadyMuted = true))
        assertFalse(policy.mutedByChero)
        assertEquals(AdAudioMuteAction.NONE, policy.decide(wantMute = false, isSystemStreamAlreadyMuted = true))

        // Normal unmuted playback -> ad appears -> mute, then restore cleanly when ad ends
        assertEquals(AdAudioMuteAction.MUTE, policy.decide(wantMute = true, isSystemStreamAlreadyMuted = false))
        assertTrue(policy.mutedByChero)
        assertEquals(AdAudioMuteAction.NONE, policy.decide(wantMute = true, isSystemStreamAlreadyMuted = true))
        assertEquals(AdAudioMuteAction.UNMUTE, policy.decide(wantMute = false, isSystemStreamAlreadyMuted = true))
        assertFalse(policy.mutedByChero)

        // Force restore (e.g. screen off / pause / destroy)
        assertEquals(AdAudioMuteAction.MUTE, policy.decide(wantMute = true, isSystemStreamAlreadyMuted = false))
        assertEquals(AdAudioMuteAction.UNMUTE, policy.forceRestore())
        assertEquals(AdAudioMuteAction.NONE, policy.forceRestore())
    }

    @Test
    fun `TargetAppCatalog resolves safe default profiles per platform`() {
        assertEquals(AppActionProfile.SWIPE_AND_TAP, TargetAppCatalog.defaultActionProfile("com.ss.android.ugc.trill"))
        assertEquals(AppActionProfile.SWIPE_AND_TAP, TargetAppCatalog.defaultActionProfile("com.storymatrix.drama"))
        assertEquals(AppActionProfile.AUTO, TargetAppCatalog.defaultActionProfile("com.google.android.youtube"))
        assertEquals(AppActionProfile.AUTO, TargetAppCatalog.defaultActionProfile("com.facebook.katana"))
        assertEquals(AppActionProfile.TAP_ONLY, TargetAppCatalog.defaultActionProfile("com.bstar.intl"))
        assertEquals(AppActionProfile.TAP_ONLY, TargetAppCatalog.defaultActionProfile("com.iqiyi.i18n"))
        assertEquals(AppActionProfile.TAP_ONLY, TargetAppCatalog.defaultActionProfile("com.tencent.qqlivei18n"))
        assertEquals(AppActionProfile.TAP_ONLY, TargetAppCatalog.defaultActionProfile("com.vuclip.viu"))
        assertEquals(AppActionProfile.TAP_ONLY, TargetAppCatalog.defaultActionProfile("com.loklok.video"))
        assertEquals(AppActionProfile.TAP_ONLY, TargetAppCatalog.defaultActionProfile("com.unknown.player"))
    }
}
