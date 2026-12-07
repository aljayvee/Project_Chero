package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.DetectionMode
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.data.SkipTriggerType
import org.junit.Assert.assertEquals
import org.junit.Test

class AdCountdownStateMachineTest {

    private val tiktokPkg = "com.ss.android.ugc.trill"
    private val settings = CheroSettings(
        postCountdownDelayMs = 800L,
        swipeCooldownMs = 4000L
    )

    @Test
    fun `swipes up after countdown vanishes near zero and enforces cooldown`() {
        val sm = AdCountdownStateMachine()

        // Ad starts at 3s
        var d = sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "3s"), "Accessibility"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)
        assertEquals(EngineAction.NONE, d.action)

        // Counts down 2s -> 1s
        d = sm.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("Sponsored", "2s"), "Accessibility"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)

        d = sm.onObservation(ScreenObservation(3000L, tiktokPkg, listOf("Sponsored", "1s"), "Accessibility"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)

        // Timer disappears after 1s -> enters SETTLING
        d = sm.onObservation(ScreenObservation(3600L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        assertEquals(EnginePhase.SETTLING, d.phase)
        assertEquals(EngineAction.NONE, d.action)

        // After settle delay (800ms) -> SWIPE_UP + enters COOLDOWN
        d = sm.onObservation(ScreenObservation(4500L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, d.action)
        assertEquals(EnginePhase.COOLDOWN, d.phase)

        // During cooldown -> must NOT double-swipe even if text lingers
        d = sm.onObservation(ScreenObservation(5500L, tiktokPkg, listOf("Sponsored", "Swipe up to continue"), "Accessibility"), settings)
        assertEquals(EngineAction.NONE, d.action)
        assertEquals(EnginePhase.COOLDOWN, d.phase)
    }

    @Test
    fun `swipes up when countdown transitions to swipe up prompt`() {
        val sm = AdCountdownStateMachine()

        sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Swipe up in 2s"), "Accessibility"), settings)
        sm.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("Swipe up in 1s"), "Accessibility"), settings)

        val settling = sm.onObservation(ScreenObservation(3000L, tiktokPkg, listOf("Swipe up"), "Accessibility"), settings)
        assertEquals(EnginePhase.SETTLING, settling.phase)

        val swiped = sm.onObservation(ScreenObservation(3900L, tiktokPkg, listOf("Swipe up"), "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
    }

    @Test
    fun `swipes up on monotonic countdown even without explicit ad keyword`() {
        val sm = AdCountdownStateMachine()

        sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("3s"), "Accessibility"), settings)
        sm.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("2s"), "Accessibility"), settings)
        sm.onObservation(ScreenObservation(3000L, tiktokPkg, listOf("1s"), "Accessibility"), settings)

        val settling = sm.onObservation(ScreenObservation(3600L, tiktokPkg, listOf("Like", "Share"), "Accessibility"), settings)
        assertEquals(EnginePhase.SETTLING, settling.phase)

        val swiped = sm.onObservation(ScreenObservation(4500L, tiktokPkg, listOf("Like", "Share"), "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
    }

    @Test
    fun `empty accessibility scan does not prematurely finish an active OCR countdown`() {
        val sm = AdCountdownStateMachine()

        // OCR reads 3s
        var d = sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "3s"), "OCR"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)

        // 600ms later Accessibility tree runs and sees no timer text
        d = sm.onObservation(ScreenObservation(1600L, tiktokPkg, listOf("Like", "Comment"), "Accessibility"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)
        assertEquals(EngineAction.NONE, d.action)

        // Next OCR scan reads 1s
        d = sm.onObservation(ScreenObservation(3000L, tiktokPkg, listOf("Sponsored", "1s"), "OCR"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)

        // Next OCR scan sees timer gone -> now enters SETTLING
        d = sm.onObservation(ScreenObservation(4800L, tiktokPkg, listOf("Sponsored"), "OCR"), settings)
        assertEquals(EnginePhase.SETTLING, d.phase)
    }

    @Test
    fun `never swipes outside TikTok`() {
        val sm = AdCountdownStateMachine()
        val d = sm.onObservation(
            ScreenObservation(1000L, "com.whatsapp", listOf("Sponsored", "Swipe up to continue"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.WAITING_FOR_APP, d.phase)
        assertEquals(EngineAction.NONE, d.action)
    }

    @Test
    fun `fixed timer mode swipes after configured interval`() {
        val sm = AdCountdownStateMachine()
        val fixedSettings = settings.copy(
            detectionMode = DetectionMode.FIXED_TIMER,
            fixedIntervalSeconds = 10
        )

        var d = sm.onObservation(ScreenObservation(1000L, tiktokPkg, emptyList(), "Accessibility"), fixedSettings)
        assertEquals(EngineAction.NONE, d.action)

        d = sm.onObservation(ScreenObservation(9000L, tiktokPkg, emptyList(), "Accessibility"), fixedSettings)
        assertEquals(EngineAction.NONE, d.action)

        d = sm.onObservation(ScreenObservation(11000L, tiktokPkg, emptyList(), "Accessibility"), fixedSettings)
        assertEquals(EngineAction.SWIPE_UP, d.action)
    }

    @Test
    fun `fast swipes non-countdown Sponsored ad after 0_5s delay`() {
        val sm = AdCountdownStateMachine()

        var d = sm.onObservation(
            ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "Cool Sneakers"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.SETTLING, d.phase)
        assertEquals(EngineAction.NONE, d.action)

        // After 500ms settle delay -> swipes up!
        d = sm.onObservation(
            ScreenObservation(1550L, tiktokPkg, listOf("Sponsored", "Cool Sneakers"), "Accessibility"),
            settings
        )
        assertEquals(EngineAction.SWIPE_UP, d.action)
        assertEquals(EnginePhase.COOLDOWN, d.phase)
    }

    @Test
    fun `cancels fast no-countdown swipe if countdown timer appears before 0_5s`() {
        val sm = AdCountdownStateMachine()

        var d = sm.onObservation(
            ScreenObservation(1000L, tiktokPkg, listOf("Sponsored"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.SETTLING, d.phase)

        // 250ms later, countdown timer finishes loading -> switches to COUNTDOWN_ACTIVE
        d = sm.onObservation(
            ScreenObservation(1250L, tiktokPkg, listOf("Sponsored", "15s"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)
        assertEquals(EngineAction.NONE, d.action)
        assertEquals(15, d.remainingSeconds)
    }

    @Test
    fun `smart recovery cancels cooldown when late countdown appears after blocked fast swipe`() {
        val sm = AdCountdownStateMachine()

        // Fast swipe triggers at 1500ms
        sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        var d = sm.onObservation(ScreenObservation(1500L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, d.action)
        assertEquals(EnginePhase.COOLDOWN, d.phase)

        // 500ms later (still inside cooldown!), TikTok blocked the swipe and shows 5s countdown
        d = sm.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("Sponsored", "5s"), "Accessibility"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)
        assertEquals(5, d.remainingSeconds)

        // Tracks down to 1s -> vanishes -> settles -> swipes!
        sm.onObservation(ScreenObservation(3000L, tiktokPkg, listOf("Sponsored", "1s"), "Accessibility"), settings)
        d = sm.onObservation(ScreenObservation(3600L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        assertEquals(EnginePhase.SETTLING, d.phase)
        d = sm.onObservation(ScreenObservation(4500L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, d.action)
    }

    @Test
    fun `retry guard retries stuck non-countdown ad once then stops looping until screen changes`() {
        val sm = AdCountdownStateMachine()
        val stuckAdTexts = listOf("Sponsored", "Sticky Brand Ad", "Install now")

        // Attempt 1
        sm.onObservation(ScreenObservation(1000L, tiktokPkg, stuckAdTexts, "Accessibility"), settings)
        var d = sm.onObservation(ScreenObservation(1500L, tiktokPkg, stuckAdTexts, "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, d.action)

        // After 2.5s cooldown expires, same stuck ad is still on screen -> Attempt 2 (retry)
        d = sm.onObservation(ScreenObservation(4100L, tiktokPkg, stuckAdTexts, "Accessibility"), settings)
        assertEquals(EnginePhase.SETTLING, d.phase)
        d = sm.onObservation(ScreenObservation(4700L, tiktokPkg, stuckAdTexts, "Accessibility"), settings)
        assertEquals(EngineAction.SWIPE_UP, d.action)

        // After second cooldown expires, same stuck ad is STILL there -> MUST NOT swipe a 3rd time!
        d = sm.onObservation(ScreenObservation(7500L, tiktokPkg, stuckAdTexts, "Accessibility"), settings)
        assertEquals(EnginePhase.WATCHING, d.phase)
        assertEquals(EngineAction.NONE, d.action)

        // Once user moves to a normal drama video and later a new ad arrives, swiping works again
        sm.onObservation(ScreenObservation(8000L, tiktokPkg, listOf("@cdrama", "Episode 42"), "Accessibility"), settings)
        d = sm.onObservation(ScreenObservation(9000L, tiktokPkg, listOf("Sponsored", "New Ad"), "Accessibility"), settings)
        assertEquals(EnginePhase.SETTLING, d.phase)
    }

    @Test
    fun `does not swipe non-countdown ad when toggle is disabled`() {
        val sm = AdCountdownStateMachine()
        val disabledSettings = settings.copy(autoSwipeNoCountdownAds = false)

        val d = sm.onObservation(
            ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "No Timer Ad"), "Accessibility"),
            disabledSettings
        )
        assertEquals(EnginePhase.WATCHING, d.phase)
        assertEquals(EngineAction.NONE, d.action)
    }

    @Test
    fun `schedules exact wakeup for disappearance debounce and settling after 1s`() {
        val sm = AdCountdownStateMachine()
        val fastSettings = settings.copy(postCountdownDelayMs = 400L)

        sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "2s"), "Accessibility"), fastSettings)
        sm.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("Sponsored", "1s"), "Accessibility"), fastSettings)

        // 100ms after 1s was last seen, timer vanishes -> should request exact wakeup for remaining 150ms debounce
        val debounce = sm.onObservation(ScreenObservation(2100L, tiktokPkg, listOf("Sponsored"), "Accessibility"), fastSettings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, debounce.phase)
        assertEquals(150L, debounce.nextWakeupDelayMs)

        // Right at 2250ms (250ms elapsed) -> enters SETTLING with exact wakeup of 400ms
        val settling = sm.onObservation(ScreenObservation(2250L, tiktokPkg, listOf("Sponsored"), "Accessibility"), fastSettings)
        assertEquals(EnginePhase.SETTLING, settling.phase)
        assertEquals(400L, settling.nextWakeupDelayMs)

        // Midway through settling -> remaining exact wakeup is 200ms
        val midSettling = sm.onObservation(ScreenObservation(2450L, tiktokPkg, listOf("Sponsored"), "Accessibility"), fastSettings)
        assertEquals(EnginePhase.SETTLING, midSettling.phase)
        assertEquals(200L, midSettling.nextWakeupDelayMs)

        // At 2650ms -> fires SWIPE_UP immediately
        val swiped = sm.onObservation(ScreenObservation(2650L, tiktokPkg, listOf("Sponsored"), "Accessibility"), fastSettings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
    }

    @Test
    fun `requests fast OCR cadence during final seconds of OCR-tracked countdown`() {
        val sm = AdCountdownStateMachine()

        // OCR detects 3s
        sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "3s"), "OCR"), settings)

        // Accessibility scan sees no timer -> should keep countdown active and request fast OCR
        val d = sm.onObservation(ScreenObservation(1300L, tiktokPkg, listOf("Like"), "Accessibility"), settings)
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d.phase)
        assertEquals(true, d.shouldRequestOcrFallback)
        assertEquals(true, d.fastOcrRequested)
    }

    @Test
    fun `taps clickable Skip ad button after countdown finishes instead of swiping`() {
        val sm = AdCountdownStateMachine()
        val skipBtn = ScreenNodeInfo(
            text = "Skip ad",
            viewId = "com.ss.android.ugc.trill:id/skip_ad_btn",
            isClickable = true,
            centerX = 940,
            centerY = 150,
            width = 140,
            height = 60
        )

        sm.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "2s"), "Accessibility"), settings)
        sm.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("Sponsored", "1s"), "Accessibility"), settings)

        // Countdown finishes and clickable Skip ad button appears -> settles to tap
        val settling = sm.onObservation(
            ScreenObservation(3000L, tiktokPkg, listOf("Sponsored", "Skip ad"), "Accessibility", nodes = listOf(skipBtn)),
            settings
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)

        // After settle delay -> emits TAP_TARGET with exact coordinates
        val tapped = sm.onObservation(
            ScreenObservation(3900L, tiktokPkg, listOf("Sponsored", "Skip ad"), "Accessibility", nodes = listOf(skipBtn)),
            settings
        )
        assertEquals(EngineAction.TAP_TARGET, tapped.action)
        assertEquals(skipBtn, tapped.tapTarget)
        assertEquals(EnginePhase.COOLDOWN, tapped.phase)
    }

    @Test
    fun `never taps generic Close button on a normal non-ad CDrama episode`() {
        val sm = AdCountdownStateMachine()
        val commentCloseBtn = ScreenNodeInfo(
            text = "Close",
            viewId = "com.ss.android.ugc.trill:id/comment_sheet_close",
            isClickable = true,
            centerX = 980,
            centerY = 600,
            width = 64,
            height = 64
        )

        val d = sm.onObservation(
            ScreenObservation(
                1000L,
                tiktokPkg,
                listOf("@cdrama", "Episode 18", "Comments", "Close"),
                "Accessibility",
                nodes = listOf(commentCloseBtn)
            ),
            settings
        )
        assertEquals(EnginePhase.WATCHING, d.phase)
        assertEquals(EngineAction.NONE, d.action)
    }

    @Test
    fun `aborts pending skip tap if user manually dismisses ad before settle delay`() {
        val sm = AdCountdownStateMachine()
        val skipBtn = ScreenNodeInfo(
            text = "Skip ad",
            isClickable = true,
            centerX = 940,
            centerY = 150,
            width = 140,
            height = 60
        )

        val settling = sm.onObservation(
            ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "Skip ad"), "Accessibility", nodes = listOf(skipBtn)),
            settings
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)

        // User manually swiped to next CDrama episode before 800ms elapsed
        val aborted = sm.onObservation(
            ScreenObservation(1300L, tiktokPkg, listOf("@cdrama", "Episode 19", "Like"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.WATCHING, aborted.phase)
        assertEquals(EngineAction.NONE, aborted.action)
    }

    @Test
    fun `uses gentle IDLE_WATCHING OCR cadence on normal episodes and faster AD_CONTEXT when ad keyword appears`() {
        val sm = AdCountdownStateMachine()

        // Normal drama episode with no ad indicator -> gentle IDLE_WATCHING cadence
        val normalEpisode = sm.onObservation(
            ScreenObservation(1000L, tiktokPkg, listOf("@cdrama", "Episode 22", "Like"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.WATCHING, normalEpisode.phase)
        assertEquals(OcrCadence.IDLE_WATCHING, normalEpisode.ocrCadence)

        // Ad keyword ("Install now") without timer yet -> elevated AD_CONTEXT cadence
        val adContext = sm.onObservation(
            ScreenObservation(2000L, tiktokPkg, listOf("Install now", "Great Game"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.WATCHING, adContext.phase)
        assertEquals(OcrCadence.AD_CONTEXT, adContext.ocrCadence)

        // When OCR is disabled -> NONE
        val ocrDisabled = sm.onObservation(
            ScreenObservation(3000L, tiktokPkg, listOf("@cdrama", "Episode 22"), "Accessibility"),
            settings.copy(ocrFallbackEnabled = false)
        )
        assertEquals(OcrCadence.NONE, ocrDisabled.ocrCadence)
    }

    @Test
    fun `holds swipes while interacting and auto-resumes when back on video feed`() {
        val sm = AdCountdownStateMachine()

        // Keyboard open while Sponsored ad is visible -> USER_INTERACTING, no swipe
        val keyboardHold = sm.onObservation(
            ScreenObservation(
                timestampMs = 1000L,
                packageName = tiktokPkg,
                texts = listOf("Sponsored", "Cool Ad"),
                source = "Accessibility",
                isKeyboardVisible = true
            ),
            settings
        )
        assertEquals(EnginePhase.USER_INTERACTING, keyboardHold.phase)
        assertEquals(EngineAction.NONE, keyboardHold.action)
        assertEquals(OcrCadence.NONE, keyboardHold.ocrCadence)

        // Comment drawer open -> still USER_INTERACTING
        val commentHold = sm.onObservation(
            ScreenObservation(
                timestampMs = 1800L,
                packageName = tiktokPkg,
                texts = listOf("Sponsored", "Add comment..."),
                source = "Accessibility"
            ),
            settings
        )
        assertEquals(EnginePhase.USER_INTERACTING, commentHold.phase)
        assertEquals(EngineAction.NONE, commentHold.action)

        // Sheet closes -> automatically resumes WATCHING on normal drama feed
        val resumed = sm.onObservation(
            ScreenObservation(
                timestampMs = 2400L,
                packageName = tiktokPkg,
                texts = listOf("@cdrama", "Episode 5", "Like"),
                source = "Accessibility"
            ),
            settings
        )
        assertEquals(EnginePhase.WATCHING, resumed.phase)
        assertEquals(EngineAction.NONE, resumed.action)
    }

    @Test
    fun `strict never-skip shield blocks instant swipe, countdown, and clickable skip button`() {
        val sm = AdCountdownStateMachine()
        val shieldedSettings = settings.copy(neverSkipKeywords = listOf("@mycdrama"))
        val skipBtn = ScreenNodeInfo(
            text = "Skip ad",
            isClickable = true,
            centerX = 900,
            centerY = 140,
            width = 160,
            height = 60
        )

        // Even with Sponsored + Skip ad button + 1s timer, never-skip keyword blocks every action
        val d = sm.onObservation(
            ScreenObservation(
                timestampMs = 1000L,
                packageName = tiktokPkg,
                texts = listOf("@mycdrama", "Sponsored", "Skip ad", "1s"),
                source = "Accessibility",
                nodes = listOf(skipBtn)
            ),
            shieldedSettings
        )
        assertEquals(EnginePhase.WATCHING, d.phase)
        assertEquals(EngineAction.NONE, d.action)
        assertEquals(OcrCadence.NONE, d.ocrCadence)
    }

    @Test
    fun `tags swipe and tap decisions with accurate SkipTriggerType`() {
        val smInstant = AdCountdownStateMachine()
        smInstant.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "Brand"), "Accessibility"), settings)
        val instantDecision = smInstant.onObservation(ScreenObservation(1600L, tiktokPkg, listOf("Sponsored", "Brand"), "Accessibility"), settings)
        assertEquals(SkipTriggerType.INSTANT_AD, instantDecision.triggerType)

        val smCountdown = AdCountdownStateMachine()
        smCountdown.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "2s"), "Accessibility"), settings)
        smCountdown.onObservation(ScreenObservation(2000L, tiktokPkg, listOf("Sponsored", "1s"), "Accessibility"), settings)
        smCountdown.onObservation(ScreenObservation(2600L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        val countdownDecision = smCountdown.onObservation(ScreenObservation(3500L, tiktokPkg, listOf("Sponsored"), "Accessibility"), settings)
        assertEquals(SkipTriggerType.COUNTDOWN, countdownDecision.triggerType)

        val smTap = AdCountdownStateMachine()
        val skipBtn = ScreenNodeInfo(text = "Skip ad", isClickable = true, centerX = 900, centerY = 140, width = 160, height = 60)
        smTap.onObservation(ScreenObservation(1000L, tiktokPkg, listOf("Sponsored", "Skip ad"), "Accessibility", nodes = listOf(skipBtn)), settings)
        val tapDecision = smTap.onObservation(ScreenObservation(1900L, tiktokPkg, listOf("Sponsored", "Skip ad"), "Accessibility", nodes = listOf(skipBtn)), settings)
        assertEquals(SkipTriggerType.SKIP_BUTTON, tapDecision.triggerType)

        val smFixed = AdCountdownStateMachine()
        val fixedSettings = settings.copy(detectionMode = DetectionMode.FIXED_TIMER, fixedIntervalSeconds = 10)
        smFixed.onObservation(ScreenObservation(1000L, tiktokPkg, emptyList(), "Accessibility"), fixedSettings)
        val fixedDecision = smFixed.onObservation(ScreenObservation(11500L, tiktokPkg, emptyList(), "Accessibility"), fixedSettings)
        assertEquals(SkipTriggerType.FIXED_TIMER, fixedDecision.triggerType)
    }

    @Test
    fun `ADS_AND_EPISODES mode advances finished episode and tags EPISODE_END`() {
        val sm = AdCountdownStateMachine()
        // Auto-scroll watch off: the plain settle delay applies (see AutoScrollDetectionTest for the watch)
        val epSettings = settings.copy(detectionMode = DetectionMode.ADS_AND_EPISODES, episodeAutoScrollWatch = false)

        val seek1 = ScreenNodeInfo(text = "", className = "android.widget.SeekBar", progressFraction = 0.15f, width = 900, height = 20)
        val seek2 = ScreenNodeInfo(text = "", className = "android.widget.SeekBar", progressFraction = 0.55f, width = 900, height = 20)
        val seek3 = ScreenNodeInfo(text = "", className = "android.widget.SeekBar", progressFraction = 0.92f, width = 900, height = 20)
        val seekLoop = ScreenNodeInfo(text = "", className = "android.widget.SeekBar", progressFraction = 0.05f, width = 900, height = 20)

        sm.onObservation(ScreenObservation(1_000L, tiktokPkg, listOf("CDrama Ep 1"), "Accessibility", nodes = listOf(seek1)), epSettings)
        sm.onObservation(ScreenObservation(4_000L, tiktokPkg, listOf("CDrama Ep 1"), "Accessibility", nodes = listOf(seek2)), epSettings)
        sm.onObservation(ScreenObservation(8_000L, tiktokPkg, listOf("CDrama Ep 1"), "Accessibility", nodes = listOf(seek3)), epSettings)

        // Progress wraps back to 5% -> enters episode settling (1500ms Balanced)
        val settling = sm.onObservation(ScreenObservation(9_000L, tiktokPkg, listOf("CDrama Ep 1"), "Accessibility", nodes = listOf(seekLoop)), epSettings)
        assertEquals(EnginePhase.SETTLING, settling.phase)
        assertEquals(true, settling.isEpisodeAction)
        assertEquals(EngineAction.NONE, settling.action)

        // After settle delay -> SWIPE_UP with EPISODE_END trigger type + COOLDOWN
        val swiped = sm.onObservation(ScreenObservation(10_600L, tiktokPkg, listOf("CDrama Ep 1"), "Accessibility", nodes = listOf(seekLoop)), epSettings)
        assertEquals(EngineAction.SWIPE_UP, swiped.action)
        assertEquals(SkipTriggerType.EPISODE_END, swiped.triggerType)
        assertEquals(EnginePhase.COOLDOWN, swiped.phase)
    }

    @Test
    fun `SMART_AD_COUNTDOWN mode never auto-scrolls episodes even when Replay cue appears`() {
        val sm = AdCountdownStateMachine()
        val d = sm.onObservation(
            ScreenObservation(5_000L, tiktokPkg, listOf("CDrama Ep 3", "Replay"), "Accessibility"),
            settings.copy(detectionMode = DetectionMode.SMART_AD_COUNTDOWN)
        )
        assertEquals(EnginePhase.WATCHING, d.phase)
        assertEquals(EngineAction.NONE, d.action)
    }

    @Test
    fun `ADS_AND_EPISODES holds on locked paywall screen and prioritizes ads over episodes`() {
        val sm = AdCountdownStateMachine()
        val epSettings = settings.copy(detectionMode = DetectionMode.ADS_AND_EPISODES)

        // Locked episode with coins prompt -> USER_INTERACTING hold, never swipes
        val held = sm.onObservation(
            ScreenObservation(2_000L, tiktokPkg, listOf("Episode 12", "Unlock with coins", "Next Episode"), "Accessibility"),
            epSettings
        )
        assertEquals(EnginePhase.USER_INTERACTING, held.phase)
        assertEquals(EngineAction.NONE, held.action)

        // Actual ad countdown still takes precedence
        val adStart = sm.onObservation(
            ScreenObservation(4_000L, tiktokPkg, listOf("Sponsored", "5s"), "Accessibility"),
            epSettings
        )
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, adStart.phase)
        assertEquals(5, adStart.remainingSeconds)
    }

    @Test
    fun `manual scroll during episode settling aborts pending auto-next swipe`() {
        val sm = AdCountdownStateMachine()
        val epSettings = settings.copy(detectionMode = DetectionMode.ADS_AND_EPISODES)

        val settling = sm.onObservation(
            ScreenObservation(5_000L, tiktokPkg, listOf("CDrama Ep 4", "Replay"), "Accessibility"),
            epSettings
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)

        val aborted = sm.onObservation(
            ScreenObservation(5_600L, tiktokPkg, listOf("CDrama Ep 5"), "Accessibility", userScrolledSinceLastScan = true),
            epSettings
        )
        assertEquals(EnginePhase.WATCHING, aborted.phase)
        assertEquals(EngineAction.NONE, aborted.action)
    }

    @Test
    fun `TikTok sidebar Read or add comments button does not false-trigger Comments open hold`() {
        val sm = AdCountdownStateMachine()
        val epSettings = settings.copy(detectionMode = DetectionMode.ADS_AND_EPISODES, autoPauseWhileInteracting = true)

        val d = sm.onObservation(
            ScreenObservation(
                timestampMs = 2_000L,
                packageName = tiktokPkg,
                texts = listOf(
                    "Follow BrokenTaleDrama",
                    "Like video. 247 likes",
                    "Read or add comments. 1 comments",
                    "Add to Favorites. 12 favorites",
                    "Share video. 1 shares",
                    "Episode 20 | 20"
                ),
                source = "Accessibility"
            ),
            epSettings
        )
        assertEquals(EnginePhase.WATCHING, d.phase)
    }

    @Test
    fun `visualTargetMatch taps exact coordinates, tags VISUAL_TARGET, and obeys guards and Tap-Only`() {
        val sm = AdCountdownStateMachine()
        val dummyTpl = ByteArray(24 * 24) { 100 }
        val tapRule = VisualTargetRule(
            id = "vis_x_1",
            label = "Top-right X",
            packageName = tiktokPkg,
            action = VisualTargetAction.TAP_TARGET,
            centerXFrac = 0.90f,
            centerYFrac = 0.08f,
            boxWidthFrac = 0.10f,
            boxHeightFrac = 0.05f,
            lumaTemplate = dummyTpl,
            edgeTemplate = dummyTpl
        )
        val match = VisualMatchResult(tapRule, matchedXFrac = 0.90f, matchedYFrac = 0.08f, score = 0.91f)

        // Blocked while keyboard is open
        val held = sm.onObservation(
            ScreenObservation(
                timestampMs = 1_000L,
                packageName = tiktokPkg,
                texts = emptyList(),
                source = "VisualTarget",
                isKeyboardVisible = true,
                visualTargetMatch = match,
                screenWidthPx = 1000,
                screenHeightPx = 2000
            ),
            settings
        )
        assertEquals(EnginePhase.USER_INTERACTING, held.phase)
        assertEquals(EngineAction.NONE, held.action)

        // When clear -> settles 220ms -> taps (900, 160) with VISUAL_TARGET
        val settling = sm.onObservation(
            ScreenObservation(
                timestampMs = 2_000L,
                packageName = tiktokPkg,
                texts = emptyList(),
                source = "VisualTarget",
                visualTargetMatch = match,
                screenWidthPx = 1000,
                screenHeightPx = 2000
            ),
            settings
        )
        assertEquals(EnginePhase.SETTLING, settling.phase)

        val tapped = sm.onObservation(
            ScreenObservation(
                timestampMs = 2_300L,
                packageName = tiktokPkg,
                texts = emptyList(),
                source = "Accessibility",
                screenWidthPx = 1000,
                screenHeightPx = 2000
            ),
            settings
        )
        assertEquals(EngineAction.TAP_TARGET, tapped.action)
        assertEquals(SkipTriggerType.VISUAL_TARGET, tapped.triggerType)
        assertEquals("vis_x_1", tapped.matchedVisualTargetId)
        assertEquals(900, tapped.tapTarget?.centerX)
        assertEquals(160, tapped.tapTarget?.centerY)
    }

    @Test
    fun `manual hand wave resets active ad countdown and prevents duplicate auto-swipe`() {
        val sm = AdCountdownStateMachine()
        val settings = CheroSettings(
            monitoringEnabled = true,
            postCountdownDelayMs = 200L,
            swipeCooldownMs = 3000L
        )

        // Start a 3s -> 1s ad countdown
        val d1 = sm.onObservation(
            ScreenObservation(1_000L, tiktokPkg, listOf("Sponsored", "3s"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d1.phase)
        val d2 = sm.onObservation(
            ScreenObservation(2_000L, tiktokPkg, listOf("Sponsored", "1s"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.COUNTDOWN_ACTIVE, d2.phase)

        // User waves hand manually before timer finishes
        sm.onManualWaveSwipe(nowMs = 2_400L, cooldownMs = 1_500L)

        // Timer disappears on next observation (new video) -> must stay in cooldown, NOT swipe again
        val afterWave = sm.onObservation(
            ScreenObservation(2_700L, tiktokPkg, listOf("For You"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.COOLDOWN, afterWave.phase)
        assertEquals(EngineAction.NONE, afterWave.action)

        // Once brief cooldown passes, resumes watching cleanly
        val watching = sm.onObservation(
            ScreenObservation(4_000L, tiktokPkg, listOf("For You"), "Accessibility"),
            settings
        )
        assertEquals(EnginePhase.WATCHING, watching.phase)
        assertEquals(EngineAction.NONE, watching.action)
    }
}
