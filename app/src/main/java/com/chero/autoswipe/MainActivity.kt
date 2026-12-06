package com.chero.autoswipe

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.service.CheroAccessibilityService
import com.chero.autoswipe.ui.CheroApp
import com.chero.autoswipe.ui.theme.CheroTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CheroRepository.init(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT
            )
        )
        setContent {
            CheroTheme {
                CheroApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val running = CheroAccessibilityService.isRunning()
        CheroRepository.updateRuntimeState { current ->
            if (!running) {
                current.copy(
                    serviceConnected = false,
                    accessibilityButtonActive = false,
                    phase = EnginePhase.SERVICE_OFF,
                    remainingSeconds = null,
                    statusDetail = "Allow Chero to swipe ads for you in phone settings."
                )
            } else {
                current.copy(serviceConnected = true)
            }
        }
    }
}
