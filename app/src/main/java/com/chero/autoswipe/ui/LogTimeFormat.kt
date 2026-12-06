package com.chero.autoswipe.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Time labels for Recent activity. Entries kept from earlier days also show which day. */
object LogTimeFormat {

    fun format(
        timestampMs: Long,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val time = Instant.ofEpochMilli(timestampMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val day = time.toLocalDate()
        return when {
            day == today -> time.format(DateTimeFormatter.ofPattern("HH:mm:ss", locale))
            day == today.minusDays(1) -> "Yesterday " + time.format(DateTimeFormatter.ofPattern("HH:mm", locale))
            day.isAfter(today.minusDays(7)) -> time.format(DateTimeFormatter.ofPattern("EEE HH:mm", locale))
            else -> time.format(DateTimeFormatter.ofPattern("d MMM HH:mm", locale))
        }
    }
}
