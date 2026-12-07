package com.chero.autoswipe.data

import java.time.LocalDate

data class SkipMetricsState(
    val dailyCounts: Map<String, Int> = emptyMap(),
    val countdownCount: Int = 0,
    val instantAdCount: Int = 0,
    val skipButtonCount: Int = 0,
    val visualTargetCount: Int = 0,
    val episodeEndCount: Int = 0,
    val fixedTimerCount: Int = 0,
    val manualOrWaveCount: Int = 0
)

/**
 * Pure-Kotlin local rolling 7-day and trigger-type skip telemetry tracker.
 * Stores strictly real observed skips without fabricating historical entries.
 */
object SkipMetricsTracker {
    private const val DAYS_WINDOW = 7

    fun record(
        state: SkipMetricsState,
        date: LocalDate,
        triggerType: SkipTriggerType
    ): SkipMetricsState {
        val dateIso = date.toString()
        val updatedDays = LinkedHashMap<String, Int>(state.dailyCounts)
        updatedDays[dateIso] = (updatedDays[dateIso] ?: 0) + 1
        val pruned = pruneOldDays(updatedDays, date)

        return when (triggerType) {
            SkipTriggerType.COUNTDOWN -> state.copy(dailyCounts = pruned, countdownCount = state.countdownCount + 1)
            SkipTriggerType.INSTANT_AD -> state.copy(dailyCounts = pruned, instantAdCount = state.instantAdCount + 1)
            SkipTriggerType.SKIP_BUTTON -> state.copy(dailyCounts = pruned, skipButtonCount = state.skipButtonCount + 1)
            SkipTriggerType.VISUAL_TARGET -> state.copy(dailyCounts = pruned, visualTargetCount = state.visualTargetCount + 1)
            SkipTriggerType.EPISODE_END -> state.copy(dailyCounts = pruned, episodeEndCount = state.episodeEndCount + 1)
            SkipTriggerType.FIXED_TIMER -> state.copy(dailyCounts = pruned, fixedTimerCount = state.fixedTimerCount + 1)
            SkipTriggerType.MANUAL_OR_WAVE -> state.copy(dailyCounts = pruned, manualOrWaveCount = state.manualOrWaveCount + 1)
        }
    }

    fun seedTodayIfMissing(
        state: SkipMetricsState,
        today: LocalDate,
        todayCount: Int
    ): SkipMetricsState {
        if (todayCount <= 0) return state
        val todayIso = today.toString()
        if ((state.dailyCounts[todayIso] ?: 0) >= todayCount) return state
        val updatedDays = LinkedHashMap<String, Int>(state.dailyCounts)
        updatedDays[todayIso] = todayCount
        return state.copy(dailyCounts = pruneOldDays(updatedDays, today))
    }

    fun toSnapshot(state: SkipMetricsState, today: LocalDate): SkipBreakdownSnapshot {
        val records = ArrayList<DailySkipRecord>(DAYS_WINDOW)
        for (offset in (DAYS_WINDOW - 1) downTo 0) {
            val d = today.minusDays(offset.toLong()).toString()
            records.add(DailySkipRecord(dateIso = d, count = state.dailyCounts[d] ?: 0))
        }
        return SkipBreakdownSnapshot(
            last7Days = records,
            countdownCount = state.countdownCount,
            instantAdCount = state.instantAdCount,
            skipButtonCount = state.skipButtonCount,
            visualTargetCount = state.visualTargetCount,
            episodeEndCount = state.episodeEndCount,
            fixedTimerCount = state.fixedTimerCount,
            manualOrWaveCount = state.manualOrWaveCount
        )
    }

    fun serialize(state: SkipMetricsState): String {
        val daysEncoded = state.dailyCounts.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }
        return listOf(
            "v3",
            state.countdownCount.toString(),
            state.instantAdCount.toString(),
            state.skipButtonCount.toString(),
            state.visualTargetCount.toString(),
            state.episodeEndCount.toString(),
            state.fixedTimerCount.toString(),
            state.manualOrWaveCount.toString(),
            daysEncoded
        ).joinToString("|")
    }

    fun deserialize(raw: String?): SkipMetricsState {
        if (raw.isNullOrBlank()) return SkipMetricsState()
        val parts = raw.split("|")
        val version = parts.firstOrNull() ?: return SkipMetricsState()
        val isV3 = version == "v3" && parts.size >= 9
        val isV2 = version == "v2" && parts.size >= 8
        val isV1 = version == "v1" && parts.size >= 7
        if (!isV1 && !isV2 && !isV3) return SkipMetricsState()

        val daysRaw = when {
            isV3 -> parts[8]
            isV2 -> parts[7]
            else -> parts[6]
        }
        val dailyMap = LinkedHashMap<String, Int>()
        if (daysRaw.isNotBlank()) {
            for (token in daysRaw.split(",")) {
                val kv = token.split("=")
                if (kv.size == 2) {
                    val key = kv[0].trim()
                    val count = kv[1].trim().toIntOrNull()
                    if (key.isNotEmpty() && count != null && count >= 0) {
                        dailyMap[key] = count
                    }
                }
            }
        }
        return when {
            isV3 -> SkipMetricsState(
                dailyCounts = dailyMap,
                countdownCount = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                instantAdCount = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                skipButtonCount = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                visualTargetCount = parts[4].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                episodeEndCount = parts[5].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                fixedTimerCount = parts[6].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                manualOrWaveCount = parts[7].toIntOrNull()?.coerceAtLeast(0) ?: 0
            )
            isV2 -> SkipMetricsState(
                dailyCounts = dailyMap,
                countdownCount = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                instantAdCount = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                skipButtonCount = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                visualTargetCount = 0,
                episodeEndCount = parts[4].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                fixedTimerCount = parts[5].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                manualOrWaveCount = parts[6].toIntOrNull()?.coerceAtLeast(0) ?: 0
            )
            else -> SkipMetricsState(
                dailyCounts = dailyMap,
                countdownCount = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                instantAdCount = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                skipButtonCount = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                visualTargetCount = 0,
                episodeEndCount = 0,
                fixedTimerCount = parts[4].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                manualOrWaveCount = parts[5].toIntOrNull()?.coerceAtLeast(0) ?: 0
            )
        }
    }

    private fun pruneOldDays(days: Map<String, Int>, today: LocalDate): Map<String, Int> {
        val cutoffIso = today.minusDays((DAYS_WINDOW - 1).toLong()).toString()
        val kept = LinkedHashMap<String, Int>()
        for ((k, v) in days) {
            if (k >= cutoffIso && v > 0) {
                kept[k] = v
            }
        }
        return kept
    }
}
