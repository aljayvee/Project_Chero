package com.chero.autoswipe

import android.app.Application
import android.content.ComponentCallbacks2
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.service.CheroAccessibilityService

class CheroApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CheroRepository.init(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            CheroRepository.trimTransientMemory(maxLogs = 15, clearCaptured = false)
        }
        CheroAccessibilityService.notifyMemoryTrim(level)
    }
}
