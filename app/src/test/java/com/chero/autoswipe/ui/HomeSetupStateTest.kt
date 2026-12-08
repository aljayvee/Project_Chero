package com.chero.autoswipe.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSetupStateTest {

    @Test
    fun `Android 13 plus starts with App Permissions active and Turn On Auto-Swipe upcoming`() {
        for (sdk in listOf(33, 34, 35)) {
            val state = HomeSetupStateResolver.resolve(
                sdkInt = sdk,
                hasOpenedAppPermissions = false
            )
            assertTrue("API $sdk should require Step 1", state.requiresRestrictedSettingsStep)
            assertEquals(SetupStepStatus.ACTIVE, state.permissionsStepStatus)
            assertEquals(SetupStepStatus.UPCOMING, state.accessibilityStepStatus)
        }
    }

    @Test
    fun `Android 13 plus marks Step 1 completed and promotes Step 2 after App Permissions opened`() {
        val state = HomeSetupStateResolver.resolve(
            sdkInt = 34,
            hasOpenedAppPermissions = true
        )
        assertTrue(state.requiresRestrictedSettingsStep)
        assertEquals(SetupStepStatus.COMPLETED, state.permissionsStepStatus)
        assertEquals(SetupStepStatus.ACTIVE, state.accessibilityStepStatus)
    }

    @Test
    fun `Android 12 and older skips restricted settings step and highlights Turn On Auto-Swipe`() {
        for (sdk in listOf(26, 29, 31, 32)) {
            val state = HomeSetupStateResolver.resolve(
                sdkInt = sdk,
                hasOpenedAppPermissions = false
            )
            assertFalse("API $sdk should not require Step 1", state.requiresRestrictedSettingsStep)
            assertEquals(SetupStepStatus.COMPLETED, state.permissionsStepStatus)
            assertEquals(SetupStepStatus.ACTIVE, state.accessibilityStepStatus)
        }
    }
}
