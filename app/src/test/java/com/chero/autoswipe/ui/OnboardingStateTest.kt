package com.chero.autoswipe.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingStateTest {

    @Test
    fun `initialStage routes fresh, upgrading, and returning users correctly`() {
        assertEquals(
            OnboardingStage.LegalConsent,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = false, hasCompletedOnboarding = false)
        )
        assertEquals(
            OnboardingStage.LegalConsent,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = false, hasCompletedOnboarding = true)
        )
        assertEquals(
            OnboardingStage.Welcome,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = true, hasCompletedOnboarding = false)
        )
        assertEquals(
            OnboardingStage.Inactive,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = true, hasCompletedOnboarding = true)
        )
    }

    @Test
    fun `afterLegalAccepted continues to Welcome for new users and Home for existing users`() {
        assertEquals(
            OnboardingStage.Welcome,
            OnboardingTour.afterLegalAccepted(hasCompletedOnboarding = false)
        )
        assertEquals(
            OnboardingStage.Inactive,
            OnboardingTour.afterLegalAccepted(hasCompletedOnboarding = true)
        )
    }

    @Test
    fun `tour defines 5 ordered steps spanning Home, Activity, and Settings`() {
        val steps = OnboardingTour.steps
        assertEquals(5, steps.size)
        assertEquals(0, steps[0].tabIndex)
        assertEquals(OnboardingTarget.HOME_STATUS, steps[0].target)
        assertEquals(0, steps[1].tabIndex)
        assertEquals(OnboardingTarget.HOME_OPTIONS, steps[1].target)
        assertEquals(1, steps[2].tabIndex)
        assertEquals(0, steps[2].activitySegment)
        assertEquals(OnboardingTarget.ACTIVITY_TEACH, steps[2].target)
        assertEquals(1, steps[3].tabIndex)
        assertEquals(1, steps[3].activitySegment)
        assertEquals(OnboardingTarget.ACTIVITY_AD_WORDS, steps[3].target)
        assertEquals(2, steps[4].tabIndex)
        assertEquals(OnboardingTarget.SETTINGS_TIMING, steps[4].target)
    }

    @Test
    fun `next advances through legal consent, welcome, and all 5 steps then becomes inactive`() {
        var stage: OnboardingStage = OnboardingStage.LegalConsent
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.Welcome, stage)
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.TourStep(0), stage)
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.TourStep(1), stage)
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.TourStep(2), stage)
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.TourStep(3), stage)
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.TourStep(4), stage)
        stage = OnboardingTour.next(stage)
        assertEquals(OnboardingStage.Inactive, stage)
    }

    @Test
    fun `previous steps backward cleanly and does not bypass LegalConsent`() {
        assertEquals(OnboardingStage.TourStep(3), OnboardingTour.previous(OnboardingStage.TourStep(4)))
        assertEquals(OnboardingStage.TourStep(0), OnboardingTour.previous(OnboardingStage.TourStep(1)))
        assertEquals(OnboardingStage.Inactive, OnboardingTour.previous(OnboardingStage.TourStep(0)))
        assertEquals(OnboardingStage.Inactive, OnboardingTour.previous(OnboardingStage.Welcome))
        assertEquals(OnboardingStage.LegalConsent, OnboardingTour.previous(OnboardingStage.LegalConsent))
    }

    @Test
    fun `legal content provides summary points, terms, and privacy sections`() {
        assertTrue(LegalContent.summaryPoints.isNotEmpty())
        assertTrue(LegalContent.termsSections.isNotEmpty())
        assertTrue(LegalContent.privacySections.isNotEmpty())
    }
}
