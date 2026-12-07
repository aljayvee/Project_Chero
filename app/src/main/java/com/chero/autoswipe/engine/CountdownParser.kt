package com.chero.autoswipe.engine

import java.util.concurrent.ConcurrentHashMap

data class ScreenNodeInfo(
    val text: String,
    val viewId: String? = null,
    val isClickable: Boolean = false,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val className: String? = null,
    val progressFraction: Float? = null
) {
    val hasValidBounds: Boolean
        get() = width > 0 && height > 0 && centerX > 0 && centerY > 0
}

data class ParsedScreenSignals(
    val countdownSeconds: Int? = null,
    val countdownRawText: String? = null,
    val isExplicitCountdownPhrase: Boolean = false,
    val hasAdIndicator: Boolean = false,
    val matchedAdKeyword: String? = null,
    val strictInstantAdBadge: String? = null,
    val readyCue: String? = null,
    val isHighConfidenceReadyCue: Boolean = false,
    val clickableSkipTarget: ScreenNodeInfo? = null,
    val isHighConfidenceSkipTarget: Boolean = false,
    val matchedNeverSkipKeyword: String? = null,
    val interactionReason: String? = null,
    val playbackProgressFraction: Float? = null,
    val playbackDurationSec: Int? = null,
    val episodeEndCue: String? = null,
    val clickableNextEpisodeTarget: ScreenNodeInfo? = null,
    val paywallReason: String? = null,
    val hasManualPauseIndicator: Boolean = false,
    val isVerticalShortFeed: Boolean = false,
    val clickableContinuityTarget: ScreenNodeInfo? = null,
    val continuityTargetLabel: String? = null,
    val continuityIsPromoDismiss: Boolean = false,
    val hasActiveVideoAd: Boolean = false,
    /** Mid-roll / overlay ad inside a Reel or video that auto-resumes when finished (never swipe). */
    val isInStreamAd: Boolean = false,
    /** Episode number shown on screen ("Ep 12", "Episode 12", "第12集"), used to notice app auto-scroll. */
    val episodeNumber: Int? = null,
    /** The app's own "next episode in 3s" / "Up next 5" autoplay countdown (never an ad timer). */
    val autoPlayNextCue: String? = null,
    val autoPlayNextSeconds: Int? = null
)

/**
 * Pure Kotlin parser that extracts ad context, countdown seconds, ready-to-swipe cues,
 * and clickable Skip/Close button targets from visible UI texts/nodes (Accessibility or OCR).
 */
object CountdownParser {

    // Cached word-boundary regexes so tight accessibility scan loops avoid per-frame regex compilation
    private val wordRegexCache = ConcurrentHashMap<String, Regex>()
    private val whitespaceRegex = Regex("\\s+")

    // High-confidence phrases clearly representing an ad countdown timer
    private val explicitCountdownPatterns = listOf(
        Regex("""(?:swipe\s*up|skip|continue|unlock|reward|next\s*episode|close)\s*(?:in|after)\s*(\d{1,3})\s*(?:s|sec|secs|seconds?)?\b""", RegexOption.IGNORE_CASE),
        Regex("""(?:watch|view)\s*(?:for\s*)?(\d{1,3})\s*(?:s|sec|secs|seconds?)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(\d{1,3})\s*(?:s|sec|secs|seconds?)\s*(?:left|remaining|to\s*skip|to\s*swipe|until)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:ad|sponsored)\s*[·•:\-|]?\s*(\d{1,3})\s*(?:s|sec|secs)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:ad|sponsored)\s*[·•:\-|]?\s*0?0:([0-5]\d)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:countdown|timer)\s*[:\-]?\s*(\d{1,3})\s*(?:s|sec)?\b""", RegexOption.IGNORE_CASE)
    )

    // Compact standalone timer badges like "15s", "5 s", "00:12", "0:09", "12 sec"
    private val standaloneSecondsPattern = Regex("""^(\d{1,3})\s*(?:s|sec|secs|seconds?)\.?$""", RegexOption.IGNORE_CASE)
    private val standaloneClockPattern = Regex("""^0?([0-2]):([0-5]\d)$""")
    private val inlineClockWithAdPattern = Regex("""^0?0:([0-5]\d)\s*(?:left|remaining)$""", RegexOption.IGNORE_CASE)

    // Navigation hints on Reels / Shorts feeds that contain "swipe up" but are NOT post-ad ready cues
    private val nonAdSwipeUpHintPhrases = listOf(
        "swipe up to see more",
        "swipe up for more",
        "reel. swipe up"
    )

    // Guard pattern: phrases like "Swipe up in 5s", "Skip in 3", "You can skip in 4" are NOT ready yet!
    private val futureCountdownGuard = Regex(
        """(?:\bin\s*\d{1,3}\s*(?:s|sec|secs|seconds?)?\b|\bafter\s*\d{1,3}\s*(?:s|sec|secs|seconds?)?\b|\b\d{1,3}\s*(?:s|sec|secs|seconds?)\s*(?:left|remaining)\b|\byou\s*can\s*skip\b|\bvideo\s*will\s*play\s*after\s*ad\b)""",
        RegexOption.IGNORE_CASE
    )
    private val bareCountdownDigitPattern = Regex("""^\d{1,2}\s*s?$""", RegexOption.IGNORE_CASE)

    // High-confidence standalone ready phrases that do not even need a prior countdown to confirm
    private val strongReadyPhrases = listOf(
        "swipe up to continue",
        "swipe up for next",
        "swipe up to watch",
        "you can swipe up",
        "swipe up now",
        "reward granted",
        "reward earned",
        "ad finished",
        "skip ad"
    )

    // High-confidence clickable skip button labels/IDs that unambiguously close an ad
    private val strongSkipButtonPhrases = listOf(
        "skip ad",
        "skip ads",
        "close ad",
        "skip video"
    )

    private val strongSkipViewIdTokens = listOf(
        "skip_ad",
        "ad_skip",
        "skip_ad_button",
        "skip_ad_button_container",
        "modern_skip_ad_text",
        "ad_skip_button",
        "player_skip_ad",
        "close_ad",
        "ad_close",
        "reward_close",
        "tt_video_ad_close"
    )

