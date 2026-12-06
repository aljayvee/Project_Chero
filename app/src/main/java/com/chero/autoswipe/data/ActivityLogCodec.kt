package com.chero.autoswipe.data

/**
 * Turns the Recent activity log into JSON and back so it survives a restart of the app or the
 * phone. Pure Kotlin so it can be unit tested.
 */
object ActivityLogCodec {
    /** Same as the in-memory cap in [CheroRepository.appendLog]. */
    const val MAX_ENTRIES = 60

    /** Entries older than this are dropped when the log is loaded. */
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    private const val KEY_TIME = "t"
    private const val KEY_MESSAGE = "m"
    private const val KEY_SWIPE = "s"

    /** [entries] are newest first, as the repository keeps them. */
    fun encode(entries: List<CheroLogEntry>): String {
        val rows = entries.take(MAX_ENTRIES).map { entry ->
            val row = LinkedHashMap<String, Any>()
            row[KEY_TIME] = entry.timestampMs
            row[KEY_MESSAGE] = entry.message
            if (entry.isSwipeEvent) row[KEY_SWIPE] = true
            row
        }
        return RulePackSerializer.toJson(rows)
    }

    /**
     * Restored entries, newest first, marked as from an earlier session. They get negative ids so
     * they never clash with ids handed out for new entries. A damaged file gives an empty list.
     */
    fun decode(raw: String?, nowMs: Long): List<CheroLogEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        val rows = try {
            RulePackSerializer.parseJson(raw) as? List<*>
        } catch (_: Throwable) {
            null
        } ?: return emptyList()

        val oldest = nowMs - MAX_AGE_MS
        val out = ArrayList<CheroLogEntry>()
        for (row in rows) {
            val obj = row as? Map<*, *> ?: continue
            val time = (obj[KEY_TIME] as? Number)?.toLong() ?: continue
            val message = (obj[KEY_MESSAGE] as? String)?.takeIf { it.isNotBlank() } ?: continue
            if (time < oldest) continue
            out += CheroLogEntry(
                id = -(out.size + 1L),
                timestampMs = time,
                message = message,
                isSwipeEvent = obj[KEY_SWIPE] == true,
                isFromEarlierSession = true
            )
            if (out.size == MAX_ENTRIES) break
        }
        return out
    }
}
