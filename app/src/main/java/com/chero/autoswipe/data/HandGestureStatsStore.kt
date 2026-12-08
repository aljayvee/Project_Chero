package com.chero.autoswipe.data

import android.content.Context
import android.util.AtomicFile
import com.chero.autoswipe.engine.HandGestureRejection
import com.chero.autoswipe.engine.HandGestureSessionStats
import java.io.File
import java.io.FileOutputStream

/**
 * Keeps recent hand-gesture camera session counts in no-backup storage so testers can see (and
 * copy) why gestures were missed without adb. Counts only: no images or hand shapes.
 */
object HandGestureStatsStore {
    private const val FILE_NAME = "hand_gesture_stats_v1.json"
    const val MAX_SESSIONS = 100
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    fun load(context: Context, nowMs: Long): List<HandGestureSessionStats> {
        val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, FILE_NAME))
        val raw = try {
            file.readFully().toString(Charsets.UTF_8)
        } catch (_: Throwable) {
            return emptyList()
        }
        return prune(decode(raw), nowMs)
    }

    fun save(context: Context, sessions: List<HandGestureSessionStats>) {
        val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, FILE_NAME))
        if (sessions.isEmpty()) {
            file.delete()
            return
        }
        val bytes = encode(sessions).toByteArray(Charsets.UTF_8)
        var stream: FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (_: Throwable) {
            if (stream != null) file.failWrite(stream)
        }
    }

    /** Oldest first; drops sessions older than [MAX_AGE_MS] and keeps the newest [MAX_SESSIONS]. */
    fun prune(sessions: List<HandGestureSessionStats>, nowMs: Long): List<HandGestureSessionStats> =
        sessions
            .filter { nowMs - it.endedAtMs in 0L..MAX_AGE_MS }
            .sortedBy { it.endedAtMs }
            .takeLast(MAX_SESSIONS)

    fun encode(sessions: List<HandGestureSessionStats>): String {
        val list = ArrayList<Map<String, Any?>>(sessions.size)
        for (s in sessions.takeLast(MAX_SESSIONS)) {
            val rejections = LinkedHashMap<String, Any?>()
            for ((reason, count) in s.rejections) rejections[reason.name] = count
            list.add(
                linkedMapOf(
                    "at" to s.endedAtMs,
                    "triggers" to s.triggers,
                    "accepted" to s.acceptedFrames,
                    "noHand" to s.noHandFrames,
                    "timed" to s.framesTimed,
                    "msTotal" to s.frameMsTotal,
                    "msMax" to s.frameMsMax,
                    "rejected" to rejections
                )
            )
        }
        return RulePackSerializer.toJson(list)
    }

    /** Skips malformed entries and reason names this version does not know. */
    fun decode(raw: String?): List<HandGestureSessionStats> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = RulePackSerializer.parseJson(raw) as? List<*> ?: return emptyList()
            arr.mapNotNull { item ->
                val obj = item as? Map<*, *> ?: return@mapNotNull null
                val at = (obj["at"] as? Number)?.toLong() ?: return@mapNotNull null
                val rejections = LinkedHashMap<HandGestureRejection, Int>()
                (obj["rejected"] as? Map<*, *>)?.forEach { (key, value) ->
                    val reason = HandGestureRejection.entries.firstOrNull { it.name == key } ?: return@forEach
                    val count = (value as? Number)?.toInt() ?: return@forEach
                    if (count > 0) rejections[reason] = count
                }
                HandGestureSessionStats(
                    endedAtMs = at,
                    triggers = obj.int("triggers"),
                    acceptedFrames = obj.int("accepted"),
                    noHandFrames = obj.int("noHand"),
                    framesTimed = obj.int("timed"),
                    frameMsTotal = (obj["msTotal"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                    frameMsMax = (obj["msMax"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                    rejections = rejections
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun Map<*, *>.int(key: String): Int = ((this[key] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
}
