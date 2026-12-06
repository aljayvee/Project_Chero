package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CapturedTextItem
import com.chero.autoswipe.data.CheroSettings

/**
 * Picks the captured screen texts that are safest to offer as one-tap "Never skip" words after
 * the user undoes a mistaken skip.
 *
 * A never-skip word blocks every automatic action on any screen that contains it, so a bad pick
 * (e.g. "Like" or "Follow") would stop Chero from skipping ads altogether. Suggestions therefore
 * leave out app buttons, counters, timers, generic hashtags and anything Chero already treats
 * as ad text, and prefer the creator's @handle, which stays the same across a series' episodes.
 */
object NeverSkipSuggestions {
    const val MAX_SUGGESTIONS = 3
    private const val MIN_LENGTH = 3
    private const val MAX_LENGTH = 60
    private const val MIN_LETTERS = 3

    // Feed and app chrome that appears on every video, ads included
    private val appChromeWords = setOf(
        "like", "likes", "liked", "comment", "comments", "share", "shares", "follow", "following",
        "followers", "friends", "for you", "foryou", "inbox", "profile", "home", "search", "shop",
        "live", "explore", "stem", "favorites", "favourite", "favourites", "save", "saved", "repost",
        "more", "see more", "less", "see translation", "translate", "original sound", "playlist",
        "add comment", "add comment...", "read or add comments", "add to favorites", "music",
        "sound", "photo", "video", "create", "upload", "messages", "notifications", "back", "close",
        "menu", "mute", "unmute", "pause", "play", "next", "previous", "watch now", "episodes",
        "collection", "tiktok", "tiktok lite", "douyin", "youtube", "shorts", "reels", "instagram",
        "facebook", "subscribe", "subscribed"
    )

    // Tags used on nearly everything, ads included
    private val genericHashtags = setOf(
        "#fyp", "#foryou", "#foryoupage", "#fy", "#fypシ", "#viral", "#trending", "#tiktok",
        "#xyzbca", "#drama", "#cdrama", "#kdrama", "#minidrama", "#shortdrama", "#dramaclips",
        "#movie", "#film", "#love", "#romance", "#reels", "#shorts"
    )

    private val wordBoundaryCache = HashMap<String, Regex>()

    fun suggest(items: List<CapturedTextItem>, settings: CheroSettings): List<String> {
        val ruleWords = (settings.adKeywords + settings.instantAdBadges + settings.readyKeywords +
            settings.skipButtonKeywords + settings.episodeEndKeywords)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && !it.startsWith("id:") }
        val existingNeverSkip = settings.neverSkipKeywords.map { it.trim().lowercase() }.toSet()

        val seen = HashSet<String>()
        val candidates = ArrayList<Pair<Int, String>>()
        for (item in items) {
            val text = item.text.trim().replace(Regex("\\s+"), " ")
            val lower = text.lowercase()
            if (!seen.add(lower)) continue
            if (lower in existingNeverSkip) continue
            if (!isSafeCandidate(text, lower, item.isClickable, ruleWords)) continue
            candidates.add(rank(lower) to text)
        }
        // Stable sort keeps the on-screen order within each rank
        return candidates.sortedBy { it.first }.map { it.second }.take(MAX_SUGGESTIONS)
    }

    private fun isSafeCandidate(
        text: String,
        lower: String,
        isClickable: Boolean,
        ruleWords: List<String>
    ): Boolean {
        if (text.length !in MIN_LENGTH..MAX_LENGTH) return false
        if (text.count { it.isLetter() } < MIN_LETTERS) return false
        val isHandle = lower.startsWith("@")
        // Tappable nodes are app buttons, except the creator name, which is usually tappable too
        if (isClickable && !isHandle) return false
        if (lower in genericHashtags) return false
        if (stripCounts(lower) in appChromeWords) return false
        if (ruleWords.any { matchesRule(lower, it) }) return false
        return true
    }

    /** "Like 12.3K" / "1,204 comments" -> "like" / "comments", so counters count as app chrome. */
    private fun stripCounts(lower: String): String {
        return lower
            .replace(Regex("[0-9][0-9.,]*\\s*[kmb]?"), " ")
            .replace(Regex("[^\\p{L}\\s#@.]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.')
    }

    private fun matchesRule(lowerText: String, rule: String): Boolean {
        return if (rule.length <= 3) {
            wordBoundaryCache.getOrPut(rule) {
                Regex("(?<![\\p{L}\\p{N}])${Regex.escape(rule)}(?![\\p{L}\\p{N}])")
            }.containsMatchIn(lowerText)
        } else {
            lowerText.contains(rule)
        }
    }

    private fun rank(lower: String): Int = when {
        lower.startsWith("@") -> 0
        lower.startsWith("#") -> 1
        else -> 2
    }
}
