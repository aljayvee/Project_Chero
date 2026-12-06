package com.chero.autoswipe.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

enum class OnboardingTarget {
    HOME_STATUS,
    HOME_OPTIONS,
    ACTIVITY_TEACH,
    ACTIVITY_AD_WORDS,
    SETTINGS_TIMING
}

sealed interface OnboardingStage {
    data object Inactive : OnboardingStage
    data object LegalConsent : OnboardingStage
    data object Welcome : OnboardingStage
    data class TourStep(val index: Int) : OnboardingStage
}

data class OnboardingStepSpec(
    val target: OnboardingTarget,
    val tabIndex: Int,
    val activitySegment: Int? = null,
    val scrollItemIndex: Int = 0,
    val title: String,
    val description: String,
    val interactiveHint: String? = null
)

object OnboardingTour {
    val steps: List<OnboardingStepSpec> = listOf(
        OnboardingStepSpec(
            target = OnboardingTarget.HOME_STATUS,
            tabIndex = 0,
            scrollItemIndex = 0,
            title = "Turn on and start watching",
            description = "Tap the dark button here to turn on Auto-Swipe, or open TikTok right away once Chero is ready.",
            interactiveHint = "You can tap the highlighted button now or press Next."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.HOME_OPTIONS,
            tabIndex = 0,
            scrollItemIndex = 2,
            title = "Pick your hands-free options",
            description = "Choose whether to keep your screen awake, play a soft beep when skipping, or show the small movable button over TikTok.",
            interactiveHint = "Try toggling any switch directly, or tap Next."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.ACTIVITY_TEACH,
            tabIndex = 1,
            activitySegment = 0,
            scrollItemIndex = 0,
            title = "Teach Chero any new ad",
            description = "If an ad ever does not skip, tap Save Ad Text on the floating button in TikTok. Those words show up here so you can add them in one tap."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.ACTIVITY_AD_WORDS,
            tabIndex = 1,
            activitySegment = 1,
            scrollItemIndex = 0,
            title = "Manage saved ad words",
            description = "Chero already knows common ad words and Skip buttons. Open any group here to add or remove words anytime."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.SETTINGS_TIMING,
            tabIndex = 2,
            scrollItemIndex = 1,
            title = "Tune timing and test a swipe",
            description = "Adjust how quickly Chero skips ads and how long it waits between episodes, then tap Try a Test Swipe below to see it work."
        )
    )

    fun initialStage(
        hasAcceptedLegalTerms: Boolean,
        hasCompletedOnboarding: Boolean
    ): OnboardingStage = when {
        !hasAcceptedLegalTerms -> OnboardingStage.LegalConsent
        !hasCompletedOnboarding -> OnboardingStage.Welcome
        else -> OnboardingStage.Inactive
    }

    fun afterLegalAccepted(hasCompletedOnboarding: Boolean): OnboardingStage =
        if (hasCompletedOnboarding) OnboardingStage.Inactive else OnboardingStage.Welcome

    fun startTour(): OnboardingStage = OnboardingStage.TourStep(0)

    fun next(stage: OnboardingStage): OnboardingStage = when (stage) {
        OnboardingStage.Inactive -> OnboardingStage.Inactive
        OnboardingStage.LegalConsent -> OnboardingStage.Welcome
        OnboardingStage.Welcome -> OnboardingStage.TourStep(0)
        is OnboardingStage.TourStep -> {
            val nextIdx = stage.index + 1
            if (nextIdx < steps.size) OnboardingStage.TourStep(nextIdx) else OnboardingStage.Inactive
        }
    }

    fun previous(stage: OnboardingStage): OnboardingStage = when (stage) {
        OnboardingStage.Inactive -> OnboardingStage.Inactive
        OnboardingStage.LegalConsent -> OnboardingStage.LegalConsent
        OnboardingStage.Welcome -> OnboardingStage.Inactive
        is OnboardingStage.TourStep -> {
            if (stage.index > 0) OnboardingStage.TourStep(stage.index - 1) else OnboardingStage.Inactive
        }
    }
}

@Stable
class OnboardingTargetRegistry {
    private val bounds = mutableStateMapOf<OnboardingTarget, Rect>()

    fun register(target: OnboardingTarget, rect: Rect) {
        if (rect.width > 0f && rect.height > 0f) {
            bounds[target] = rect
        }
    }

    fun get(target: OnboardingTarget): Rect? = bounds[target]
}

fun Modifier.onboardingTarget(
    target: OnboardingTarget,
    registry: OnboardingTargetRegistry?
): Modifier {
    if (registry == null) return this
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            registry.register(target, coords.boundsInRoot())
        }
    }
}
