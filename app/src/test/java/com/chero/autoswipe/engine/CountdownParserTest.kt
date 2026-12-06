package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CheroSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownParserTest {

    private val defaults = CheroSettings()

    @Test
    fun `parses swipe up in 5s as countdown and NOT ready cue`() {
        val signals = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "Swipe up in 5s", "Learn more"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )

        assertEquals(5, signals.countdownSeconds)
        assertTrue(signals.isExplicitCountdownPhrase)
        assertTrue(signals.hasAdIndicator)
        assertNull("Should not treat 'Swipe up in 5s' as ready yet", signals.readyCue)
    }

    @Test
    fun `parses swipe up to continue as high confidence ready cue`() {
        val signals = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "Swipe up to continue"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )

        assertNull(signals.countdownSeconds)
        assertNotNull(signals.readyCue)
        assertTrue(signals.isHighConfidenceReadyCue)
    }

    @Test
    fun `parses standalone seconds badge with ad context`() {
        val signals = CountdownParser.parse(
            rawTexts = listOf("Ad", "15s", "Install now"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )

        assertEquals(15, signals.countdownSeconds)
        assertTrue(signals.hasAdIndicator)
    }

    @Test
    fun `parses mm ss clock badge`() {
        val signals = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "00:09"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )

        assertEquals(9, signals.countdownSeconds)
        assertTrue(signals.hasAdIndicator)
    }

    @Test
    fun `does not treat regular cdrama episode text as ad or countdown`() {
        val signals = CountdownParser.parse(
            rawTexts = listOf(
                "@cdramalover",
                "CEO Secret Marriage Episode 15 Part 2 #cdrama #shortdrama",
                "12.4K",
                "428",
                "Original sound"
            ),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )

        assertNull(signals.countdownSeconds)
        assertFalse(signals.hasAdIndicator)
        assertNull(signals.readyCue)
        assertNull(signals.strictInstantAdBadge)
    }

    @Test
    fun `matches strict instant ad badge for Sponsored and Ad`() {
        val sponsored = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "Shop now", "Brand X"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            source = "Accessibility"
        )
        assertEquals("Sponsored", sponsored.strictInstantAdBadge)

        val adBadge = CountdownParser.parse(
            rawTexts = listOf("Ad", "Brand Y"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            source = "Accessibility"
        )
        assertEquals("Ad", adBadge.strictInstantAdBadge)
    }

    @Test
    fun `does not trigger strict instant badge on TikTok Shop CTA or long drama caption`() {
        val shopDrama = CountdownParser.parse(
            rawTexts = listOf(
                "@cdramahub",
                "Shop now",
                "Learn more",
                "This sponsored drama episode has a huge plot twist in Episode 12"
            ),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            source = "Accessibility"
        )
        assertNull(
            "CDrama video with Shop CTA or long caption must NOT match strict instant ad badge",
            shopDrama.strictInstantAdBadge
        )
    }

    @Test
    fun `enforces OCR short-token safety for 2-letter ad badge`() {
        val noisyLowercaseOcr = CountdownParser.parse(
            rawTexts = listOf("ad", "he had a plan"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            source = "OCR"
        )
        assertNull("Lowercase OCR fragment 'ad' should be ignored", noisyLowercaseOcr.strictInstantAdBadge)

        val exactCapitalizedOcr = CountdownParser.parse(
            rawTexts = listOf("Ad"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            source = "OCR"
        )
        assertEquals("Ad", exactCapitalizedOcr.strictInstantAdBadge)

        val sponsoredOcr = CountdownParser.parse(
            rawTexts = listOf("Sponsored"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            source = "OCR"
        )
        assertEquals("Sponsored", sponsoredOcr.strictInstantAdBadge)
    }

    @Test
    fun `matches clickable skip ad button and ignores Skip in 3s countdown button`() {
        val countdownButton = ScreenNodeInfo(
            text = "Skip in 3s",
            viewId = "com.ss.android.ugc.trill:id/skip_btn",
            isClickable = true,
            centerX = 920,
            centerY = 140,
            width = 160,
            height = 64
        )
        val duringCountdown = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "Skip in 3s"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            nodes = listOf(countdownButton),
            skipButtonKeywords = defaults.skipButtonKeywords
        )
        assertNull("Must NOT tap button while countdown is still running", duringCountdown.clickableSkipTarget)
        assertEquals(3, duringCountdown.countdownSeconds)

        val readySkipButton = ScreenNodeInfo(
            text = "Skip ad",
            viewId = "com.ss.android.ugc.trill:id/skip_btn",
            isClickable = true,
            centerX = 920,
            centerY = 140,
            width = 160,
            height = 64
        )
        val readySignals = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "Skip ad"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            nodes = listOf(readySkipButton),
            skipButtonKeywords = defaults.skipButtonKeywords
        )
        assertEquals(readySkipButton, readySignals.clickableSkipTarget)
        assertTrue(readySignals.isHighConfidenceSkipTarget)
    }

    @Test
    fun `matches GKD style id rule even for icon-only close button`() {
        val iconClose = ScreenNodeInfo(
            text = "",
            viewId = "com.ss.android.ugc.trill:id/custom_reward_x",
            isClickable = true,
            centerX = 980,
            centerY = 120,
            width = 72,
            height = 72
        )
        val signals = CountdownParser.parse(
            rawTexts = listOf("Reward granted"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            nodes = listOf(iconClose),
            skipButtonKeywords = listOf("id:custom_reward_x") + defaults.skipButtonKeywords
        )
        assertEquals(iconClose, signals.clickableSkipTarget)
        assertTrue(signals.isHighConfidenceSkipTarget)
    }

    @Test
    fun `matches Unicode regional ad badges and skip buttons across CJK, Thai, and Vietnamese`() {
        val zhSignals = CountdownParser.parse(
            rawTexts = listOf("广告", "跳过广告"),
            adKeywords = listOf("广告"),
            readyKeywords = listOf("上滑继续"),
            instantAdBadges = listOf("广告"),
            source = "OCR",
            nodes = listOf(
                ScreenNodeInfo(
                    text = "跳过广告",
                    isClickable = true,
                    centerX = 900,
                    centerY = 120,
                    width = 160,
                    height = 60
                )
            ),
            skipButtonKeywords = listOf("跳过广告")
        )
        assertEquals("广告", zhSignals.strictInstantAdBadge)
        assertNotNull(zhSignals.clickableSkipTarget)

        val thSignals = CountdownParser.parse(
            rawTexts = listOf("โฆษณา", "ปัดขึ้นเพื่อดูต่อ"),
            adKeywords = listOf("โฆษณา"),
            readyKeywords = listOf("ปัดขึ้นเพื่อดูต่อ"),
            instantAdBadges = listOf("โฆษณา"),
            source = "Accessibility"
        )
        assertEquals("โฆษณา", thSignals.strictInstantAdBadge)
        assertNotNull(thSignals.readyCue)

        val viSignals = CountdownParser.parse(
            rawTexts = listOf("Quảng cáo", "Vuốt lên để tiếp tục"),
            adKeywords = listOf("quảng cáo"),
            readyKeywords = listOf("vuốt lên để tiếp tục"),
            instantAdBadges = listOf("quảng cáo"),
            source = "Accessibility"
        )
        assertEquals("Quảng cáo", viSignals.strictInstantAdBadge)
        assertNotNull(viSignals.readyCue)
    }

    @Test
    fun `matches never-skip exclusion words and detects interaction sheets without false positives`() {
        val protectedSignals = CountdownParser.parse(
            rawTexts = listOf("Sponsored", "My Favorite CDrama Ep 10"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords,
            instantAdBadges = defaults.instantAdBadges,
            neverSkipKeywords = listOf("favorite cdrama")
        )
        assertEquals("favorite cdrama", protectedSignals.matchedNeverSkipKeyword)

        val commentOpen = CountdownParser.parse(
            rawTexts = listOf("Add comment...", "128 comments"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )
        assertEquals("Comments open", commentOpen.interactionReason)

        val normalVideo = CountdownParser.parse(
            rawTexts = listOf("@cdrama", "Episode 10", "Comment", "Share", "12.4K"),
            adKeywords = defaults.adKeywords,
            readyKeywords = defaults.readyKeywords
        )
        assertNull("Normal feed icons must not trigger interaction sheet hold", normalVideo.interactionReason)
    }
}
