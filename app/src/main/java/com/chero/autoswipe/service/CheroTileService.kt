package com.chero.autoswipe.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.chero.autoswipe.MainActivity
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.engine.SleepTimerPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Quick Settings tile: one tap pauses or resumes auto-swipe from the notification shade,
 * without leaving the video. Long-press opens Chero (QS_TILE_PREFERENCES on MainActivity).
 */
class CheroTileService : TileService() {

    private var listeningScope: CoroutineScope? = null

    override fun onTileAdded() {
        super.onTileAdded()
        CheroRepository.init(applicationContext)
        refreshTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        CheroRepository.init(applicationContext)
        listeningScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        listeningScope = scope

        // Follow changes made anywhere else (pill, Home screen, sleep timer, service on/off).
        // Runtime state ticks with every scan, so only redraw when the tile would actually change.
        scope.launch {
            combine(
                CheroRepository.settings,
                CheroRepository.runtimeState,
                CheroRepository.sleepTimerEndsAtMs
            ) { _, _, _ -> currentModel() }
                .distinctUntilChanged()
                .collect { refreshTile() }
        }
        // Keep the sleep countdown fresh while the shade is open
        scope.launch {
            while (isActive) {
                delay(SleepTimerPolicy.CHECK_INTERVAL_MS)
                refreshTile()
            }
        }
    }

    override fun onStopListening() {
        listeningScope?.cancel()
        listeningScope = null
        super.onStopListening()
    }

    override fun onDestroy() {
        listeningScope?.cancel()
        listeningScope = null
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        CheroRepository.init(applicationContext)
        when (currentModel().click) {
            QuickTileClick.TOGGLE_MONITORING -> {
                CheroRepository.toggleMonitoring()
                val enabled = CheroRepository.settings.value.monitoringEnabled
                CheroRepository.appendLog(if (enabled) "Resumed from Quick Settings" else "Paused from Quick Settings")
                refreshTile()
            }
            QuickTileClick.OPEN_APP -> {
                if (isLocked) unlockAndRun { openChero() } else openChero()
            }
        }
    }

    private fun currentModel(): QuickTileModel {
        val now = System.currentTimeMillis()
        val endsAt = CheroRepository.sleepTimerEndsAtMs.value
        return QuickTilePolicy.model(
            serviceRunning = CheroAccessibilityService.isRunning(),
            monitoringEnabled = CheroRepository.settings.value.monitoringEnabled,
            sleepTimerRemainingMs = if (SleepTimerPolicy.isActive(endsAt, now)) {
                SleepTimerPolicy.remainingMs(endsAt, now)
            } else {
                null
            }
        )
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val model = currentModel()
        tile.state = when (model.state) {
            QuickTileState.ACTIVE -> Tile.STATE_ACTIVE
            QuickTileState.INACTIVE -> Tile.STATE_INACTIVE
        }
        tile.label = QuickTilePolicy.LABEL
        tile.icon = Icon.createWithResource(this, R.drawable.ic_lucide_chevrons_up)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = model.subtitle
        }
        tile.contentDescription = "${QuickTilePolicy.LABEL} auto-swipe: ${model.subtitle}"
        try {
            tile.updateTile()
        } catch (_: Throwable) {
            // The tile can be unbound between the check above and this call
        }
    }

    private fun openChero() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (_: Throwable) {
        }
    }
}
