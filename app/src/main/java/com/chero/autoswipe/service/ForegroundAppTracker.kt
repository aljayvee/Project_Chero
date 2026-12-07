package com.chero.autoswipe.service

import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Pure-Kotlin policy for tracking the real foreground application package without letting
 * transient system chrome (`com.android.systemui`, `android`, IMEs, permission dialogs, or
 * Chero's own floating overlay) clobber an active video app.
 */
object ForegroundAppTracker {

    private val TRANSIENT_SYSTEM_PACKAGES: Set<String> = setOf(
        "com.android.systemui",
        "android",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        // Xiaomi / MIUI & OEM transient system overlays (volume slider, sidebar, quick ball, notifications)
        "com.miui.misound",
        "com.miui.touchassistant",
        "com.miui.securityadd",
        "com.miui.notification",
        "com.miui.freeform",
        "com.xiaomi.barrage",
        "com.samsung.android.app.cocktailbarservice",
        "com.samsung.android.app.smartcapture"
    )

    private val NON_VIDEO_LAUNCHER_AND_SYSTEM_PACKAGES: Set<String> = setOf(
        "com.miui.home",
        "com.mi.globalminusscreen",
        "com.miui.securitycenter",
        "com.android.settings",
        "com.android.vending",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.android.launcher",
        "com.android.launcher3",
        "com.oppo.launcher",
        "com.bbk.launcher2",
        "com.huawei.android.launcher",
        "com.oneplus.launcher",
        "com.transsion.hilauncher",
        "com.nothing.launcher"
    )

    fun isTransientSystemPackage(packageName: String): Boolean {
        return packageName.isBlank() || TRANSIENT_SYSTEM_PACKAGES.contains(packageName)
    }

    /**
     * Returns true for home screen launchers and system settings apps where heavy background
     * camera AI trackers (Hand-Gesture / Head-Motion) must never run, even in testing mode.
     */
    fun isNonVideoSystemOrLauncherPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return true
        if (TRANSIENT_SYSTEM_PACKAGES.contains(packageName) ||
            NON_VIDEO_LAUNCHER_AND_SYSTEM_PACKAGES.contains(packageName)
        ) {
            return true
        }
        val lower = packageName.lowercase()
        return lower.contains(".launcher") || lower.endsWith(".home")
    }

    /**
     * Decides whether an incoming accessibility event should update the tracked foreground package.
     *
     * @param currentPackage Currently tracked foreground app package (may be empty on startup).
     * @param eventPackage Package reported by the [AccessibilityEvent].
     * @param ownPackage Chero's own package name.
     * @param eventType [AccessibilityEvent.getEventType].
     * @param windowType Window type from `event.source?.window?.type`, or `null` if unavailable.
     * @param className Optional event class name used to distinguish Chero's Activity from its overlay.
     * @param activeImePackages Known enabled input method package names, if available.
     */
    fun resolveForegroundPackage(
        currentPackage: String,
        eventPackage: String,
        ownPackage: String,
        eventType: Int,
        windowType: Int?,
        className: String? = null,
        activeImePackages: Set<String> = emptySet()
    ): String {
        if (eventPackage.isBlank()) return currentPackage

        // Never let non-application windows (status bar, IME, Chero's floating pill) overwrite foreground app
        if (windowType == AccessibilityWindowInfo.TYPE_SYSTEM ||
            windowType == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
        ) {
            return currentPackage
        }

        if (isTransientSystemPackage(eventPackage) || activeImePackages.contains(eventPackage)) {
            return currentPackage
        }

        if (eventPackage == ownPackage) {
            // Only treat Chero as foreground when an actual Chero Activity window comes to front,
            // never when Chero's floating overlay or toast updates while watching a video app.
            val isOwnActivitySwitch = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                (windowType == AccessibilityWindowInfo.TYPE_APPLICATION ||
                    className?.contains("MainActivity", ignoreCase = true) == true)
            return if (isOwnActivitySwitch) ownPackage else currentPackage
        }

        val isAppWindowSwitch = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (isAppWindowSwitch || currentPackage.isEmpty() || windowType == AccessibilityWindowInfo.TYPE_APPLICATION) {
            return eventPackage
        }

        // Ignore incidental content updates from background packages when we already know the foreground app
        return currentPackage
    }
}
