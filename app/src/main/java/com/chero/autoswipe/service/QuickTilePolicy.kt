package com.chero.autoswipe.service

import com.chero.autoswipe.engine.SleepTimerPolicy

enum class QuickTileState { ACTIVE, INACTIVE }

enum class QuickTileClick {
    /** Pause or resume auto-swipe. */
    TOGGLE_MONITORING,

    /** The accessibility service is off, so the tile can't do anything yet: open Chero to turn it on. */
    OPEN_APP
}

data class QuickTileModel(
    val state: QuickTileState,
    val subtitle: String,
    val click: QuickTileClick
)

/**
 * Pure rules for Chero's Quick Settings tile.
 */
object QuickTilePolicy {
    const val LABEL = "Chero"

    fun model(
        serviceRunning: Boolean,
        monitoringEnabled: Boolean,
        sleepTimerRemainingMs: Long?
    ): QuickTileModel {
        return when {
            !serviceRunning -> QuickTileModel(
                state = QuickTileState.INACTIVE,
                subtitle = "Turned off",
                click = QuickTileClick.OPEN_APP
            )
            monitoringEnabled -> QuickTileModel(
                state = QuickTileState.ACTIVE,
                subtitle = if (sleepTimerRemainingMs != null && sleepTimerRemainingMs > 0L) {
                    "On · Sleep ${SleepTimerPolicy.formatShort(sleepTimerRemainingMs)}"
                } else {
                    "On"
                },
                click = QuickTileClick.TOGGLE_MONITORING
            )
            else -> QuickTileModel(
                state = QuickTileState.INACTIVE,
                subtitle = "Paused",
                click = QuickTileClick.TOGGLE_MONITORING
            )
        }
    }
}
