package com.chero.autoswipe.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityThresholdPolicyTest {

    @Test
    fun `handles standard binary proximity sensors`() {
        // 0/5 cm binary sensor
        assertTrue(ProximityThresholdPolicy.isNear(distance = 0f, maximumRange = 5f, resolution = 5f, currentlyNear = false))
        assertFalse(ProximityThresholdPolicy.isNear(distance = 5f, maximumRange = 5f, resolution = 5f, currentlyNear = true))

        // 0/1 binary sensor
        assertTrue(ProximityThresholdPolicy.isNear(distance = 0f, maximumRange = 1f, resolution = 1f, currentlyNear = false))
        assertFalse(ProximityThresholdPolicy.isNear(distance = 1f, maximumRange = 1f, resolution = 1f, currentlyNear = true))
    }

    @Test
    fun `handles discrete 5-of-8 sensors and zero maxRange buggy HALs`() {
        // Discrete sensor reporting 5.0 cm for NEAR and 8.0 cm for FAR
        assertTrue(ProximityThresholdPolicy.isNear(distance = 5f, maximumRange = 8f, resolution = 1f, currentlyNear = false))
        assertFalse(ProximityThresholdPolicy.isNear(distance = 8f, maximumRange = 8f, resolution = 1f, currentlyNear = true))

        // Buggy HAL reporting maxRange = 0f
        assertTrue(ProximityThresholdPolicy.isNear(distance = 0f, maximumRange = 0f, resolution = 0f, currentlyNear = false))
        assertFalse(ProximityThresholdPolicy.isNear(distance = 1f, maximumRange = 0f, resolution = 0f, currentlyNear = true))
    }

    @Test
    fun `applies hysteresis on fine-grained continuous sensors`() {
        // Continuous 0..10 cm sensor with 0.1 cm resolution
        assertFalse(ProximityThresholdPolicy.isNear(distance = 6.0f, maximumRange = 10f, resolution = 0.1f, currentlyNear = false))
        assertFalse(ProximityThresholdPolicy.isNear(distance = 4.8f, maximumRange = 10f, resolution = 0.1f, currentlyNear = false))
        assertTrue(ProximityThresholdPolicy.isNear(distance = 4.2f, maximumRange = 10f, resolution = 0.1f, currentlyNear = false))

        // Stays NEAR inside hysteresis band (4.5..5.5 cm) until exceeding 5.5 cm
        assertTrue(ProximityThresholdPolicy.isNear(distance = 5.0f, maximumRange = 10f, resolution = 0.1f, currentlyNear = true))
        assertFalse(ProximityThresholdPolicy.isNear(distance = 5.6f, maximumRange = 10f, resolution = 0.1f, currentlyNear = true))
    }
}
