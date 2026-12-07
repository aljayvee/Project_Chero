package com.chero.autoswipe.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import com.chero.autoswipe.data.CheroSettings
import kotlin.random.Random

/**
 * Dispatches smooth, natural vertical swipe-up gestures and targeted Skip/Close button taps
 * via AccessibilityService.dispatchGesture.
 */
object SwipeGestureExecutor {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun performSwipeUp(
        service: AccessibilityService,
        settings: CheroSettings,
        onComplete: (Boolean) -> Unit = {}
    ) {
        performVerticalSwipe(service, settings, reverse = false, onComplete = onComplete)
    }

    /**
     * Mirror of [performSwipeUp] along the same calibrated path, used to go back to the
     * previous video when the user undoes an automatic skip.
     */
    fun performSwipeDown(
        service: AccessibilityService,
        settings: CheroSettings,
        onComplete: (Boolean) -> Unit = {}
    ) {
        performVerticalSwipe(service, settings, reverse = true, onComplete = onComplete)
    }

    private fun performVerticalSwipe(
        service: AccessibilityService,
        settings: CheroSettings,
        reverse: Boolean,
        onComplete: (Boolean) -> Unit
    ) {
        val (width, height) = getScreenDimensions(service)
        if (width <= 0 || height <= 0) {
            onComplete(false)
            return
        }

        // Stay around horizontal center-left (45%..53%) away from right-side Like/Comment icons
        val startX = width * (0.45f + Random.nextFloat() * 0.08f)
        val midX = startX + width * ((Random.nextFloat() - 0.5f) * 0.04f)
        val endX = startX + width * ((Random.nextFloat() - 0.5f) * 0.05f)

        val jitterY = height * ((Random.nextFloat() - 0.5f) * 0.03f)
        val lowerY = (height * settings.swipeStartYFraction.coerceIn(0.55f, 0.88f) + jitterY)
            .coerceIn(height * 0.52f, height * 0.90f)
        val upperY = (height * settings.swipeEndYFraction.coerceIn(0.12f, 0.45f) + jitterY)
            .coerceIn(height * 0.10f, height * 0.48f)
        val startY = if (reverse) upperY else lowerY
        val endY = if (reverse) lowerY else upperY
        val durationMs = (settings.swipeDurationMs + Random.nextLong(-20L, 25L)).coerceIn(150L, 700L)

        val path = Path().apply {
            moveTo(startX, startY)
            quadTo(midX, (startY + endY) * 0.5f, endX, endY)
        }

        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        val dispatched = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    triggerFeedback(service, settings)
                    onComplete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onComplete(false)
                }
            },
            null
        )

        if (!dispatched) {
            onComplete(false)
        }
    }

    fun performTap(
        service: AccessibilityService,
        x: Float,
        y: Float,
        settings: CheroSettings,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val (width, height) = getScreenDimensions(service)
        if (width <= 0 || height <= 0) {
            onComplete(false)
            return
        }

        val safeX = (x + (Random.nextFloat() - 0.5f) * 6f).coerceIn(4f, (width - 4).toFloat())
        val safeY = (y + (Random.nextFloat() - 0.5f) * 6f).coerceIn(4f, (height - 4).toFloat())
        val durationMs = Random.nextLong(45L, 75L)

        val path = Path().apply {
            moveTo(safeX, safeY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        val dispatched = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    triggerFeedback(service, settings)
                    onComplete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onComplete(false)
                }
            },
            null
        )

        if (!dispatched) {
            onComplete(false)
        }
    }

    /**
     * Taps the safe middle-left video canvas (away from right-edge engagement buttons and bottom
     * captions) to toggle video Play / Pause in short-form and drama apps.
     */
    fun performCenterTap(
        service: AccessibilityService,
        settings: CheroSettings,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val (width, height) = getScreenDimensions(service)
        if (width <= 0 || height <= 0) {
            onComplete(false)
            return
        }
        performTap(
            service = service,
            x = width * 0.46f,
            y = height * 0.46f,
            settings = settings,
            onComplete = onComplete
        )
    }

    private fun getScreenDimensions(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = context.resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }
    }

    /**
     * Light feedback fired at 1.2s of holding a hand over the wave sensor so the user knows they
     * can lift their hand to pause or resume, whether the phone is in-hand or propped on a stand.
     */
    fun triggerHoldReadyCue(context: Context, settings: CheroSettings) {
        if (settings.soundOnSwipe) {
            try {
                val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 42)
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 75)
                mainHandler.postDelayed(
                    {
                        try {
                            tone.release()
                        } catch (_: Throwable) {
                        }
                    },
                    160L
                )
            } catch (_: Throwable) {
            }
        }

        if (settings.vibrateOnSwipe) {
            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                vibrator.vibrate(VibrationEffect.createOneShot(22L, VibrationEffect.DEFAULT_AMPLITUDE))
            } catch (_: Throwable) {
            }
        }
    }

    private fun triggerFeedback(context: Context, settings: CheroSettings) {
        if (settings.soundOnSwipe) {
            try {
                val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
                tone.startTone(ToneGenerator.TONE_PROP_ACK, 120)
                mainHandler.postDelayed(
                    {
                        try {
                            tone.release()
                        } catch (_: Throwable) {
                        }
                    },
                    220L
                )
            } catch (_: Throwable) {
            }
        }

        if (settings.vibrateOnSwipe) {
            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            } catch (_: Throwable) {
            }
        }
    }
}
