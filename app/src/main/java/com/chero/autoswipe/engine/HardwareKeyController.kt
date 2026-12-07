package com.chero.autoswipe.engine

import android.view.KeyEvent
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.HardwareKeyLabels
import com.chero.autoswipe.data.SwitchAction

/**
 * Pure decision returned by [HardwareKeyController] for a single key event or long-press timeout.
 */
data class HardwareKeyDecision(
    val consumeEvent: Boolean = false,
    val triggeredAction: SwitchAction? = null,
    val isLongPress: Boolean = false,
    val scheduleLongPressMs: Long? = null,
    val cancelLongPress: Boolean = false,
    val keyLabel: String = ""
)

/**
 * Pure, JVM-testable state machine for hardware buttons, Bluetooth media remotes, and
 * USB/Bluetooth adaptive switches.
 *
 * Design guarantees:
 * - Never intercepts reserved system navigation/power keys ([HardwareKeyLabels.RESERVED_KEY_CODES]).
 * - Never intercepts keys outside targeted video apps, while screen is off, or while the
 *   on-screen keyboard is open (so typing comments/searches is never disrupted).
 * - Leaves Volume Up / Down completely untouched unless [CheroSettings.volumeKeysControlEnabled]
 *   is explicitly enabled.
 * - Supports both instant short-press mode (when [CheroSettings.switchLongPressAction] is NONE)
 *   and single-switch dual-action mode (short press on release, secondary action after holding
 *   [LONG_PRESS_THRESHOLD_MS]).
 * - Suppresses Android key auto-repeat floods and applies [CheroSettings.switchDebounceMs] to
 *   prevent double triggers from switch bounce or hand tremors.
 */
class HardwareKeyController {

    companion object {
        const val LONG_PRESS_THRESHOLD_MS = 650L
    }

    private var activeKeyCode: Int? = null
    private var activeDownTimeMs: Long = 0L
    private var activeShortAction: SwitchAction = SwitchAction.NONE
    private var activeLongPressFired: Boolean = false
    private var lastTriggerTimeMs: Long = Long.MIN_VALUE / 2

    fun reset() {
        activeKeyCode = null
        activeDownTimeMs = 0L
        activeShortAction = SwitchAction.NONE
        activeLongPressFired = false
    }

