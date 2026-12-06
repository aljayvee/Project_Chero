package com.chero.autoswipe.data

import com.chero.autoswipe.ui.LogTimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class ActivityLogCodecTest {

    private val now = 1_800_000_000_000L
    private val hour = 60 * 60 * 1000L

    @Test
    fun `log survives a round trip, newest first, marked as earlier`() {
        val entries = listOf(
            CheroLogEntry(id = 3, timestampMs = now - 1_000, message = "Swiped up (Sponsored)", isSwipeEvent = true),
            CheroLogEntry(id = 2, timestampMs = now - 2_000, message = "Paused \"from\" quick menu\nline two"),
            CheroLogEntry(id = 1, timestampMs = now - 3_000, message = "Ứng dụng đã bật")
        )
        val restored = ActivityLogCodec.decode(ActivityLogCodec.encode(entries), now)

        assertEquals(entries.map { it.message }, restored.map { it.message })
        assertEquals(entries.map { it.timestampMs }, restored.map { it.timestampMs })
        assertEquals(listOf(true, false, false), restored.map { it.isSwipeEvent })
        assertTrue(restored.all { it.isFromEarlierSession })
        // Negative, unique ids never clash with new entries' ids
        assertEquals(listOf(-1L, -2L, -3L), restored.map { it.id })
    }

    @Test
    fun `entries older than a week are dropped and the list is capped`() {
        val many = (0 until 80).map { i ->
            CheroLogEntry(id = i.toLong(), timestampMs = now - i * hour, message = "entry $i")
        }
        val raw = ActivityLogCodec.encode(many)
        val restored = ActivityLogCodec.decode(raw, now)
        assertEquals(ActivityLogCodec.MAX_ENTRIES, restored.size)

        val weekLater = ActivityLogCodec.decode(raw, now + ActivityLogCodec.MAX_AGE_MS - 10 * hour + 1)
        // Only entries 0..9 are less than a week old at that moment
        assertEquals((0 until 10).map { "entry $it" }, weekLater.map { it.message })
    }

    @Test
    fun `missing or damaged files give an empty log`() {
        assertTrue(ActivityLogCodec.decode(null, now).isEmpty())
        assertTrue(ActivityLogCodec.decode("", now).isEmpty())
        assertTrue(ActivityLogCodec.decode("{not json", now).isEmpty())
        assertTrue(ActivityLogCodec.decode("{\"t\":1}", now).isEmpty())
        // Bad rows are skipped, good ones kept
        val mixed = """[{"t":${now - 5},"m":"ok"},{"m":"no time"},{"t":${now - 6},"m":"  "},42]"""
        assertEquals(listOf("ok"), ActivityLogCodec.decode(mixed, now).map { it.message })
    }

    @Test
    fun `time labels add the day for older entries`() {
        val zone = ZoneId.of("UTC")
        fun at(day: Int, h: Int, m: Int) =
            LocalDateTime.of(2026, 12, day, h, m, 5).atZone(zone).toInstant().toEpochMilli()
        val nowMs = at(6, 12, 0) // Sunday 6 Dec 2026

        assertEquals("09:30:05", LogTimeFormat.format(at(6, 9, 30), nowMs, zone, Locale.US))
        assertEquals("Yesterday 21:04", LogTimeFormat.format(at(5, 21, 4), nowMs, zone, Locale.US))
        assertEquals("Wed 08:15", LogTimeFormat.format(at(2, 8, 15), nowMs, zone, Locale.US))
        assertEquals("28 Nov 08:15", LogTimeFormat.format(at(6, 8, 15) - 8 * 24 * hour, nowMs, zone, Locale.US))
    }
}
