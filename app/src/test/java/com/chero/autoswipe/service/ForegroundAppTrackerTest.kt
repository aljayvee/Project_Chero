package com.chero.autoswipe.service

import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ForegroundAppTrackerTest {

    private val ownPkg = "com.chero.autoswipe"
    private val tiktokPkg = "com.zhiliaoapp.musically"
    private val launcherPkg = "com.android.launcher3"
    private val imePackages = setOf("com.google.android.inputmethod.latin")

    @Test
    fun `transient systemui, android, IME, and overlay events never overwrite active target app`() {
        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = "com.android.systemui",
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                windowType = null,
                activeImePackages = imePackages
            )
        )

        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = "android",
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = AccessibilityWindowInfo.TYPE_SYSTEM,
                activeImePackages = imePackages
            )
        )

        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = "com.google.android.inputmethod.latin",
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = AccessibilityWindowInfo.TYPE_INPUT_METHOD,
                activeImePackages = imePackages
            )
        )

        // Chero's floating pill overlay must not overwrite TikTok
        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = ownPkg,
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
                activeImePackages = imePackages
            )
        )

        // MIUI Volume / Sound Assistant dialog & sidebar overlays must not overwrite TikTok
        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = "com.miui.misound",
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = null,
                activeImePackages = imePackages
            )
        )
        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = "com.miui.securityadd",
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = null,
                activeImePackages = imePackages
            )
        )
    }

    @Test
    fun `genuine app switches including Chero MainActivity and launcher update foreground package`() {
        assertEquals(
            tiktokPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = "",
                eventPackage = tiktokPkg,
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = AccessibilityWindowInfo.TYPE_APPLICATION
            )
        )

        assertEquals(
            launcherPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = launcherPkg,
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = AccessibilityWindowInfo.TYPE_APPLICATION
            )
        )

        assertEquals(
            ownPkg,
            ForegroundAppTracker.resolveForegroundPackage(
                currentPackage = tiktokPkg,
                eventPackage = ownPkg,
                ownPackage = ownPkg,
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                windowType = AccessibilityWindowInfo.TYPE_APPLICATION,
                className = "com.chero.autoswipe.MainActivity"
            )
        )
    }
}
