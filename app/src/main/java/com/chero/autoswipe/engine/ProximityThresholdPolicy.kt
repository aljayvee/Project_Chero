package com.chero.autoswipe.engine

/**
 * Pure-Kotlin proximity reading classifier covering Android's wide mix of sensor HAL behaviors:
 * - Binary sensors (`0/5 cm`, `0/1`, `0/8 cm`)
 * - Discrete sensors whose NEAR reading is `5.0f` while `maximumRange` is `8.0f` or `10.0f`
 * - Buggy OEM HALs reporting `maximumRange <= 0f`
 * - Fine-grained continuous distance sensors (`resolution < 1.0f` and `maximumRange > 5.0f`)
 *   with hysteresis to prevent chatter around the 5 cm boundary
 */
object ProximityThresholdPolicy {

    const val CONTINUOUS_ENTER_NEAR_CM = 4.5f
    const val CONTINUOUS_EXIT_FAR_CM = 5.5f

    fun isNear(
        distance: Float,
        maximumRange: Float,
        resolution: Float,
        currentlyNear: Boolean
    ): Boolean {
        if (distance.isNaN()) return currentlyNear
        if (maximumRange <= 0f) {
            return distance <= 0f
        }
        if (distance <= 0f) {
            return true
        }
        if (distance >= maximumRange) {
            return false
        }
        // Binary or coarse discrete sensors (e.g. 0/5, 0/1, 0/8, 5/8): anything strictly below maxRange is NEAR
        if (maximumRange <= 5.0f || resolution >= 1.0f || resolution <= 0f) {
            return distance < maximumRange
        }
        // Fine-grained continuous distance sensor (e.g. 0..10 cm in 0.1 cm steps): apply hysteresis
        val enterThreshold = minOf(CONTINUOUS_ENTER_NEAR_CM, maximumRange)
        val exitThreshold = minOf(CONTINUOUS_EXIT_FAR_CM, maximumRange)
        return if (currentlyNear) {
            distance <= exitThreshold
        } else {
            distance < enterThreshold
        }
    }
}