    // In-stream / mid-roll / overlay ad phrases inside a Reel or video (auto-resumes video when done)
    private val inStreamAdPhrases = listOf(
        "ad break",
        "ad starting",
        "ad will end",
        "your video will resume",
        "video will resume",
        "resumes after ad",
        "video will play after ad",
        "after this ad",
        "you can skip",
        "skip ad",
        "skip ads",
        "close ad"
    )

    // View ID tokens indicating an active video ad on YouTube or streaming players (used for Tap-Only ad state & auto-mute)
    private val activeVideoAdViewIdTokens = listOf(
        "ad_progress_text",
        "ad_badge",
        "ad_countdown",
        "ad_countdown_text",
        "skip_ad_button",
        "player_learn_more_button",
        "ad_cta_button",
        "ad_overlay"
    )

    // Hybrid-app view ID tokens identifying vertical Shorts / Reels feeds inside YouTube & Facebook
    private val youtubeShortsViewIdTokens = listOf(
        "reel_watch_fragment",
        "reel_recycler",
        "reel_player_page_container",
        "reel_dyn_remix",
        "reel_dyn_comment",
        "reel_progress_bar",
        "shorts_player"
    )

    private val facebookReelsViewIdTokens = listOf(
        "fb_shorts",
        "reels_viewer",
        "reel_viewer",
        "short_form_video"
    )

    // Unambiguous hands-free continuity buttons for Tap-Skip-Only streaming platforms
    private val continuityButtonPhrases = listOf(
        "skip intro",
        "skip opening",
        "skip op",
        "skip recap",
        "skip credits",
        "skip ending",
        "next episode",
        "next ep",
        "watch next",
        "play next",
        "continue watching"
    )

    private val continuityViewIdTokens = listOf(
        "skip_intro",
        "skip_opening",
        "skip_recap",
        "skip_credits",
        "next_episode",
        "btn_next_ep",
        "continue_watching"
    )

    // Context phrases for "Are you still watching?" dialogs
    private val stillWatchingContextPhrases = listOf(
        "still watching",
        "video paused",
        "continue watching?"
    )

    // Context phrases for promo/ad popup dismissal ("No thanks" / "Dismiss")
    private val promoDismissContextPhrases = listOf(
        "premium",
        "try youtube",
        "free trial",
        "trial",
        "sponsored",
        "advertisement",
        "vip",
        "upgrade"
    )

    private val promoDismissButtonLabels = listOf(
        "no thanks",
        "dismiss",
        "not now",
        "maybe later"
    )

    private val purchaseGuardTokens = listOf(
        "buy",
        "subscribe",
        "start",
        "join",
        "unlock",
        "pay",
        "purchase",
        "try free",
        "get premium"
    )

    // Interaction-sheet UI cues indicating comments drawer, search bar, share sheet, or profile page
    // Carefully scoped so standard feed icons ("Comment", "Share") never false-trigger.
    private val interactionSheetPhrases = listOf(
        "add comment",
        "add a comment",
        "write a comment",
        "say something nice",
        "be the first to comment",
        "view more replies",
        "reply to",
        "edit profile",
        "share profile",
        "search history",
        "recent searches",
        "clear search history",
        "send to",
        "copy link",
        "add to favorites",
        "mag-comment",
        "magdagdag ng komento",
        "tambah komentar",
        "tambahkan komentar",
        "thêm bình luận",
        "เพิ่มความคิดเห็น",
        "说点什么",
        "留下你的精彩评论",
        "añadir comentario",
        "agregar comentario"
    )

    private val interactionSheetViewIdTokens = listOf(
        "comment_input",
        "comment_edit",
        "comment_list",
        "comment_container",
        "comment_recycler",
        "search_edit",
        "search_input",
        "search_bar",
        "et_search",
        "share_panel",
        "profile_header"
    )

    // Playback progress clock format: "01:25 / 01:30", "00:45/01:12" or "0:12 of 0:45" (player content descriptions)
    private val playbackClockRatioPattern = Regex(
        """^(\d{1,2}):([0-5]\d)\s*(?:/|of)\s*(\d{1,2}):([0-5]\d)$""",
        RegexOption.IGNORE_CASE
    )
    private val embeddedClockRatioPattern = Regex(
        """(?<![\d:])\d{1,2}:[0-5]\d\s*(?:/|of)\s*\d{1,2}:[0-5]\d(?![\d:])""",
        RegexOption.IGNORE_CASE
    )
    private val percentProgressPattern = Regex("""^(\d{1,3}(?:[.,]\d+)?)\s*%$""")

