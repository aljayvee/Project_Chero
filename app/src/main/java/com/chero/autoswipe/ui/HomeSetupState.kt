package com.chero.autoswipe.ui

enum class SetupStepStatus {
    ACTIVE,
    UPCOMING,
    COMPLETED
}

data class HomeSetupUiState(
    val requiresRestrictedSettingsStep: Boolean,
    val permissionsStepStatus: SetupStepStatus,
    val accessibilityStepStatus: SetupStepStatus
)

object HomeSetupStateResolver {
    private const val ANDROID_13_API_LEVEL = 33

    fun resolve(
        sdkInt: Int,
        hasOpenedAppPermissions: Boolean
    ): HomeSetupUiState {
        val requiresStep1 = sdkInt >= ANDROID_13_API_LEVEL
        if (!requiresStep1) {
            return HomeSetupUiState(
                requiresRestrictedSettingsStep = false,
                permissionsStepStatus = SetupStepStatus.COMPLETED,
                accessibilityStepStatus = SetupStepStatus.ACTIVE
            )
        }
        return if (hasOpenedAppPermissions) {
            HomeSetupUiState(
                requiresRestrictedSettingsStep = true,
                permissionsStepStatus = SetupStepStatus.COMPLETED,
                accessibilityStepStatus = SetupStepStatus.ACTIVE
            )
        } else {
            HomeSetupUiState(
                requiresRestrictedSettingsStep = true,
                permissionsStepStatus = SetupStepStatus.ACTIVE,
                accessibilityStepStatus = SetupStepStatus.UPCOMING
            )
        }
    }
}
