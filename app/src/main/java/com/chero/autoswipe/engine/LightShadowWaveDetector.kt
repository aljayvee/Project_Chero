package com.chero.autoswipe.engine

/**
 * Pure-Kotlin ambient-light shadow wave detector.
 *
 * Many modern phones ship virtual or call-only proximity sensors that stay silent when propped on
 * a stand. Their real hardware ambient light sensor (`TYPE_LIGHT`) still responds immediately when
 * a hand passes over the top bezel in indoor lighting.
 *
 * Outputs `true` on shadow entry (NEAR) and `false` on shadow exit (FAR), or `null` when state
 * did not change. Designed to feed directly into [ProximityWaveDetector].
 */
class LightShadowWaveDetector {

    companion object {
        /** Below this ambient level (dim/dark room), light shadow detection stays silent. */
        const val MIN_BASELINE_LUX = 20.0f
        /** Enter shadow when lux drops to <= 35% of rolling baseline... */
        const val SHADOW_ENTER_RATIO = 0.35f
        /** ...and drops by at least 14 lux (rejects body-shadow drift in dim rooms). */
        const val MIN_ABSOLUTE_DROP_LUX = 14.0f
        /** Exit shadow when lux recovers to >= 72% of pre-shadow baseline (hysteresis). */
        const val SHADOW_EXIT_RATIO = 0.72f
        /** If light stays dim longer than this (e.g. room lights turned off), rebaseline cleanly. */
        const val MAX_SHADOW_DURATION_MS = ProximityWaveDetector.HOLD_PAUSE_MAX_MS
        /** Slow EMA factor for tracking gradual daylight / room-brightness drift while FAR. */
        private const val BASELINE_ALPHA_NORMAL = 0.12f
        /** Faster upward adaptation when room lights are switched ON so waves work right away. */
        private const val BASELINE_ALPHA_BRIGHTEN = 0.45f
    }

    var baselineLux: Float = 0f
        private set

    var lastLux: Float = 0f
        private set

    var inShadow: Boolean = false
        private set

    private var initialized: Boolean = false
    private var preShadowBaselineLux: Float = 0f
    private var shadowStartedAtMs: Long = 0L

    fun reset() {
        initialized = false
        baselineLux = 0f
        lastLux = 0f
        inShadow = false
        preShadowBaselineLux = 0f
        shadowStartedAtMs = 0L
    }

    /**
     * Feeds a new lux sample and monotonic timestamp.
     * @return `true` when entering shadow (NEAR), `false` when exiting shadow (FAR), or `null` if unchanged.
     */
    fun onLightChanged(lux: Float, timestampMs: Long): Boolean? {
        if (lux.isNaN() || lux < 0f) return null
        lastLux = lux

        if (!initialized) {
            initialized = true
            baselineLux = lux
            inShadow = false
            return null
        }

        if (!inShadow) {
            val dropLux = baselineLux - lux
            val isSharpShadowDrop = baselineLux >= MIN_BASELINE_LUX &&
                lux <= baselineLux * SHADOW_ENTER_RATIO &&
                dropLux >= MIN_ABSOLUTE_DROP_LUX

            if (isSharpShadowDrop) {
                inShadow = true
                preShadowBaselineLux = baselineLux
                shadowStartedAtMs = timestampMs
                return true
            }

            // Smoothly track ambient lighting changes while uncovered
            val alpha = if (lux > baselineLux * 1.4f) BASELINE_ALPHA_BRIGHTEN else BASELINE_ALPHA_NORMAL
            baselineLux = baselineLux * (1f - alpha) + lux * alpha
            return null
        }

        // Currently in shadow
        val elapsed = (timestampMs - shadowStartedAtMs).coerceAtLeast(0L)
        if (elapsed > MAX_SHADOW_DURATION_MS) {
            // Room lights were turned off or sensor stayed covered -> rebaseline to new darker level
            inShadow = false
            baselineLux = lux
            preShadowBaselineLux = 0f
            shadowStartedAtMs = 0L
            return false
        }

        val recoveryThreshold = preShadowBaselineLux * SHADOW_EXIT_RATIO
        if (lux >= recoveryThreshold) {
            inShadow = false
            baselineLux = preShadowBaselineLux * 0.7f + lux * 0.3f
            preShadowBaselineLux = 0f
            shadowStartedAtMs = 0L
            return false
        }

        return null
    }

    /**
     * Called when [ProximityWaveDetector] times out a prolonged cover (`> 3000ms`), because
     * `TYPE_LIGHT` is an on-change sensor and may not emit another event after room lights go dark.
     */
    fun onCoverTimedOut() {
        if (!inShadow) return
        inShadow = false
        baselineLux = lastLux
        preShadowBaselineLux = 0f
        shadowStartedAtMs = 0L
    }
}
