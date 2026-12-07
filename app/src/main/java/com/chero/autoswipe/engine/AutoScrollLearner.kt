package com.chero.autoswipe.engine

/**
 * Learns, per app, whether finished drama episodes advance by themselves ("auto-scroll") or wait
 * for a swipe. Many short-drama apps are hybrid: some series or episodes auto-advance and others
 * stop on the last frame. So Chero never fully trusts the history; it only decides how long to
 * wait for the app before swiping as a fallback:
 *
 * - No history yet:                 [UNKNOWN_WATCH_MS]
 * - The last 2 episodes auto-scrolled: [USUALLY_AUTO_WATCH_MS] (the swipe is only a safety net)
 * - The last 3 episodes needed a swipe: the normal settle delay (behaves as before)
 * - Anything else (mixed / hybrid):  [UNKNOWN_WATCH_MS]
 */
class AutoScrollLearner {

    enum class Tendency(val label: String) {
        LEARNING("learning"),
        USUALLY_AUTO("usually auto-scrolls"),
        MIXED("sometimes auto-scrolls"),
        NEVER_AUTO("needs a swipe")
    }

    companion object {
        const val UNKNOWN_WATCH_MS = 4_000L
        const val USUALLY_AUTO_WATCH_MS = 6_000L
        private const val HISTORY_SIZE = 6
    }

    // Most recent outcome last: true = the app advanced by itself
    private val historyByPackage = HashMap<String, ArrayDeque<Boolean>>()

    fun record(packageName: String, appAutoScrolled: Boolean) {
        if (packageName.isBlank()) return
        val history = historyByPackage.getOrPut(packageName) { ArrayDeque() }
        history.addLast(appAutoScrolled)
        while (history.size > HISTORY_SIZE) history.removeFirst()
    }

    fun tendency(packageName: String): Tendency {
        val history = historyByPackage[packageName]
        if (history.isNullOrEmpty()) return Tendency.LEARNING
        val lastTwo = history.takeLast(2)
        val lastThree = history.takeLast(3)
        return when {
            lastTwo.size == 2 && lastTwo.all { it } -> Tendency.USUALLY_AUTO
            lastThree.size == 3 && lastThree.none { it } -> Tendency.NEVER_AUTO
            history.size == 1 -> if (history.first()) Tendency.MIXED else Tendency.LEARNING
            else -> Tendency.MIXED
        }
    }

    /** How long to wait for the app to advance on its own before Chero swipes or taps. */
    fun watchWindowMs(packageName: String, baseSettleMs: Long): Long {
        val window = when (tendency(packageName)) {
            Tendency.USUALLY_AUTO -> USUALLY_AUTO_WATCH_MS
            Tendency.NEVER_AUTO -> baseSettleMs
            Tendency.LEARNING, Tendency.MIXED -> UNKNOWN_WATCH_MS
        }
        return maxOf(window, baseSettleMs)
    }

    /** "3 of 4 auto" style summary for logs. */
    fun summary(packageName: String): String {
        val history = historyByPackage[packageName] ?: return "no history"
        return "${history.count { it }} of ${history.size} auto"
    }

    fun clear() {
        historyByPackage.clear()
    }
}
