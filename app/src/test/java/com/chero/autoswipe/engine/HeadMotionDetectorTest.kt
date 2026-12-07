package com.chero.autoswipe.engine

import com.chero.autoswipe.data.HeadGesture
import com.chero.autoswipe.data.HeadMotionSensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadMotionDetectorTest {

    private fun calibrate(
        detector: HeadMotionDetector,
        yaw: Float = 0f,
        pitch: Float = 0f,
        startMs: Long = 1_000L,
        sensitivity: HeadMotionSensitivity = HeadMotionSensitivity.BALANCED
    ): Long {
        var t = startMs
        repeat(HeadMotionDetector.CALIBRATION_SAMPLES) {
            val d = detector.onPose(HeadPoseSample(yaw, pitch, t), sensitivity)
            assertNull(d.triggeredGesture)
            t += 100L
        }
        return t
    }

    @Test
    fun calibratesTiltedRestingPostureAndTriggersTurnRightAfterHold() {
        val detector = HeadMotionDetector()
        val sens = HeadMotionSensitivity.BALANCED // yaw=18, hold=260ms
        // User reclined in bed: natural resting head is yaw=+10, pitch=-14
        var t = calibrate(detector, yaw = 10f, pitch = -14f, sensitivity = sens)

        // Small turn (+12 from baseline = 22 absolute) stays below 18 deg threshold
        val smallTurn = detector.onPose(HeadPoseSample(22f, -14f, t), sens)
        assertNull(smallTurn.triggeredGesture)
        assertNull(smallTurn.activeCandidate)
        t += 100L

        // Deliberate turn right (+22 from baseline = 32 absolute) starts hold
        val startHold = detector.onPose(HeadPoseSample(32f, -14f, t), sens)
        assertNull(startHold.triggeredGesture)
        assertEquals(HeadGesture.TURN_RIGHT, startHold.activeCandidate)
        assertEquals(0f, startHold.holdProgress, 0.01f)

        // Mid-hold (150ms < 260ms) does not trigger yet
        t += 150L
        val midHold = detector.onPose(HeadPoseSample(32f, -14f, t), sens)
        assertNull(midHold.triggeredGesture)
        assertTrue(midHold.holdProgress in 0.4f..0.7f)

        // Past holdConfirmMs (300ms >= 260ms) triggers TURN_RIGHT and latches
        t += 150L
        val fired = detector.onPose(HeadPoseSample(32f, -14f, t), sens)
        assertEquals(HeadGesture.TURN_RIGHT, fired.triggeredGesture)
        assertTrue(fired.isLatchedWaitingReturn)
        assertTrue(fired.inCooldown)
    }

    @Test
    fun briefTremorOrGlanceDoesNotTrigger() {
        val detector = HeadMotionDetector()
        val sens = HeadMotionSensitivity.STEADY // yaw=24, hold=420ms
        var t = calibrate(detector, sensitivity = sens)

        // Sudden 28-deg jerk right for 200ms then immediately back to neutral
        val jerk = detector.onPose(HeadPoseSample(28f, 0f, t), sens)
        assertNull(jerk.triggeredGesture)
        assertEquals(HeadGesture.TURN_RIGHT, jerk.activeCandidate)

        t += 200L
        val stillShort = detector.onPose(HeadPoseSample(28f, 0f, t), sens)
        assertNull(stillShort.triggeredGesture)

        t += 100L
        val returned = detector.onPose(HeadPoseSample(2f, 0f, t), sens)
        assertNull(returned.triggeredGesture)
        assertNull(returned.activeCandidate)
        assertFalse(returned.isLatchedWaitingReturn)
    }

    @Test
    fun latchPreventsRepeatedTriggersWhileLookingAwayAndRearmsAfterReturn() {
        val detector = HeadMotionDetector()
        val sens = HeadMotionSensitivity.LIGHT // yaw=13, hold=180ms, cooldown=1100ms
        var t = calibrate(detector, sensitivity = sens)

        // Trigger TURN_LEFT (-18 deg)
        detector.onPose(HeadPoseSample(-18f, 0f, t), sens)
        t += 200L
        val fired = detector.onPose(HeadPoseSample(-18f, 0f, t), sens)
        assertEquals(HeadGesture.TURN_LEFT, fired.triggeredGesture)

        // Keep looking left for 3 seconds (well past cooldown): must NEVER re-trigger
        repeat(15) {
            t += 200L
            val heldAway = detector.onPose(HeadPoseSample(-20f, 0f, t), sens)
            assertNull(heldAway.triggeredGesture)
            assertTrue(heldAway.isLatchedWaitingReturn)
        }

        // Return head to neutral -> clears latch
        t += 100L
        val centered = detector.onPose(HeadPoseSample(0f, 0f, t), sens)
        assertFalse(centered.isLatchedWaitingReturn)

        // Now a fresh nod down (-15 deg) triggers cleanly
        t += 100L
        detector.onPose(HeadPoseSample(0f, -15f, t), sens)
        t += 200L
        val nod = detector.onPose(HeadPoseSample(0f, -15f, t), sens)
        assertEquals(HeadGesture.NOD_DOWN, nod.triggeredGesture)
    }

    @Test
    fun disabledGesturesAreIgnoredAndDoNotLatch() {
        val detector = HeadMotionDetector()
        val sens = HeadMotionSensitivity.LIGHT
        val enabledOnlyTurn = setOf(HeadGesture.TURN_RIGHT, HeadGesture.TURN_LEFT)
        var t = calibrate(detector, sensitivity = sens)

        // Tilt up is disabled -> ignored even if held
        detector.onPose(HeadPoseSample(0f, 20f, t), sens, enabledOnlyTurn)
        t += 300L
        val tiltUp = detector.onPose(HeadPoseSample(0f, 20f, t), sens, enabledOnlyTurn)
        assertNull(tiltUp.triggeredGesture)
        assertFalse(tiltUp.isLatchedWaitingReturn)
    }

    @Test
    fun prolongedNoFaceRecalibratesGracefully() {
        val detector = HeadMotionDetector()
        val sens = HeadMotionSensitivity.BALANCED
        var t = calibrate(detector, yaw = 0f, pitch = 0f, sensitivity = sens)

        // Face disappears for > 3 seconds
        t += 3_500L
        val lost = detector.onNoFace(t)
        assertFalse(lost.baselineReady)

        // Returns in a brand-new posture (-12 deg yaw) and calibrates without false firing
        t += 100L
        repeat(HeadMotionDetector.CALIBRATION_SAMPLES) {
            val d = detector.onPose(HeadPoseSample(-12f, 5f, t), sens)
            assertNull(d.triggeredGesture)
            t += 100L
        }
        val steady = detector.onPose(HeadPoseSample(-12f, 5f, t), sens)
        assertTrue(steady.baselineReady)
        assertNull(steady.triggeredGesture)
    }
}
