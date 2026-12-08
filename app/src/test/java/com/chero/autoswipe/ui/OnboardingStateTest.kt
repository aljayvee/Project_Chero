package com.chero.autoswipe.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingStateTest {

    @Test
    fun `initialStage routes directly to setup after legal consent without forcing tour`() {
        assertEquals(
            OnboardingStage.LegalConsent,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = false, hasCompletedOnboarding = false)
        )
        assertEquals(
            OnboardingStage.LegalConsent,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = false, hasCompletedOnboarding = true)
        )
        assertEquals(
            OnboardingStage.Inactive,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = true, hasCompletedOnboarding = false)
        )
        assertEquals(
            OnboardingStage.Inactive,
            OnboardingTour.initialStage(hasAcceptedLegalTerms = true, hasCompletedOnboarding = true)
        )
    }

    @Test
    fun `afterLegalAccepted goes straight to Home setup for both new and returning users`() {
        assertEquals(
            OnboardingStage.Inactive,
            OnboardingTour.afterLegalAccepted(hasCompletedOnboarding = false)
        )
        assertEquals(
            OnboardingStage.Inactive,
            OnboardingTour.afterLegalAccepted(hasCompletedOnboarding = true)
        )
    }

    @Test
    fun `stepsFor hides Home options step while service is disconnected`() {
        val setupSteps = OnboardingTour.stepsFor(serviceConnected = false)
        assertEquals(4, setupSteps.size)
        assertFalse(setupSteps.any { it.target == OnboardingTarget.HOME_OPTIONS })

        val activeSteps = OnboardingTour.stepsFor(serviceConnected = true)
        assertEquals(5, activeSteps.size)
        assertTrue(activeSteps.any { it.target == OnboardingTarget.HOME_OPTIONS })
    }

    @Test
    fun `tour defines 5 ordered steps spanning Home, Rules, and the settings menu`() {
        val steps = OnboardingTour.steps
        assertEquals(5, steps.size)
        assertEquals(0, steps[0].tabIndex)
        assertEquals(OnboardingTarget.HOME_STATUS, steps[0].target)
        assertEquals(0, steps[1].tabIndex)
        assertEquals(OnboardingTarget.HOME_OPTIONS, steps[1].target)
        assertEquals(1, steps[2].tabIndex)
        assertEquals(0, steps[2].rulesSegment)
        assertEquals(OnboardingTarget.RULES_TEACH, steps[2].target)
        assertEquals(1, steps[3].tabIndex)
        assertEquals(1, steps[3].rulesSegment)
        assertEquals(OnboardingTarget.RULES_KEYWORDS, steps[3].target)
        // The settings (gear) button lives in the header, shown over the Home tab
        assertEquals(0, steps[4].tabIndex)
        assertEquals(OnboardingTarget.SETTINGS_CATEGORIES, steps[4].target)
    }

    @Test
    fun `next advances through manual welcome and all 5 steps then becomes inactive`() {
        assertEquals(OnboardingStage.Inactive, OnboardingTour.next(OnboardingStage.LegalConsent))
        var stage: OnboardingStage = OnboardingStage.Welcome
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
    fun `privacy cannot open and agreement stays locked until terms are read to the end`() {
        var progress = LegalReadingProgress()
        assertEquals(LegalDocumentType.TERMS, progress.page)
        assertFalse(progress.canOpenPrivacy)
        assertFalse(progress.canAgree)

        // Skipping ahead without reading the Terms does nothing
        assertEquals(progress, progress.openPrivacy())
        // Privacy can't be marked read before the Terms
        assertEquals(progress, progress.markReadToEnd(LegalDocumentType.PRIVACY))

        progress = progress.markReadToEnd(LegalDocumentType.TERMS)
        assertTrue(progress.canOpenPrivacy)
        assertFalse(progress.canAgree)

        progress = progress.openPrivacy()
        assertEquals(LegalDocumentType.PRIVACY, progress.page)
        assertFalse(progress.canAgree)

        progress = progress.markReadToEnd(LegalDocumentType.PRIVACY)
        assertTrue(progress.canAgree)

        // Going back to re-read the Terms keeps both documents marked as read
        progress = progress.backToTerms()
        assertEquals(LegalDocumentType.TERMS, progress.page)
        assertTrue(progress.canAgree)
    }

    @Test
    fun `hasReachedEnd requires measured content scrolled to within tolerance of the end`() {
        // Not measured yet
        assertFalse(LegalReadingProgress.hasReachedEnd(0, Int.MAX_VALUE, 24))
        // Content fits on screen without scrolling
        assertTrue(LegalReadingProgress.hasReachedEnd(0, 0, 24))
        // Top and middle of a long document
        assertFalse(LegalReadingProgress.hasReachedEnd(0, 5_000, 24))
        assertFalse(LegalReadingProgress.hasReachedEnd(2_500, 5_000, 24))
        // Within tolerance of the end, and at the end
        assertTrue(LegalReadingProgress.hasReachedEnd(4_980, 5_000, 24))
        assertTrue(LegalReadingProgress.hasReachedEnd(5_000, 5_000, 24))
        // Negative tolerance is treated as zero
        assertFalse(LegalReadingProgress.hasReachedEnd(4_999, 5_000, -10))
    }

    @Test
    fun `settings sidebar hierarchy gives every group pages and every page distinct sections`() {
        SettingsGroup.entries.forEach { group ->
            assertTrue(
                "${group.title} has no pages",
                SettingsCategory.entries.any { it.group == group }
            )
        }
        SettingsCategory.entries.forEach { category ->
            assertTrue("${category.title} has no sections", category.sections.isNotEmpty())
            assertEquals(
                "${category.title} repeats a section name",
                category.sections.size,
                category.sections.toSet().size
            )
        }
        assertEquals(SettingsCategory.DETECTION_TIMING, SettingsCategory.Default)
    }

    @Test
    fun `legal content provides summary points, terms, and privacy sections`() {
        assertTrue(LegalContent.summaryPoints.isNotEmpty())
        assertTrue(LegalContent.termsSections.isNotEmpty())
        assertTrue(LegalContent.privacySections.isNotEmpty())
    }
}
