package com.chero.autoswipe.engine

import android.view.KeyEvent
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.HardwareKeyLabels
import com.chero.autoswipe.data.SwitchAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKeyControllerTest {

    private fun enabledSettings(
        volumeEnabled: Boolean = false,
        externalEnabled: Boolean = true,
        longPressAction: SwitchAction = SwitchAction.TOGGLE_AUTO_SWIPE,
        debounceMs: Long = 350L
    ): CheroSettings = CheroSettings(
        hardwareKeysEnabled = true,
        volumeKeysControlEnabled = volumeEnabled,
        volumeUpAction = SwitchAction.PREVIOUS_VIDEO,
        volumeDownAction = SwitchAction.NEXT_VIDEO,
        externalSwitchesEnabled = externalEnabled,
        switchLongPressAction = longPressAction,
        switchDebounceMs = debounceMs
    )

    @Test
    fun passesThroughWhenMasterSwitchDisabled() {
        val controller = HardwareKeyController()
        val settings = CheroSettings(hardwareKeysEnabled = false, volumeKeysControlEnabled = true)

        val decision = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )

        assertFalse(decision.consumeEvent)
        assertNull(decision.triggeredAction)
    }

    @Test
    fun volumeKeysPassThroughWhenVolumeToggleIsOff() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(volumeEnabled = false)

        val down = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )

        assertFalse(down.consumeEvent)
        assertNull(down.triggeredAction)
    }

    @Test
    fun volumeKeysTriggerMappedActionsWhenEnabled() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(
            volumeEnabled = true,
            longPressAction = SwitchAction.NONE
        )

        val volDown = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(volDown.consumeEvent)
        assertEquals(SwitchAction.NEXT_VIDEO, volDown.triggeredAction)

        // Paired UP is consumed without re-triggering
        val volDownUp = controller.onKeyEvent(
            action = KeyEvent.ACTION_UP,
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            repeatCount = 0,
            nowMs = 1_080L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(volDownUp.consumeEvent)
        assertNull(volDownUp.triggeredAction)

        // Volume Up after debounce triggers Previous video
        val volUp = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            repeatCount = 0,
            nowMs = 1_500L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(volUp.consumeEvent)
        assertEquals(SwitchAction.PREVIOUS_VIDEO, volUp.triggeredAction)
    }

    @Test
    fun passesThroughWhileKeyboardIsVisibleOrOutsideTargetApp() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(volumeEnabled = true, longPressAction = SwitchAction.NONE)

        val whileTyping = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = true
        )
        assertFalse(whileTyping.consumeEvent)

        val outsideTarget = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = false,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertFalse(outsideTarget.consumeEvent)

        val inOwnApp = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = true,
            isKeyboardVisible = false
        )
        assertFalse(inOwnApp.consumeEvent)
    }

    @Test
    fun neverInterceptsReservedSystemKeys() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(volumeEnabled = true).copy(
            switchBindings = mapOf(
                KeyEvent.KEYCODE_BACK to SwitchAction.NEXT_VIDEO,
                KeyEvent.KEYCODE_HOME to SwitchAction.NEXT_VIDEO,
                KeyEvent.KEYCODE_POWER to SwitchAction.NEXT_VIDEO
            )
        )

        for (reserved in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER)) {
            assertTrue(HardwareKeyLabels.isReservedKey(reserved))
            val decision = controller.onKeyEvent(
                action = KeyEvent.ACTION_DOWN,
                keyCode = reserved,
                repeatCount = 0,
                nowMs = 1_000L,
                settings = settings,
                screenInteractive = true,
                inTargetApp = true,
                inOwnApp = false,
                isKeyboardVisible = false
            )
            assertFalse("Reserved key $reserved must pass through", decision.consumeEvent)
            assertNull(decision.triggeredAction)
        }
    }

    @Test
    fun singleSwitchShortPressFiresOnReleaseAndLongPressFiresOnTimeout() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(longPressAction = SwitchAction.TOGGLE_AUTO_SWIPE)

        // 1. Short press of Space (single adaptive switch)
        val down1 = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(down1.consumeEvent)
        assertNull(down1.triggeredAction)
        assertEquals(HardwareKeyController.LONG_PRESS_THRESHOLD_MS, down1.scheduleLongPressMs)

        val up1 = controller.onKeyEvent(
            action = KeyEvent.ACTION_UP,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 1_180L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(up1.consumeEvent)
        assertEquals(SwitchAction.NEXT_VIDEO, up1.triggeredAction)
        assertFalse(up1.isLongPress)
        assertTrue(up1.cancelLongPress)

        // 2. Long press of Space via timeout (e.g. Bluetooth switch with no OS repeat events)
        val down2 = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 2_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(down2.consumeEvent)
        assertNull(down2.triggeredAction)

        val timeout = controller.onLongPressTimeout(
            keyCode = KeyEvent.KEYCODE_SPACE,
            nowMs = 2_650L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(timeout.consumeEvent)
        assertEquals(SwitchAction.TOGGLE_AUTO_SWIPE, timeout.triggeredAction)
        assertTrue(timeout.isLongPress)

        // Releasing after long press consumes UP without firing short press
        val up2 = controller.onKeyEvent(
            action = KeyEvent.ACTION_UP,
            keyCode = KeyEvent.KEYCODE_SPACE,
            repeatCount = 0,
            nowMs = 2_900L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(up2.consumeEvent)
        assertNull(up2.triggeredAction)
    }

    @Test
    fun debounceSuppressesRapidDoubleBounce() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(
            longPressAction = SwitchAction.NONE,
            debounceMs = 600L
        )

        val first = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_ENTER,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertEquals(SwitchAction.NEXT_VIDEO, first.triggeredAction)

        controller.onKeyEvent(
            action = KeyEvent.ACTION_UP,
            keyCode = KeyEvent.KEYCODE_ENTER,
            repeatCount = 0,
            nowMs = 1_050L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )

        // Bounce 200ms later is consumed but suppressed
        val bounce = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_ENTER,
            repeatCount = 0,
            nowMs = 1_200L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(bounce.consumeEvent)
        assertNull(bounce.triggeredAction)

        controller.onKeyEvent(
            action = KeyEvent.ACTION_UP,
            keyCode = KeyEvent.KEYCODE_ENTER,
            repeatCount = 0,
            nowMs = 1_250L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )

        // Press after 600ms guard fires cleanly
        val valid = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_ENTER,
            repeatCount = 0,
            nowMs = 1_650L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertEquals(SwitchAction.NEXT_VIDEO, valid.triggeredAction)
    }

    @Test
    fun repeatEventsWhileHeldDoNotFloodActions() {
        val controller = HardwareKeyController()
        val settings = enabledSettings(longPressAction = SwitchAction.NONE, debounceMs = 200L)

        val down = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_DPAD_DOWN,
            repeatCount = 0,
            nowMs = 1_000L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertEquals(SwitchAction.NEXT_VIDEO, down.triggeredAction)

        val repeat1 = controller.onKeyEvent(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_DPAD_DOWN,
            repeatCount = 1,
            nowMs = 1_400L,
            settings = settings,
            screenInteractive = true,
            inTargetApp = true,
            inOwnApp = false,
            isKeyboardVisible = false
        )
        assertTrue(repeat1.consumeEvent)
        assertNull(repeat1.triggeredAction)
    }
}
