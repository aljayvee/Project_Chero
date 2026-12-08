package com.chero.autoswipe.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

enum class OnboardingTarget {
    HOME_STATUS,
    HOME_OPTIONS,
    RULES_TEACH,
    RULES_KEYWORDS,
    SETTINGS_CATEGORIES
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
    val rulesSegment: Int? = null,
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
            title = "Set up and start watching",
            description = "Follow the 2 setup steps to turn on Auto-Swipe. Once enabled, launch your video app or pause anytime from here.",
            interactiveHint = "You can tap the highlighted control now or press Next."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.HOME_OPTIONS,
            tabIndex = 0,
            scrollItemIndex = 2,
            title = "Everyday hands-free controls",
            description = "Keep your screen awake, wave your hand to swipe, mute video ads, or show the floating button. Set a sleep timer from the row above.",
            interactiveHint = "Try toggling any switch directly, or tap Next."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.RULES_TEACH,
            tabIndex = 1,
            rulesSegment = 0,
            scrollItemIndex = 0,
            title = "Teach Chero any ad button",
            description = "If an icon-only X or ad slips through, capture the screen from the floating pill or import a screenshot here to teach Chero in one tap."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.RULES_KEYWORDS,
            tabIndex = 1,
            rulesSegment = 1,
            scrollItemIndex = 1,
            title = "Manage keyword rules & packs",
            description = "Open any list to add or remove ad phrases, load regional language packs, or customize rules for a specific app."
        ),
        OnboardingStepSpec(
            target = OnboardingTarget.SETTINGS_CATEGORIES,
            tabIndex = 0,
            scrollItemIndex = 0,
            title = "Every setting in one menu",
            description = "Tap the gear next to Chero to open Settings. Everything is grouped into Watching, Hands-free, Look & sound, and App. Tap a page, or one of its sections to jump straight there. Inside a page, tap its name to switch pages."
        )
    )

    fun stepsFor(serviceConnected: Boolean): List<OnboardingStepSpec> =
        if (serviceConnected) steps else steps.filterNot { it.target == OnboardingTarget.HOME_OPTIONS }

    fun initialStage(
        hasAcceptedLegalTerms: Boolean,
        hasCompletedOnboarding: Boolean
    ): OnboardingStage = when {
        !hasAcceptedLegalTerms -> OnboardingStage.LegalConsent
        else -> OnboardingStage.Inactive
    }

    fun afterLegalAccepted(hasCompletedOnboarding: Boolean): OnboardingStage =
        OnboardingStage.Inactive

    fun startTour(): OnboardingStage = OnboardingStage.TourStep(0)

    fun next(stage: OnboardingStage, totalSteps: Int = steps.size): OnboardingStage = when (stage) {
        OnboardingStage.Inactive -> OnboardingStage.Inactive
        OnboardingStage.LegalConsent -> OnboardingStage.Inactive
        OnboardingStage.Welcome -> OnboardingStage.TourStep(0)
        is OnboardingStage.TourStep -> {
            val nextIdx = stage.index + 1
            if (nextIdx < totalSteps) OnboardingStage.TourStep(nextIdx) else OnboardingStage.Inactive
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

/**
 * Mandatory read-to-the-end gate for first-run consent: the Terms must be scrolled to the end
 * before the Privacy Policy opens, and both must be read to the end before the agreement
 * modal can appear.
 */
data class LegalReadingProgress(
    val page: LegalDocumentType = LegalDocumentType.TERMS,
    val termsReadToEnd: Boolean = false,
    val privacyReadToEnd: Boolean = false
) {
    val canOpenPrivacy: Boolean get() = termsReadToEnd
    val canAgree: Boolean get() = termsReadToEnd && privacyReadToEnd

    fun markReadToEnd(document: LegalDocumentType): LegalReadingProgress = when (document) {
        LegalDocumentType.TERMS -> copy(termsReadToEnd = true)
        LegalDocumentType.PRIVACY -> if (termsReadToEnd) copy(privacyReadToEnd = true) else this
    }

    fun openPrivacy(): LegalReadingProgress =
        if (canOpenPrivacy) copy(page = LegalDocumentType.PRIVACY) else this

    fun backToTerms(): LegalReadingProgress = copy(page = LegalDocumentType.TERMS)

    companion object {
        /**
         * True once [scrollValue] is within [tolerancePx] of the end. A document that fits on
         * screen without scrolling counts as read. [Int.MAX_VALUE] means the scroll container
         * has not been measured yet, so nothing has been read.
         */
        fun hasReachedEnd(scrollValue: Int, maxScroll: Int, tolerancePx: Int): Boolean = when {
            maxScroll == Int.MAX_VALUE -> false
            maxScroll <= 0 -> true
            else -> scrollValue >= maxScroll - tolerancePx.coerceAtLeast(0)
        }

        val Saver = listSaver<LegalReadingProgress, Any>(
            save = { listOf(it.page.name, it.termsReadToEnd, it.privacyReadToEnd) },
            restore = { saved ->
                LegalReadingProgress(
                    page = LegalDocumentType.entries.firstOrNull { it.name == saved[0] }
                        ?: LegalDocumentType.TERMS,
                    termsReadToEnd = saved[1] as Boolean,
                    privacyReadToEnd = saved[2] as Boolean
                )
            }
        )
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