    // The app's own autoplay countdown to the next episode: "Next episode in 3s", "Up next in 5",
    // "Autoplay in 3", "Playing next in 4s". These mean the app auto-scrolls by itself.
    private val autoPlayCountdownPattern = Regex(
        """(?:up\s*next|auto-?\s*play(?:ing)?(?:\s*next)?|playing\s*next|plays?\s*next|starting\s*next|next\s*episode(?:\s*(?:starts?|plays?|will\s*(?:start|play)))?)\s*(?:episode\s*)?(?:in|after)\s*(\d{1,2})\s*(?:s|sec|secs|seconds?)?(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )

    // Number-less autoplay labels; a standalone "3s" badge next to one is the autoplay timer
    private val autoPlayLabelPhrases = listOf(
        "up next",
        "autoplay",
        "auto-play",
        "auto play",
        "playing next",
        "next episode starts",
        "next episode will play",
        "starting next episode"
    )

    // Words that make a "next episode in 5s" line part of an ad / reward flow instead of autoplay
    private val autoPlayAdGuardTokens = listOf("ad", "ads", "reward", "unlock", "sponsored", "skip", "swipe", "watch")

    // "Ep 12", "EP.12", "Episode 12", "Episodio 12", "Tập 12", "第12集", "第12话"
    private val episodeNumberPatterns = listOf(
        Regex("""(?<![\p{L}\p{N}])(?:ep|eps|episode|episodio|épisode|tập|ตอนที่)\s*[.:#\-]?\s*(\d{1,4})(?![\p{N}])""", RegexOption.IGNORE_CASE),
        Regex("""第\s*(\d{1,4})\s*[集话話]""")
    )

    // View IDs of player progress bars / scrubbers whose RangeInfo is worth reading even when the
    // view is a custom class rather than a SeekBar / ProgressBar (e.g. YouTube's reel_progress_bar)
    private val playbackProgressViewIdTokens = listOf(
        "progress_bar",
        "progressbar",
        "seek_bar",
        "seekbar",
        "scrubber",
        "time_bar",
        "timebar",
        "playback_progress"
    )

    // High-confidence clickable Next Episode button view ID tokens
    private val nextEpisodeViewIdTokens = listOf(
        "next_episode",
        "btn_next_ep",
        "next_ep",
        "watch_next",
        "play_next"
    )

    // Clickable labels that represent tapping into the next episode (vs replay/swipe cues)
    private val nextEpisodeTapTokens = listOf(
        "next episode",
        "next ep",
        "watch next",
        "play next"
    )

    // Paywall / coin-unlock / VIP gate cues that must hold auto-advance so Chero never buys or loops
    private val paywallPhrases = listOf(
        "unlock episode",
        "unlock next episode",
        "unlock with coins",
        "unlock this episode",
        "unlock now",
        "watch ad to unlock",
        "buy coins",
        "top up",
        "recharge",
        "vip only",
        "get vip",
        "join vip",
        "become vip",
        "subscribe to unlock",
        "coins required",
        "insufficient coins",
        "episode locked",
        "locked episode",
        "pay to watch"
    )

    // Manual pause overlay cues (distinct from end-of-episode "Replay" / "Watch again")
    private val manualPausePhrases = listOf(
        "paused",
        "tap to play",
        "tap to resume"
    )

    private val manualPauseViewIdTokens = listOf(
        "iv_play",
        "play_icon",
        "pause_icon",
        "video_pause",
        "btn_resume_play"
    )

    private const val MAX_AD_COUNTDOWN_SECONDS = 120

    private fun wordBoundaryRegex(token: String): Regex {
        return wordRegexCache.computeIfAbsent(token) {
            Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""")
        }
    }

    private fun hasNonSpacedScript(token: String): Boolean {
        return token.any { ch ->
            val block = Character.UnicodeBlock.of(ch)
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
                block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
                block == Character.UnicodeBlock.HIRAGANA ||
                block == Character.UnicodeBlock.KATAKANA ||
                block == Character.UnicodeBlock.THAI ||
                block == Character.UnicodeBlock.LAO ||
                block == Character.UnicodeBlock.KHMER ||
                block == Character.UnicodeBlock.MYANMAR
        }
    }

    private fun isCasedScriptChar(ch: Char): Boolean {
        return ch.uppercaseChar() != ch.lowercaseChar()
    }

    fun parse(
        rawTexts: List<String>,
        adKeywords: List<String>,
        readyKeywords: List<String>,
        instantAdBadges: List<String> = emptyList(),
        source: String = "Accessibility",
        nodes: List<ScreenNodeInfo> = emptyList(),
        skipButtonKeywords: List<String> = emptyList(),
        neverSkipKeywords: List<String> = emptyList(),
        episodeEndKeywords: List<String> = emptyList()
    ): ParsedScreenSignals {
        val cleanedTexts = rawTexts
            .map { it.trim().replace(whitespaceRegex, " ") }
            .filter { it.isNotEmpty() }

        var matchedAd: String? = null
        var matchedStrictInstantBadge: String? = null
        var bestExplicitSeconds: Int? = null
        var bestExplicitRaw: String? = null
        var bestStandaloneSeconds: Int? = null
        var bestStandaloneRaw: String? = null
        var matchedReadyCue: String? = null
        var highConfidenceReady = false
        var matchedNeverSkip: String? = null
        var matchedPaywall: String? = null
        var matchedEpisodeEndCue: String? = null
        var clockProgressFraction: Float? = null
        var clockDurationSec: Int? = null
        var manualPauseDetected = false
        var matchedAutoPlayCue: String? = null
        var matchedAutoPlaySeconds: Int? = null
        var sawAutoPlayLabel = false
        var autoPlayLabelText: String? = null
        var episodeNumber: Int? = null

        for (text in cleanedTexts) {
            val lower = text.lowercase()

            // 0. Check Never-Skip exclusion words first (protects series titles, creators, tags)
            if (matchedNeverSkip == null && neverSkipKeywords.isNotEmpty()) {
                matchedNeverSkip = findNeverSkipKeyword(lower, neverSkipKeywords)
            }

            // 0b. Check Paywall / Coin-unlock / VIP screens
            if (matchedPaywall == null && text.length <= 64) {
                matchedPaywall = paywallPhrases.firstOrNull { lower.contains(it) }
            }

            // 0c. Check playback progress clock like "01:25 / 01:30"
            if (clockProgressFraction == null && text.length <= 20) {
                val ratio = extractPlaybackClockRatio(text)
                if (ratio != null) {
                    clockProgressFraction = ratio.first
                    clockDurationSec = ratio.second
                }
            }

            // 0d. Check manual pause indicators
            if (!manualPauseDetected && text.length <= 28) {
                if (lower == "play" || manualPausePhrases.any { lower == it || lower.contains(it) }) {
                    manualPauseDetected = true
                }
            }

            // 1. Check ad indicators (ignore long captions > 80 chars for tiny tokens like "ad")
            if (matchedAd == null) {
                matchedAd = findAdKeyword(lower, adKeywords)
            }

            // 1b. Check strict instant-skip ad badges (used for fast no-countdown ad swipes)
            if (matchedStrictInstantBadge == null && instantAdBadges.isNotEmpty()) {
                matchedStrictInstantBadge = findStrictInstantBadge(text, lower, instantAdBadges, source)
            }

            // 1c. The app's own autoplay countdown ("Next episode in 3s"): never an ad timer
            var isAutoPlayText = false
            if (text.length <= 60) {
                val autoPlaySec = extractAutoPlayCountdown(lower)
                if (autoPlaySec != null) {
                    isAutoPlayText = true
                    if (matchedAutoPlayCue == null) {
                        matchedAutoPlayCue = text
                        matchedAutoPlaySeconds = autoPlaySec
                    }
                } else if (!sawAutoPlayLabel && autoPlayLabelPhrases.any { lower.contains(it) } &&
                    autoPlayAdGuardTokens.none { wordBoundaryRegex(it).containsMatchIn(lower) }
                ) {
                    sawAutoPlayLabel = true
                    autoPlayLabelText = text
                }
            }

            // 1d. Episode number ("Ep 12") from short labels, not long captions
            if (episodeNumber == null && text.length <= 40) {
                episodeNumber = extractEpisodeNumber(text)
            }

            // 2. Check explicit countdown phrases
            if (bestExplicitSeconds == null && text.length <= 90 && !isAutoPlayText) {
                val explicit = extractExplicitCountdown(text)
                if (explicit != null) {
                    bestExplicitSeconds = explicit
                    bestExplicitRaw = text
                }
            }

            // 3. Check compact standalone timer badges (e.g., "15s", "0:08")
            if (bestStandaloneSeconds == null && text.length <= 20) {
                val standalone = extractStandaloneCountdown(text)
                if (standalone != null) {
                    bestStandaloneSeconds = standalone
                    bestStandaloneRaw = text
                }
            }

            // 4. Check ready-to-swipe cues (strictly skipping strings that still say "in 5s" or Reels nav hints)
            if (matchedReadyCue == null && text.length <= 70 &&
                !futureCountdownGuard.containsMatchIn(lower) &&
                nonAdSwipeUpHintPhrases.none { lower.contains(it) }
            ) {
                val ready = findReadyKeyword(lower, readyKeywords)
                if (ready != null) {
                    matchedReadyCue = text
                    highConfidenceReady = strongReadyPhrases.any { lower.contains(it) }
                }
            }

            // 5. Check explicit episode-end cues ("Replay", "Watch again", "Next episode")
            if (matchedEpisodeEndCue == null && episodeEndKeywords.isNotEmpty() && text.length <= 32 &&
                !futureCountdownGuard.containsMatchIn(lower)
            ) {
                val epCue = findEpisodeEndKeyword(lower, episodeEndKeywords)
                if (epCue != null) {
                    matchedEpisodeEndCue = text
                }
            }
        }

        // A bare "3s" badge beside an "Up next" / "Autoplay" label (and no ad words) is the app's
        // autoplay timer, not an ad countdown
        if (matchedAutoPlayCue == null && sawAutoPlayLabel && bestExplicitSeconds == null &&
            bestStandaloneSeconds != null && matchedAd == null && matchedStrictInstantBadge == null
        ) {
            matchedAutoPlayCue = autoPlayLabelText
            matchedAutoPlaySeconds = bestStandaloneSeconds
            bestStandaloneSeconds = null
            bestStandaloneRaw = null
        }

        val finalSeconds = bestExplicitSeconds ?: bestStandaloneSeconds
        val finalRaw = if (bestExplicitSeconds != null) bestExplicitRaw else bestStandaloneRaw
        val isExplicit = bestExplicitSeconds != null

        val (skipTarget, highConfSkip) = if (nodes.isNotEmpty() && skipButtonKeywords.isNotEmpty()) {
            findClickableSkipTarget(nodes, skipButtonKeywords)
        } else {
            null to false
        }

        val nextEpisodeTarget = if (nodes.isNotEmpty() && episodeEndKeywords.isNotEmpty()) {
            findClickableNextEpisodeTarget(nodes, episodeEndKeywords)
        } else {
            null
        }

        val seekBarProgress = extractSeekBarProgress(nodes)
        val finalProgress = seekBarProgress ?: clockProgressFraction

        if (!manualPauseDetected && !source.equals("OCR", ignoreCase = true)) {
            manualPauseDetected = detectManualPauseNode(nodes)
        }

        val interactionReason = if (!source.equals("OCR", ignoreCase = true)) {
            detectInteractionSheet(cleanedTexts, nodes)
        } else {
            null
        }

        val verticalShortFeed = if (!source.equals("OCR", ignoreCase = true)) {
            detectVerticalShortFeed(nodes, cleanedTexts)
        } else {
            false
        }

        val activeVideoAdNode = detectActiveVideoAdNode(nodes, cleanedTexts)
        val hasAd = matchedAd != null || matchedStrictInstantBadge != null || isExplicit || activeVideoAdNode

        val hasBareAdBadge = matchedStrictInstantBadge?.trim()?.equals("ad", ignoreCase = true) == true
        val hasInStreamPhrase = cleanedTexts.any { text ->
            if (text.length > 80) return@any false
            val lower = text.lowercase()
            inStreamAdPhrases.any { lower.contains(it) }
        }
        val isInStreamAd = activeVideoAdNode || hasBareAdBadge || hasInStreamPhrase

        val continuityResult = if (nodes.isNotEmpty() && !source.equals("OCR", ignoreCase = true)) {
            findTapOnlyContinuityTarget(cleanedTexts, nodes, hasAdContext = hasAd)
        } else {
            null
        }

        return ParsedScreenSignals(
            countdownSeconds = finalSeconds,
            countdownRawText = finalRaw,
            isExplicitCountdownPhrase = isExplicit,
            hasAdIndicator = hasAd,
            matchedAdKeyword = matchedAd ?: matchedStrictInstantBadge,
            strictInstantAdBadge = matchedStrictInstantBadge,
            readyCue = matchedReadyCue,
            isHighConfidenceReadyCue = highConfidenceReady,
            clickableSkipTarget = skipTarget,
            isHighConfidenceSkipTarget = highConfSkip,
            matchedNeverSkipKeyword = matchedNeverSkip,
            interactionReason = interactionReason,
            playbackProgressFraction = finalProgress,
            playbackDurationSec = clockDurationSec,
            episodeEndCue = matchedEpisodeEndCue,
            clickableNextEpisodeTarget = nextEpisodeTarget,
            paywallReason = matchedPaywall,
            hasManualPauseIndicator = manualPauseDetected && matchedEpisodeEndCue == null && nextEpisodeTarget == null,
            isVerticalShortFeed = verticalShortFeed,
            clickableContinuityTarget = continuityResult?.first,
            continuityTargetLabel = continuityResult?.second,
            continuityIsPromoDismiss = continuityResult?.third ?: false,
            hasActiveVideoAd = activeVideoAdNode || matchedStrictInstantBadge != null || isExplicit,
            isInStreamAd = isInStreamAd,
            episodeNumber = episodeNumber,
            autoPlayNextCue = matchedAutoPlayCue,
            autoPlayNextSeconds = matchedAutoPlaySeconds
        )
    }

    /** Seconds from the app's own "Next episode in 3s" autoplay line, or null (also for ad / reward lines). */
    private fun extractAutoPlayCountdown(lowerText: String): Int? {
        val m = autoPlayCountdownPattern.find(lowerText) ?: return null
        if (autoPlayAdGuardTokens.any { wordBoundaryRegex(it).containsMatchIn(lowerText) }) return null
        val sec = m.groupValues[1].toIntOrNull() ?: return null
        return if (sec in 0..30) sec else null
    }

    /** Episode number from a short label like "Ep 12", "EP.12", "Episode 12 | 80" or "第12集". */
    fun extractEpisodeNumber(text: String): Int? {
        for (pattern in episodeNumberPatterns) {
            val n = pattern.find(text)?.groupValues?.get(1)?.toIntOrNull()
            if (n != null && n in 1..9999) return n
        }
        return null
    }

    fun detectInteractionSheet(
        cleanedTexts: List<String>,
        nodes: List<ScreenNodeInfo>
    ): String? {
        for (node in nodes) {
            val lowerId = node.viewId?.trim()?.lowercase().orEmpty()
            if (lowerId.isNotEmpty()) {
                val matchedId = interactionSheetViewIdTokens.firstOrNull { lowerId.contains(it) }
                if (matchedId != null) {
                    return when {
                        matchedId.contains("comment") -> "Comments open"
                        matchedId.contains("search") -> "Search open"
                        matchedId.contains("profile") -> "Profile open"
                        matchedId.contains("share") -> "Share sheet open"
                        else -> "Interacting"
                    }
                }
            }
        }

        for (text in cleanedTexts) {
            if (text.length > 48) continue
            val lower = text.lowercase()
            // Never mistake TikTok's always-visible feed sidebar buttons
            // (e.g. "Read or add comments. 1 comments", "Add to Favorites. 5 favorites") for an open sheet
            if (lower.startsWith("read or add comment") || lower.contains("read or add comments")) continue
            if (lower.startsWith("add to favorites.") && lower.length > "add to favorites".length) continue
            val matchedPhrase = interactionSheetPhrases.firstOrNull { lower.contains(it) }
            if (matchedPhrase != null) {
                return when {
                    matchedPhrase.contains("comment") || matchedPhrase.contains("komento") ||
                        matchedPhrase.contains("komentar") || matchedPhrase.contains("bình luận") ||
                        matchedPhrase.contains("ความคิดเห็น") || matchedPhrase.contains("评论") ||
                        matchedPhrase.contains("说点什么") || matchedPhrase.contains("comentario") ||
                        matchedPhrase.contains("reply") || matchedPhrase.contains("replies") ||
                        matchedPhrase.contains("say something") -> "Comments open"
                    matchedPhrase.contains("profile") -> "Profile open"
                    matchedPhrase.contains("search") -> "Search open"
                    else -> "Share sheet open"
                }
            }
        }
        return null
    }

    private fun findNeverSkipKeyword(lowerText: String, neverSkipKeywords: List<String>): String? {
        for (rawKeyword in neverSkipKeywords) {
            val kw = rawKeyword.trim().lowercase()
            if (kw.isEmpty()) continue
            val matched = when {
                hasNonSpacedScript(kw) -> lowerText.contains(kw)
                kw.length <= 3 -> wordBoundaryRegex(kw).containsMatchIn(lowerText)
                else -> lowerText.contains(kw)
            }
            if (matched) return kw
        }
        return null
    }

    /**
     * Finds a clickable Skip/Close button node from the extracted accessibility tree.
     * Supports both label keywords ("skip ad", "close") and explicit View ID rules ("id:tt_skip").
     * Strictly skips any node still showing a future countdown ("Skip in 3s").
     */
    private fun findClickableSkipTarget(
        nodes: List<ScreenNodeInfo>,
        skipButtonKeywords: List<String>
    ): Pair<ScreenNodeInfo?, Boolean> {
        var fallbackTarget: ScreenNodeInfo? = null

        for (node in nodes) {
            if (!node.isClickable || !node.hasValidBounds) continue
            val cleanText = node.text.trim().replace(whitespaceRegex, " ")
            val lowerText = cleanText.lowercase()
            val lowerViewId = node.viewId?.trim()?.lowercase().orEmpty()

            // Never tap a button that still says "Skip in 3s", "You can skip in 4", or bare countdown "5"
            if (lowerText.isNotEmpty() &&
                (futureCountdownGuard.containsMatchIn(lowerText) || bareCountdownDigitPattern.matches(lowerText))
            ) {
                continue
            }
            // Ignore long captions or multi-sentence text even if wrapped in a clickable container
            if (cleanText.length > 32) continue

            // Check explicit GKD-style view-id rules ("id:some_view_id")
            for (rawRule in skipButtonKeywords) {
                val rule = rawRule.trim().lowercase()
                if (rule.startsWith("id:")) {
                    val idToken = rule.removePrefix("id:").trim()
                    if (idToken.isNotEmpty() && lowerViewId.contains(idToken)) {
                        return node to true
                    }
                }
            }

            // Built-in unmistakable ad-close View IDs (even if the button is an icon-only '×')
            if (lowerViewId.isNotEmpty() && strongSkipViewIdTokens.any { lowerViewId.contains(it) }) {
                return node to true
            }

            if (lowerText.isEmpty()) continue

            for (rawRule in skipButtonKeywords) {
                val rule = rawRule.trim().lowercase()
                if (rule.isEmpty() || rule.startsWith("id:")) continue

                val matched = when {
                    hasNonSpacedScript(rule) -> lowerText.length <= 24 && lowerText.contains(rule)
                    rule.length <= 5 -> lowerText.length <= 20 && wordBoundaryRegex(rule).containsMatchIn(lowerText)
                    else -> lowerText.contains(rule)
                }

                if (matched) {
                    val isHighConfidence = strongSkipButtonPhrases.any { lowerText.contains(it) }
                    if (isHighConfidence) {
                        return node to true
                    }
                    if (fallbackTarget == null) {
                        fallbackTarget = node
                    }
                }
            }
        }

        return fallbackTarget to false
    }

    /**
     * Strictly matches short ad badge labels (e.g. "Sponsored", "Ad", "Advertisement", "Promoted")
     * while avoiding drama captions, TikTok Shop links, and noisy OCR subtitle fragments.
     */
    private fun findStrictInstantBadge(
        originalText: String,
        lowerText: String,
        instantAdBadges: List<String>,
        source: String
    ): String? {
        if (lowerText.length > 28) return null
        val isOcr = source.equals("OCR", ignoreCase = true)

        for (rawBadge in instantAdBadges) {
            val badge = rawBadge.trim().lowercase()
            if (badge.isEmpty()) continue

            val nonSpaced = hasNonSpacedScript(badge)
            if (nonSpaced) {
                if (lowerText.length <= 16 && lowerText.contains(badge)) {
                    return originalText
                }
            } else if (badge.length <= 3) {
                if (isOcr) {
                    // Extra OCR safety: short Latin badges like "ad" must be an exact capitalized standalone
                    // badge line ("Ad" or "AD") so noisy lowercase subtitle fragments never trigger.
                    val firstChar = originalText.firstOrNull()
                    val casingOk = firstChar != null && (!isCasedScriptChar(firstChar) || firstChar.isUpperCase())
                    if (lowerText == badge && casingOk) {
                        return originalText
                    }
                } else {
                    // Accessibility node: allow exact standalone badge ("Ad") or badge-prefixed label ("Ad · Brand")
                    if (lowerText == badge) return originalText
                    if (lowerText.length <= 16 && wordBoundaryRegex(badge).containsMatchIn(lowerText)) {
                        return originalText
                    }
                }
            } else {
                // Multi-character badges ("sponsored", "promoted", "advertisement", etc.)
                // Require word boundaries on concise badge text (<= 28 chars).
                if (wordBoundaryRegex(badge).containsMatchIn(lowerText)) {
                    return originalText
                }
            }
        }
        return null
    }

    private fun findAdKeyword(lowerText: String, adKeywords: List<String>): String? {
        for (rawKeyword in adKeywords) {
            val kw = rawKeyword.trim().lowercase()
            if (kw.isEmpty()) continue
            if (hasNonSpacedScript(kw)) {
                if (lowerText.length <= 60 && lowerText.contains(kw)) {
                    return kw
                }
            } else if (kw.length <= 3) {
                // Short token like "ad" must match as an exact badge or standalone word on a short UI label
                if (lowerText.length <= 30 && wordBoundaryRegex(kw).containsMatchIn(lowerText)) {
                    return kw
                }
            } else if (lowerText.length <= 80 && lowerText.contains(kw)) {
                return kw
            }
        }
        return null
    }

    private fun findReadyKeyword(lowerText: String, readyKeywords: List<String>): String? {
        for (rawKeyword in readyKeywords) {
            val kw = rawKeyword.trim().lowercase()
            if (kw.isEmpty()) continue
            if (hasNonSpacedScript(kw)) {
                if (lowerText.contains(kw)) {
                    return kw
                }
            } else if (kw.length <= 4) {
                // Short cue like "skip" should match standalone word / short button text
                if (lowerText.length <= 24 && wordBoundaryRegex(kw).containsMatchIn(lowerText)) {
                    return kw
                }
            } else if (lowerText.contains(kw)) {
                return kw
            }
        }
        return null
    }

    private fun extractExplicitCountdown(text: String): Int? {
        for (pattern in explicitCountdownPatterns) {
            val match = pattern.find(text) ?: continue
            val value = match.groupValues.getOrNull(1)?.toIntOrNull() ?: continue
            if (value in 0..MAX_AD_COUNTDOWN_SECONDS) {
                return value
            }
        }
        return null
    }

    private fun extractStandaloneCountdown(text: String): Int? {
        val trimmed = text.trim()
        standaloneSecondsPattern.matchEntire(trimmed)?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()
            if (sec != null && sec in 0..MAX_AD_COUNTDOWN_SECONDS) return sec
        }
        standaloneClockPattern.matchEntire(trimmed)?.let { m ->
            val min = m.groupValues[1].toIntOrNull() ?: return null
            val sec = m.groupValues[2].toIntOrNull() ?: return null
            val total = min * 60 + sec
            if (total in 0..MAX_AD_COUNTDOWN_SECONDS) return total
        }
        inlineClockWithAdPattern.matchEntire(trimmed)?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()
            if (sec != null && sec in 0..MAX_AD_COUNTDOWN_SECONDS) return sec
        }
        return null
    }

    private fun extractSeekBarProgress(nodes: List<ScreenNodeInfo>): Float? {
        for (node in nodes) {
            val progress = node.progressFraction ?: continue
            if (progress in 0f..1f) {
                return progress
            }
        }
        return null
    }

    private fun extractPlaybackClockRatio(text: String): Pair<Float, Int>? {
        val m = playbackClockRatioPattern.matchEntire(text.trim()) ?: return null
        val curMin = m.groupValues[1].toIntOrNull() ?: return null
        val curSec = m.groupValues[2].toIntOrNull() ?: return null
        val totMin = m.groupValues[3].toIntOrNull() ?: return null
        val totSec = m.groupValues[4].toIntOrNull() ?: return null
        val currentTotal = curMin * 60 + curSec
        val durationTotal = totMin * 60 + totSec
        if (durationTotal < 8 || currentTotal > durationTotal + 1) return null
        val fraction = (currentTotal.toFloat() / durationTotal.toFloat()).coerceIn(0f, 1f)
        return fraction to durationTotal
    }

    private fun findEpisodeEndKeyword(lowerText: String, episodeEndKeywords: List<String>): String? {
        for (rawKeyword in episodeEndKeywords) {
            val kw = rawKeyword.trim().lowercase()
            if (kw.isEmpty() || kw.startsWith("id:")) continue
            val matched = when {
                hasNonSpacedScript(kw) -> lowerText.length <= 24 && lowerText.contains(kw)
                kw.length <= 5 -> lowerText.length <= 20 && wordBoundaryRegex(kw).containsMatchIn(lowerText)
                else -> lowerText.contains(kw)
            }
            if (matched) return kw
        }
        return null
    }

    private fun findClickableNextEpisodeTarget(
        nodes: List<ScreenNodeInfo>,
        episodeEndKeywords: List<String>
    ): ScreenNodeInfo? {
        for (node in nodes) {
            if (!node.isClickable || !node.hasValidBounds) continue
            val cleanText = node.text.trim().replace(whitespaceRegex, " ")
            val lowerText = cleanText.lowercase()
            val lowerViewId = node.viewId?.trim()?.lowercase().orEmpty()

            if (cleanText.length > 32) continue
            if (lowerText.isNotEmpty() && futureCountdownGuard.containsMatchIn(lowerText)) continue
            if (lowerText.isNotEmpty() && paywallPhrases.any { lowerText.contains(it) }) continue

            // Explicit id: rules in episodeEndKeywords
            for (rawRule in episodeEndKeywords) {
                val rule = rawRule.trim().lowercase()
                if (rule.startsWith("id:")) {
                    val idToken = rule.removePrefix("id:").trim()
                    if (idToken.isNotEmpty() && lowerViewId.contains(idToken)) {
                        return node
                    }
                }
            }

            if (lowerViewId.isNotEmpty() && nextEpisodeViewIdTokens.any { lowerViewId.contains(it) }) {
                return node
            }

            if (lowerText.isNotEmpty() && nextEpisodeTapTokens.any { lowerText.contains(it) }) {
                return node
            }

            // Custom user-added episode-end keywords that explicitly look like "next" buttons
            if (lowerText.isNotEmpty()) {
                for (rawRule in episodeEndKeywords) {
                    val rule = rawRule.trim().lowercase()
                    if (rule.isEmpty() || rule.startsWith("id:")) continue
                    if ((rule.contains("next") || rule.contains("ep")) && lowerText.contains(rule)) {
                        return node
                    }
                }
            }
        }
        return null
    }

    private fun detectManualPauseNode(nodes: List<ScreenNodeInfo>): Boolean {
        for (node in nodes) {
            val lowerId = node.viewId?.trim()?.lowercase().orEmpty()
            if (lowerId.isNotEmpty() && manualPauseViewIdTokens.any { lowerId.contains(it) }) {
                return true
            }
        }
        return false
    }

    private fun detectVerticalShortFeed(
        nodes: List<ScreenNodeInfo>,
        cleanedTexts: List<String> = emptyList()
    ): Boolean {
        if (nodes.any { isShortFeedViewId(it.viewId) }) return true

        // Facebook (Litho) strips resource IDs to "(name removed)" or empty strings in production.
        // Fall back to full-screen vertical Reel canvas + structural layout cues while strictly
        // excluding News Feed, Watch 16:9 videos, and regular long-form video pages.
        if (cleanedTexts.any { text ->
                val lower = text.lowercase()
                lower == "what's on your mind?" || lower == "create story"
            }
        ) {
            return false
        }

        val maxWidth = nodes.maxOfOrNull { it.width } ?: 0
        if (maxWidth < 480) return false

        val minCanvasWidth = (maxWidth * 0.85f).toInt().coerceAtLeast(480)
        val portraitCanvases = nodes.filter { node ->
            node.width >= minCanvasWidth &&
                node.height >= 700 &&
                node.height.toFloat() >= node.width.toFloat() * 1.35f
        }
        if (portraitCanvases.isEmpty()) return false

        // Cue 1: Explicit full-screen portrait Reel canvas (e.g. Facebook desc="Reel" or "Reel. Swipe up to see more.")
        if (portraitCanvases.any { node ->
                val lower = node.text.trim().lowercase()
                lower == "reel" || lower == "reels" || lower.startsWith("reel.")
            }
        ) {
            return true
        }

        val hasReelCueText = cleanedTexts.any { text ->
            val lower = text.lowercase()
            lower == "reels" ||
                lower == "reel" ||
                lower.contains("'s reels") ||
                lower.contains("original audio")
        }
        val hasFullScreenVideoControlsCanvas = portraitCanvases.any { node ->
            val lower = node.text.trim().lowercase()
            lower.contains("tap to show video controls") || lower.contains("tap to hide video controls")
        }

        // Count clickable buttons stacked vertically along the right edge (Like / Comment / Share / Save / More)
        val rightEdgeThresholdX = (maxWidth * 0.75f).toInt()
        val tallestCanvasHeight = portraitCanvases.maxOf { it.height }
        val minActionY = (tallestCanvasHeight * 0.35f).toInt()
        val rightEdgeButtons = nodes.filter { node ->
            node.isClickable &&
                node.hasValidBounds &&
                node.centerX >= rightEdgeThresholdX &&
                node.centerY >= minActionY &&
                node.width <= (maxWidth * 0.30f).toInt()
        }
        val alignedRightColumnCount = maxAlignedVerticalColumnCount(rightEdgeButtons)

        if (hasFullScreenVideoControlsCanvas && (hasReelCueText || alignedRightColumnCount >= 3)) {
            return true
        }

        // Language-agnostic fallback: tall full-screen portrait canvas (>= 1.40 aspect) with a
        // 4+ button vertical action stack on the right edge (universal Reels / Shorts layout).
        val hasTallPortraitCanvas = portraitCanvases.any { node ->
            node.height.toFloat() >= node.width.toFloat() * 1.40f
        }
        return hasTallPortraitCanvas && alignedRightColumnCount >= 4
    }

    private fun maxAlignedVerticalColumnCount(buttons: List<ScreenNodeInfo>): Int {
        if (buttons.size < 3) return 0
        var best = 0
        for (anchor in buttons) {
            val aligned = buttons.filter { kotlin.math.abs(it.centerX - anchor.centerX) <= 64 }
            if (aligned.size >= 3) {
                val minY = aligned.minOf { it.centerY }
                val maxY = aligned.maxOf { it.centerY }
                if (maxY - minY >= 250 && aligned.size > best) {
                    best = aligned.size
                }
            }
        }
        return best
    }

    /** True for view IDs of YouTube Shorts / Facebook Reels feed containers and players. */
    fun isShortFeedViewId(viewId: String?): Boolean {
        val lowerId = viewId?.trim()?.lowercase().orEmpty()
        if (lowerId.isEmpty()) return false
        return youtubeShortsViewIdTokens.any { lowerId.contains(it) } ||
            facebookReelsViewIdTokens.any { lowerId.contains(it) }
    }

    /** True for view IDs that look like a video player's progress bar or scrubber. */
    fun isPlaybackProgressViewId(viewId: String?): Boolean {
        val lowerId = viewId?.trim()?.lowercase().orEmpty()
        if (lowerId.isEmpty()) return false
        return playbackProgressViewIdTokens.any { lowerId.contains(it) }
    }

    /**
     * Reads a progress fraction from a progress bar's accessibility description / state text,
     * such as "0:12 of 0:45", "0:12 / 0:45" or "27%". Returns null for anything else.
     */
    fun parseProgressDescription(text: String?): Float? {
        val clean = text?.trim()?.replace(whitespaceRegex, " ") ?: return null
        if (clean.isEmpty() || clean.length > 60) return null
        // Also accepts the clock inside a longer label, e.g. "Video progress 0:12 of 0:45"
        embeddedClockRatioPattern.find(clean)?.let { m ->
            extractPlaybackClockRatio(m.value)?.let { return it.first }
        }
        val pct = percentProgressPattern.matchEntire(clean)?.groupValues?.get(1)
            ?.replace(',', '.')?.toFloatOrNull() ?: return null
        return if (pct in 0f..100f) pct / 100f else null
    }

    private fun detectActiveVideoAdNode(
        nodes: List<ScreenNodeInfo>,
        cleanedTexts: List<String>
    ): Boolean {
        for (node in nodes) {
            val lowerId = node.viewId?.trim()?.lowercase().orEmpty()
            if (lowerId.isNotEmpty() && activeVideoAdViewIdTokens.any { lowerId.contains(it) }) {
                return true
            }
        }
        for (text in cleanedTexts) {
            if (text.length > 48) continue
            val lower = text.lowercase()
            if (lower.startsWith("ad ·") || lower.startsWith("ad •") ||
                lower.contains("you can skip") || lower.contains("video will play after ad")
            ) {
                return true
            }
        }
        return false
    }

    private fun findTapOnlyContinuityTarget(
        cleanedTexts: List<String>,
        nodes: List<ScreenNodeInfo>,
        hasAdContext: Boolean
    ): Triple<ScreenNodeInfo, String, Boolean>? {
        val hasStillWatchingContext = cleanedTexts.any { text ->
            val lower = text.lowercase()
            text.length <= 72 && stillWatchingContextPhrases.any { lower.contains(it) }
        }
        val hasPromoContext = hasAdContext || cleanedTexts.any { text ->
            val lower = text.lowercase()
            text.length <= 80 && promoDismissContextPhrases.any { lower.contains(it) }
        }

        var guardedMatch: Triple<ScreenNodeInfo, String, Boolean>? = null

        for (node in nodes) {
            if (!node.isClickable || !node.hasValidBounds) continue
            val cleanText = node.text.trim().replace(whitespaceRegex, " ")
            val lowerText = cleanText.lowercase()
            val lowerViewId = node.viewId?.trim()?.lowercase().orEmpty()

            if (cleanText.length > 36) continue
            if (lowerText.isNotEmpty() && futureCountdownGuard.containsMatchIn(lowerText)) continue
            if (lowerText.isNotEmpty() && purchaseGuardTokens.any { lowerText.contains(it) }) continue

            // 1. Unambiguous playback continuity view IDs / labels (Skip Intro, Skip Recap, Next Episode, Continue Watching)
            if (lowerViewId.isNotEmpty() && continuityViewIdTokens.any { lowerViewId.contains(it) }) {
                val label = cleanText.ifEmpty { lowerViewId.substringAfterLast("/") }
                return Triple(node, label, false)
            }
            if (lowerText.isNotEmpty() && continuityButtonPhrases.any { lowerText.contains(it) }) {
                return Triple(node, cleanText, false)
            }

            // 2. Context-guarded "Are you still watching?" confirmation ("Yes" / "Continue")
            if (hasStillWatchingContext && guardedMatch == null &&
                (lowerText == "yes" || lowerText == "continue" || lowerText == "watch")
            ) {
                guardedMatch = Triple(node, "Continue watching ($cleanText)", false)
            }

            // 3. Context-guarded promo/ad popup dismissal ("No thanks" / "Dismiss" / "Not now")
            if (hasPromoContext && guardedMatch == null &&
                promoDismissButtonLabels.any { lowerText == it }
            ) {
                guardedMatch = Triple(node, cleanText, true)
            }
        }
        return guardedMatch
    }
}
