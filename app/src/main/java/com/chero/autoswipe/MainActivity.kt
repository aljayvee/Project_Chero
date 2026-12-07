package com.chero.autoswipe

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.EnginePhase
import com.chero.autoswipe.service.CheroAccessibilityService
import com.chero.autoswipe.ui.CheroApp
import com.chero.autoswipe.ui.theme.CheroTheme
import com.chero.autoswipe.ui.theme.resolveCheroDarkTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CheroRepository.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            val settings by CheroRepository.settings.collectAsState()
            val darkTheme = resolveCheroDarkTheme(settings.themeMode)

            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            CheroTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColorEnabled
            ) {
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