    /**
     * Resolves which short-press [SwitchAction] applies to [keyCode] under [settings],
     * or [SwitchAction.NONE] if this key must pass through untouched.
     */
    fun resolveBoundAction(keyCode: Int, settings: CheroSettings): SwitchAction {
        if (!settings.hardwareKeysEnabled) return SwitchAction.NONE
        if (HardwareKeyLabels.isReservedKey(keyCode)) return SwitchAction.NONE

        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (settings.volumeKeysControlEnabled) settings.volumeUpAction else SwitchAction.NONE
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (settings.volumeKeysControlEnabled) settings.volumeDownAction else SwitchAction.NONE
            }
            else -> {
                if (settings.externalSwitchesEnabled) {
                    settings.switchBindings[keyCode] ?: SwitchAction.NONE
                } else {
                    SwitchAction.NONE
                }
            }
        }
    }

    fun onKeyEvent(
        action: Int,
        keyCode: Int,
        repeatCount: Int,
        nowMs: Long,
        settings: CheroSettings,
        screenInteractive: Boolean,
        inTargetApp: Boolean,
        inOwnApp: Boolean,
        isKeyboardVisible: Boolean
    ): HardwareKeyDecision {
        // Always cleanly consume the paired ACTION_UP of a key we already consumed on ACTION_DOWN,
        // even if the screen or app state shifted mid-press, so the target app never gets an orphan UP.
        if (action == KeyEvent.ACTION_UP && activeKeyCode == keyCode) {
            val shortAction = activeShortAction
            val longFired = activeLongPressFired
            val longPressEnabled = settings.switchLongPressAction != SwitchAction.NONE
            reset()

            val canFireDeferredShort = !longFired &&
                longPressEnabled &&
                shortAction != SwitchAction.NONE &&
                settings.hardwareKeysEnabled &&
                screenInteractive &&
                inTargetApp &&
                !inOwnApp &&
                !isKeyboardVisible &&
                isPastDebounce(nowMs, settings.switchDebounceMs)

            return if (canFireDeferredShort) {
                lastTriggerTimeMs = nowMs
                HardwareKeyDecision(
                    consumeEvent = true,
                    triggeredAction = shortAction,
                    isLongPress = false,
                    cancelLongPress = true,
                    keyLabel = HardwareKeyLabels.labelFor(keyCode)
                )
            } else {
                HardwareKeyDecision(
                    consumeEvent = true,
                    cancelLongPress = true,
                    keyLabel = HardwareKeyLabels.labelFor(keyCode)
                )
            }
        }

        if (!settings.hardwareKeysEnabled ||
            !screenInteractive ||
            !inTargetApp ||
            inOwnApp ||
            isKeyboardVisible
        ) {
            return HardwareKeyDecision(consumeEvent = false)
        }

        val boundAction = resolveBoundAction(keyCode, settings)
        if (boundAction == SwitchAction.NONE) {
            return HardwareKeyDecision(consumeEvent = false)
        }

        val keyLabel = HardwareKeyLabels.labelFor(keyCode)
        val longPressAction = settings.switchLongPressAction

        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeatCount > 0 || activeKeyCode == keyCode) {
                    // Key is being held down; suppress OS repeat floods and check long-press threshold
                    if (activeKeyCode == keyCode &&
                        !activeLongPressFired &&
                        longPressAction != SwitchAction.NONE &&
                        nowMs - activeDownTimeMs >= LONG_PRESS_THRESHOLD_MS
                    ) {
                        activeLongPressFired = true
                        if (isPastDebounce(nowMs, settings.switchDebounceMs)) {
                            lastTriggerTimeMs = nowMs
                            return HardwareKeyDecision(
                                consumeEvent = true,
                                triggeredAction = longPressAction,
                                isLongPress = true,
                                cancelLongPress = true,
                                keyLabel = keyLabel
                            )
                        }
                    }
                    HardwareKeyDecision(consumeEvent = true, keyLabel = keyLabel)
                } else {
                    // Fresh press
                    activeKeyCode = keyCode
                    activeDownTimeMs = nowMs
                    activeShortAction = boundAction
                    activeLongPressFired = false

                    if (longPressAction == SwitchAction.NONE) {
                        // No long-press configured: fire immediately on press for minimal latency
                        activeLongPressFired = true
                        if (isPastDebounce(nowMs, settings.switchDebounceMs)) {
                            lastTriggerTimeMs = nowMs
                            HardwareKeyDecision(
                                consumeEvent = true,
                                triggeredAction = boundAction,
                                isLongPress = false,
                                keyLabel = keyLabel
                            )
                        } else {
                            HardwareKeyDecision(consumeEvent = true, keyLabel = keyLabel)
                        }
                    } else {
                        // Wait for release (short press) or timer/repeat (long press)
                        HardwareKeyDecision(
                            consumeEvent = true,
                            scheduleLongPressMs = LONG_PRESS_THRESHOLD_MS,
                            keyLabel = keyLabel
                        )
                    }
                }
            }

            else -> HardwareKeyDecision(consumeEvent = false)
        }
    }

    /**
     * Called by a timer [LONG_PRESS_THRESHOLD_MS] after a fresh press so switches that do not
     * emit hardware repeat events still trigger their long-press action reliably.
     */
    fun onLongPressTimeout(
        keyCode: Int,
        nowMs: Long,
        settings: CheroSettings,
        screenInteractive: Boolean,
        inTargetApp: Boolean,
        inOwnApp: Boolean,
        isKeyboardVisible: Boolean
    ): HardwareKeyDecision {
        if (activeKeyCode != keyCode || activeLongPressFired) {
            return HardwareKeyDecision(consumeEvent = false)
        }
        val longPressAction = settings.switchLongPressAction
        if (longPressAction == SwitchAction.NONE ||
            !settings.hardwareKeysEnabled ||
            !screenInteractive ||
            !inTargetApp ||
            inOwnApp ||
            isKeyboardVisible
        ) {
            return HardwareKeyDecision(consumeEvent = false)
        }
        if (nowMs - activeDownTimeMs < LONG_PRESS_THRESHOLD_MS) {
            return HardwareKeyDecision(consumeEvent = false)
        }

        activeLongPressFired = true
        return if (isPastDebounce(nowMs, settings.switchDebounceMs)) {
            lastTriggerTimeMs = nowMs
            HardwareKeyDecision(
                consumeEvent = true,
                triggeredAction = longPressAction,
                isLongPress = true,
                keyLabel = HardwareKeyLabels.labelFor(keyCode)
            )
        } else {
            HardwareKeyDecision(consumeEvent = true, keyLabel = HardwareKeyLabels.labelFor(keyCode))
        }
    }

    private fun isPastDebounce(nowMs: Long, debounceMs: Long): Boolean {
        val guard = debounceMs.coerceIn(100L, 2000L)
        return (nowMs - lastTriggerTimeMs) >= guard
    }
}
