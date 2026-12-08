package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CustomHandPose
import com.chero.autoswipe.data.HandGesture
import com.chero.autoswipe.data.HandGestureSensitivity
import com.chero.autoswipe.data.SwitchAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandGestureDetectorTest {

    /**
     * Builds a synthetic 21-point hand in normalized space (wrist at (0.5, 0.8), middle MCP at (0.5, 0.5)
     * so palmScale = 0.30). Each finger can be extended straight up or curled tightly into the palm.
     */
    private fun makeHand(
        thumbExt: Boolean,
        indexExt: Boolean,
        middleExt: Boolean,
        ringExt: Boolean,
        pinkyExt: Boolean,
        pinchTipDistFraction: Float? = null,
        mirrorX: Boolean = false,
        peaceVSpread: Boolean = false
    ): List<HandLandmarkPoint> {
        val pts = MutableList(21) { HandLandmarkPoint(0.5f, 0.5f, 0f) }
        fun p(x: Float, y: Float) = HandLandmarkPoint(if (mirrorX) 1f - x else x, y, 0f)

        pts[0] = p(0.50f, 0.80f) // Wrist

        // Thumb (1,2,3,4)
        pts[1] = p(0.42f, 0.72f)
        pts[2] = p(0.37f, 0.63f)
        if (thumbExt) {
            pts[3] = p(0.30f, 0.55f)
            pts[4] = p(0.24f, 0.47f)
        } else {
            pts[3] = p(0.42f, 0.58f)
            pts[4] = p(0.45f, 0.55f)
        }

        fun setFinger(mcpIdx: Int, x: Float, mcpY: Float, extended: Boolean) {
            pts[mcpIdx] = p(x, mcpY)
            if (extended) {
                pts[mcpIdx + 1] = p(x, mcpY - 0.12f)
                pts[mcpIdx + 2] = p(x, mcpY - 0.21f)
                pts[mcpIdx + 3] = p(x, mcpY - 0.30f)
            } else {
                pts[mcpIdx + 1] = p(x, mcpY - 0.08f)
                pts[mcpIdx + 2] = p(x, mcpY + 0.02f)
                pts[mcpIdx + 3] = p(x, mcpY + 0.07f)
            }
        }

        setFinger(5, 0.42f, 0.52f, indexExt)
        setFinger(9, 0.50f, 0.50f, middleExt)
        setFinger(13, 0.58f, 0.52f, ringExt)
        setFinger(17, 0.66f, 0.56f, pinkyExt)

        if (peaceVSpread && indexExt && middleExt) {
            // Natural V spread between index tip (8) and middle tip (12): ~0.46 * palmScale
            pts[7] = p(0.38f, 0.31f)
            pts[8] = p(0.35f, 0.22f)
            pts[11] = p(0.51f, 0.29f)
            pts[12] = p(0.53f, 0.20f)
        }

        if (pinchTipDistFraction != null) {
            // Place index tip above palm (dist from wrist > 1.05 * palmScale) and thumb tip at exact spacing
            val palmScale = 0.30f
            val idxX = 0.44f
            val idxY = 0.32f
            pts[6] = p(idxX, 0.42f)
            pts[7] = p(idxX, 0.36f)
            pts[8] = p(idxX, idxY)
            val dx = pinchTipDistFraction * palmScale
            pts[3] = p(idxX - dx * 0.7f, 0.44f)
            pts[4] = p(idxX - dx, idxY)
        }

        return pts
    }

    @Test
    fun detectsBuiltInStaticGesturesWithHoldAndLatch() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST // 250ms hold, 800ms cooldown

        // 1. Peace Sign (works for mirrored left hand too)
        val peace = makeHand(thumbExt = false, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false, mirrorX = true, peaceVSpread = true)
        val d0 = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 1_000L), sens)
        assertNull(d0.triggered)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PEACE_SIGN), d0.detectedCandidate)

        val dMid = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 1_150L), sens)
        assertNull(dMid.triggered)
        assertTrue(dMid.holdProgress > 0.5f)

        val dFire = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 1_260L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PEACE_SIGN), dFire.triggered)
        assertTrue(dFire.isLatched)

        // Still holding Peace Sign after cooldown must stay latched and never repeat
        val dLatched = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 2_500L), sens)
        assertNull(dLatched.triggered)
        assertTrue(dLatched.isLatched)

        // Lower hand clears latch after continuous absence >= UNLATCH_ABSENCE_MS
        detector.onNoHand(2_600L)
        detector.onNoHand(3_350L)

        // 2. Palm Open (with neural fusion)
        val palm = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)
        detector.onLandmarks(HandLandmarksSample(palm, neuralGestureName = "Open_Palm", neuralConfidence = 0.91f, timestampMs = 3_500L), sens)
        detector.onLandmarks(HandLandmarksSample(palm, neuralGestureName = "Open_Palm", neuralConfidence = 0.91f, timestampMs = 3_650L), sens)
        val dPalm = detector.onLandmarks(HandLandmarksSample(palm, neuralGestureName = "Open_Palm", neuralConfidence = 0.92f, timestampMs = 3_800L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PALM_OPEN), dPalm.triggered)
        detector.onNoHand(4_500L)
        detector.onNoHand(5_250L)

        // 3. 3-Finger Sign (Index + Middle + Ring)
        val threeA = makeHand(thumbExt = false, indexExt = true, middleExt = true, ringExt = true, pinkyExt = false)
        detector.onLandmarks(HandLandmarksSample(threeA, timestampMs = 5_400L), sens)
        detector.onLandmarks(HandLandmarksSample(threeA, timestampMs = 5_550L), sens)
        val dThreeA = detector.onLandmarks(HandLandmarksSample(threeA, timestampMs = 5_700L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.THREE_FINGER), dThreeA.triggered)
        detector.onNoHand(6_500L)
        detector.onNoHand(7_250L)

        // 4. 3-Finger Sign (Thumb + Index + Middle variant)
        val threeB = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false)
        detector.onLandmarks(HandLandmarksSample(threeB, timestampMs = 7_400L), sens)
        detector.onLandmarks(HandLandmarksSample(threeB, timestampMs = 7_550L), sens)
        val dThreeB = detector.onLandmarks(HandLandmarksSample(threeB, timestampMs = 7_700L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.THREE_FINGER), dThreeB.triggered)
        detector.onNoHand(8_500L)
        detector.onNoHand(9_250L)

        // 5. Closed Palm / Fist (requires neural Closed_Fist)
        val fist = makeHand(thumbExt = false, indexExt = false, middleExt = false, ringExt = false, pinkyExt = false)
        detector.onLandmarks(HandLandmarksSample(fist, neuralGestureName = "Closed_Fist", neuralConfidence = 0.88f, timestampMs = 9_400L), sens)
        detector.onLandmarks(HandLandmarksSample(fist, neuralGestureName = "Closed_Fist", neuralConfidence = 0.88f, timestampMs = 9_550L), sens)
        val dFist = detector.onLandmarks(HandLandmarksSample(fist, neuralGestureName = "Closed_Fist", neuralConfidence = 0.89f, timestampMs = 9_700L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.CLOSED_PALM), dFist.triggered)
    }

    @Test
    fun peaceSignBriefFlickerDoesNotUnlatchAndAutoResume() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.BALANCED // 400ms hold, 1000ms cooldown
        val peace = makeHand(thumbExt = false, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false, peaceVSpread = true)
        val fist = makeHand(thumbExt = false, indexExt = false, middleExt = false, ringExt = false, pinkyExt = false)

        // Fire Peace Sign once to pause
        detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 1_000L), sens)
        detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 1_220L), sens)
        val paused = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 1_450L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PEACE_SIGN), paused.triggered)
        assertTrue(paused.isLatched)

        // After cooldown, 1-2 dropped frames or transient pose (< 700ms) must NOT unlatch Peace Sign
        detector.onNoHand(2_600L)
        detector.onLandmarks(HandLandmarksSample(fist, timestampMs = 2_800L), sens)
        val flickerReturn1 = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 3_000L), sens)
        val flickerReturn2 = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 3_500L), sens)
        assertNull(flickerReturn1.triggered)
        assertNull(flickerReturn2.triggered)
        assertTrue(flickerReturn2.isLatched)

        // Genuinely lowering the hand for >= 700ms clears the latch so deliberate Resume works
        detector.onNoHand(4_000L)
        detector.onNoHand(4_800L)
        detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 5_000L), sens)
        detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 5_220L), sens)
        val resumed = detector.onLandmarks(HandLandmarksSample(peace, timestampMs = 5_450L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PEACE_SIGN), resumed.triggered)
    }

    @Test
    fun tinyDistantHandAndThumbOutGripDoNotFalseTriggerPeaceSign() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val peaceOnly = setOf(HandGesture.PEACE_SIGN)

        // Distant tiny hand in background (imagePalmScale = 0.05 < 0.08) must be ignored
        val peace = makeHand(thumbExt = false, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false)
        val tinyPeace = peace.map { HandLandmarkPoint(0.5f + (it.x - 0.5f) * 0.16f, 0.5f + (it.y - 0.5f) * 0.16f, 0f) }
        detector.onLandmarks(HandLandmarksSample(tinyPeace, neuralGestureName = "Victory", neuralConfidence = 0.90f, timestampMs = 1_000L), sens, peaceOnly)
        val tinyDecision = detector.onLandmarks(HandLandmarksSample(tinyPeace, neuralGestureName = "Victory", neuralConfidence = 0.90f, timestampMs = 1_400L), sens, peaceOnly)
        assertNull(tinyDecision.triggered)

        // Thumb-out 3-finger hand when 3-finger is disabled must NOT fall through to Peace Sign
        val thumbOut = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false, peaceVSpread = true)
        detector.onLandmarks(HandLandmarksSample(thumbOut, timestampMs = 2_000L), sens, peaceOnly)
        val thumbOutDecision = detector.onLandmarks(HandLandmarksSample(thumbOut, timestampMs = 2_400L), sens, peaceOnly)
        assertNull(thumbOutDecision.triggered)

        // Relaxed parallel fingers (no clear V spread) must NOT false-trigger Peace Sign
        val parallelFingers = makeHand(thumbExt = false, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false, peaceVSpread = false)
        detector.onLandmarks(HandLandmarksSample(parallelFingers, timestampMs = 3_000L), sens, peaceOnly)
        val parallelDecision = detector.onLandmarks(HandLandmarksSample(parallelFingers, timestampMs = 3_400L), sens, peaceOnly)
        assertNull(parallelDecision.triggered)

        // Sideways / downward rotated V fingers (e.g. gripping phone edge) must NOT false-trigger Peace Sign
        val uprightPeace = makeHand(thumbExt = false, indexExt = true, middleExt = true, ringExt = false, pinkyExt = false, peaceVSpread = true)
        val sidewaysPeace = uprightPeace.map { pt -> HandLandmarkPoint(pt.y, pt.x, pt.z) }
        detector.onLandmarks(HandLandmarksSample(sidewaysPeace, neuralGestureName = "Victory", neuralConfidence = 0.90f, timestampMs = 4_000L), sens, peaceOnly)
        val sidewaysDecision = detector.onLandmarks(HandLandmarksSample(sidewaysPeace, neuralGestureName = "Victory", neuralConfidence = 0.90f, timestampMs = 4_400L), sens, peaceOnly)
        assertNull(sidewaysDecision.triggered)

        // Sideways resting fist or open hand must NOT false-trigger Closed Palm or Palm Open
        val allBuiltIns = setOf(HandGesture.PALM_OPEN, HandGesture.CLOSED_PALM, HandGesture.THREE_FINGER)
        val uprightFist = makeHand(thumbExt = false, indexExt = false, middleExt = false, ringExt = false, pinkyExt = false)
        val sidewaysFist = uprightFist.map { pt -> HandLandmarkPoint(pt.y, pt.x, pt.z) }
        detector.onLandmarks(HandLandmarksSample(sidewaysFist, neuralGestureName = "Closed_Fist", neuralConfidence = 0.92f, timestampMs = 5_000L), sens, allBuiltIns)
        val sidewaysFistDecision = detector.onLandmarks(HandLandmarksSample(sidewaysFist, neuralGestureName = "Closed_Fist", neuralConfidence = 0.92f, timestampMs = 5_400L), sens, allBuiltIns)
        assertNull(sidewaysFistDecision.triggered)

        val uprightPalm = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)
        val sidewaysPalm = uprightPalm.map { pt -> HandLandmarkPoint(pt.y, pt.x, pt.z) }
        detector.onLandmarks(HandLandmarksSample(sidewaysPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 6_000L), sens, allBuiltIns)
        val sidewaysPalmDecision = detector.onLandmarks(HandLandmarksSample(sidewaysPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 6_400L), sens, allBuiltIns)
        assertNull(sidewaysPalmDecision.triggered)

        // Low handedness confidence (typical head/hair/face hallucination) must be rejected
        detector.onLandmarks(
            HandLandmarksSample(
                uprightPalm,
                neuralGestureName = "Open_Palm",
                neuralConfidence = 0.95f,
                handednessConfidence = 0.70f,
                timestampMs = 7_000L
            ),
            sens,
            allBuiltIns
        )
        val lowHandedness = detector.onLandmarks(
            HandLandmarksSample(
                uprightPalm,
                neuralGestureName = "Open_Palm",
                neuralConfidence = 0.95f,
                handednessConfidence = 0.72f,
                timestampMs = 7_400L
            ),
            sens,
            allBuiltIns
        )
        assertNull(lowHandedness.triggered)

        // Clipped bottom-edge detection (forehead/hairline peeking into lower camera border) must be rejected
        val clippedBottomPalm = uprightPalm.map { pt -> HandLandmarkPoint(pt.x, pt.y + 0.48f, pt.z) }
        detector.onLandmarks(
            HandLandmarksSample(clippedBottomPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 8_000L),
            sens,
            allBuiltIns
        )
        val clippedDecision = detector.onLandmarks(
            HandLandmarksSample(clippedBottomPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 8_400L),
            sens,
            allBuiltIns
        )
        assertNull(clippedDecision.triggered)
    }

    @Test
    fun pinchInTriggersOnBriskCloseAndCooldownBlocksRelaxingPinchOut() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.BALANCED // pinchHold=170ms, cooldown=1000ms
        val pinchOnly = setOf(HandGesture.PINCH_IN, HandGesture.PINCH_OUT)

        // Start open (pinchRatio = 0.65)
        val open = makeHand(thumbExt = true, indexExt = true, middleExt = false, ringExt = false, pinkyExt = false, pinchTipDistFraction = 0.65f)
        val closed = makeHand(thumbExt = false, indexExt = true, middleExt = false, ringExt = false, pinkyExt = false, pinchTipDistFraction = 0.18f)

        detector.onLandmarks(HandLandmarksSample(open, timestampMs = 1_000L), sens, pinchOnly)
        // Briskly close to 0.18
        val startClose = detector.onLandmarks(HandLandmarksSample(closed, timestampMs = 1_200L), sens, pinchOnly)
        assertNull(startClose.triggered)
        // Hold closed past 170ms -> triggers PINCH_IN
        val firedIn = detector.onLandmarks(HandLandmarksSample(closed, timestampMs = 1_400L), sens, pinchOnly)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PINCH_IN), firedIn.triggered)
        assertTrue(firedIn.inCooldown)

        // User relaxes fingers back open 300ms later during cooldown -> must NOT fire PINCH_OUT
        val relax = detector.onLandmarks(HandLandmarksSample(open, timestampMs = 1_700L), sens, pinchOnly)
        assertNull(relax.triggered)
        assertTrue(relax.inCooldown)
    }

    @Test
    fun pinchOutTriggersAfterPinchedStartAndBriskSpread() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.BALANCED
        val pinchOnly = setOf(HandGesture.PINCH_IN, HandGesture.PINCH_OUT)

        val closed = makeHand(thumbExt = false, indexExt = true, middleExt = false, ringExt = false, pinkyExt = false, pinchTipDistFraction = 0.18f)
        val wide = makeHand(thumbExt = true, indexExt = true, middleExt = false, ringExt = false, pinkyExt = false, pinchTipDistFraction = 0.72f)

        // Start pinched and hold >= 140ms to arm Pinch-Out
        detector.onLandmarks(HandLandmarksSample(closed, timestampMs = 1_000L), sens, pinchOnly)
        val armed = detector.onLandmarks(HandLandmarksSample(closed, timestampMs = 1_180L), sens, pinchOnly)
        assertNull(armed.triggered)

        // Briskly spread wide -> triggers PINCH_OUT immediately
        val firedOut = detector.onLandmarks(HandLandmarksSample(wide, timestampMs = 1_360L), sens, pinchOnly)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PINCH_OUT), firedOut.triggered)
    }

    @Test
    fun customHandPoseMatchesRecordedSignatureWithPriority() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST

        // User with limited mobility can only lift Pinky + Index ("Rock-on" / custom pose)
        val customHand = makeHand(thumbExt = false, indexExt = true, middleExt = false, ringExt = false, pinkyExt = true)
        val sig = HandGestureDetector.extractSignature(customHand)
        val orient = HandGestureDetector.extractOrientation(customHand)
        assertNotNull(sig)
        assertNotNull(orient)
        val averaged = HandGestureDetector.averageSignatures(listOf(sig!!, sig, sig))!!

        val savedPose = CustomHandPose(
            id = "pose_1",
            name = "Index + Pinky",
            action = SwitchAction.NEXT_VIDEO,
            signature = averaged,
            createdAtMs = 1_000L,
            orientationDx = orient!!.first,
            orientationDy = orient.second
        )

        detector.onLandmarks(
            sample = HandLandmarksSample(customHand, timestampMs = 2_000L),
            sensitivity = sens,
            customPoses = listOf(savedPose)
        )
        detector.onLandmarks(
            sample = HandLandmarksSample(customHand, timestampMs = 2_150L),
            sensitivity = sens,
            customPoses = listOf(savedPose)
        )
        val matched = detector.onLandmarks(
            sample = HandLandmarksSample(customHand, timestampMs = 2_300L),
            sensitivity = sens,
            customPoses = listOf(savedPose)
        )
        assertEquals(HandGestureTrigger.Custom(savedPose), matched.triggered)
        assertFalse(HandGestureDetector.signatureMae(averaged, sig) > HandGestureDetector.CUSTOM_POSE_MAX_MAE)
    }

    @Test
    fun continuousVolumeHoldStepsSlowlyUntilHandIsLowered() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.BALANCED // 400ms hold
        val customHand = makeHand(thumbExt = false, indexExt = true, middleExt = false, ringExt = false, pinkyExt = true)
        val sig = HandGestureDetector.extractSignature(customHand)!!
        val orient = HandGestureDetector.extractOrientation(customHand)!!
        val volPose = CustomHandPose(
            id = "vol_up",
            name = "Custom Vol+",
            action = SwitchAction.VOLUME_UP,
            signature = sig,
            createdAtMs = 1_000L,
            orientationDx = orient.first,
            orientationDy = orient.second
        )
        val isContinuous: (HandGestureTrigger) -> Boolean = { trigger ->
            (trigger as? HandGestureTrigger.Custom)?.pose?.action == SwitchAction.VOLUME_UP
        }

        // Initial hold confirms and fires step 1 (3 steady frames over >= 400ms)
        detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 1_000L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 1_220L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        val step1 = detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 1_450L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        assertEquals(HandGestureTrigger.Custom(volPose), step1.triggered)
        assertFalse(step1.isContinuousRepeat)
        assertTrue(step1.isLatched)

        // Before 500ms repeat interval -> waits smoothly without firing
        val waitFrame = detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 1_750L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        assertNull(waitFrame.triggered)
        assertTrue(waitFrame.isLatched)

        // At +500ms while still holding -> fires continuous step 2
        val step2 = detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 1_960L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        assertEquals(HandGestureTrigger.Custom(volPose), step2.triggered)
        assertTrue(step2.isContinuousRepeat)

        // Brief 150ms single-frame blur does not break the continuous hold; next +500ms fires step 3
        detector.onNoHand(2_100L)
        val blurRecover = detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 2_250L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        assertNull(blurRecover.triggered)
        assertTrue(blurRecover.isLatched)
        val step3 = detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 2_480L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        assertEquals(HandGestureTrigger.Custom(volPose), step3.triggered)
        assertTrue(step3.isContinuousRepeat)

        // Lowering hand stops volume changes and unlatches after >= 400ms with 900ms post-release cooldown
        val dropped1 = detector.onNoHand(2_600L)
        val droppedStill = detector.onNoHand(2_900L)
        val dropped2 = detector.onNoHand(3_050L)
        assertNull(dropped1.triggered)
        assertTrue(droppedStill.isLatched)
        assertFalse(dropped2.isLatched)
        assertTrue(dropped2.inCooldown)

        // During the 900ms post-release cooldown, re-raising must stay suppressed
        val cooldownFrame = detector.onLandmarks(HandLandmarksSample(customHand, timestampMs = 3_600L), sens, customPoses = listOf(volPose), isContinuousRepeatTrigger = isContinuous)
        assertTrue(cooldownFrame.inCooldown)
        assertNull(cooldownFrame.triggered)
    }

    private fun makeThumbHand(thumbUp: Boolean): List<HandLandmarkPoint> {
        val pts = MutableList(21) { HandLandmarkPoint(0.5f, 0.5f, 0f) }
        pts[0] = HandLandmarkPoint(0.30f, 0.50f, 0f) // Wrist on left, horizontal fist (palmScale = 0.28)
        if (thumbUp) {
            pts[1] = HandLandmarkPoint(0.38f, 0.42f, 0f)
            pts[2] = HandLandmarkPoint(0.44f, 0.36f, 0f)
            pts[3] = HandLandmarkPoint(0.44f, 0.26f, 0f)
            pts[4] = HandLandmarkPoint(0.44f, 0.16f, 0f)
        } else {
            pts[1] = HandLandmarkPoint(0.38f, 0.58f, 0f)
            pts[2] = HandLandmarkPoint(0.44f, 0.64f, 0f)
            pts[3] = HandLandmarkPoint(0.44f, 0.74f, 0f)
            pts[4] = HandLandmarkPoint(0.44f, 0.84f, 0f)
        }
        fun setCurledHorizontal(mcpIdx: Int, mcpX: Float, mcpY: Float) {
            pts[mcpIdx] = HandLandmarkPoint(mcpX, mcpY, 0f)
            pts[mcpIdx + 1] = HandLandmarkPoint(mcpX + 0.08f, mcpY, 0f)
            pts[mcpIdx + 2] = HandLandmarkPoint(mcpX + 0.02f, mcpY, 0f)
            pts[mcpIdx + 3] = HandLandmarkPoint(mcpX - 0.04f, mcpY, 0f)
        }
        if (thumbUp) {
            setCurledHorizontal(5, 0.56f, 0.42f)
            setCurledHorizontal(9, 0.58f, 0.50f)
            setCurledHorizontal(13, 0.56f, 0.58f)
            setCurledHorizontal(17, 0.52f, 0.65f)
        } else {
            setCurledHorizontal(5, 0.56f, 0.58f)
            setCurledHorizontal(9, 0.58f, 0.50f)
            setCurledHorizontal(13, 0.56f, 0.42f)
            setCurledHorizontal(17, 0.52f, 0.35f)
        }
        return pts
    }

    @Test
    fun thumbUpAndThumbDownRequireNeuralAndThumbDirection() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val thumbSet = setOf(HandGesture.THUMB_UP, HandGesture.THUMB_DOWN)

        val thumbUp = makeThumbHand(thumbUp = true)
        val thumbDown = makeThumbHand(thumbUp = false)

        // Thumb Up with neural Thumb_Up triggers cleanly even though fist is horizontal
        detector.onLandmarks(HandLandmarksSample(thumbUp, neuralGestureName = "Thumb_Up", neuralConfidence = 0.88f, timestampMs = 1_000L), sens, thumbSet)
        detector.onLandmarks(HandLandmarksSample(thumbUp, neuralGestureName = "Thumb_Up", neuralConfidence = 0.88f, timestampMs = 1_150L), sens, thumbSet)
        val upFired = detector.onLandmarks(HandLandmarksSample(thumbUp, neuralGestureName = "Thumb_Up", neuralConfidence = 0.90f, timestampMs = 1_300L), sens, thumbSet)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.THUMB_UP), upFired.triggered)

        // Lower hand to clear latch & cooldown
        detector.onNoHand(2_200L)
        detector.onNoHand(3_000L)

        // Thumb Up without neural label (neural=null) must NOT fire
        detector.onLandmarks(HandLandmarksSample(thumbUp, neuralGestureName = null, neuralConfidence = 0.60f, timestampMs = 3_200L), sens, thumbSet)
        detector.onLandmarks(HandLandmarksSample(thumbUp, neuralGestureName = null, neuralConfidence = 0.60f, timestampMs = 3_350L), sens, thumbSet)
        val noNeural = detector.onLandmarks(HandLandmarksSample(thumbUp, neuralGestureName = null, neuralConfidence = 0.60f, timestampMs = 3_500L), sens, thumbSet)
        assertNull(noNeural.triggered)

        // Mismatched direction (thumbDown geometry with Thumb_Up label) must NOT fire
        detector.onLandmarks(HandLandmarksSample(thumbDown, neuralGestureName = "Thumb_Up", neuralConfidence = 0.90f, timestampMs = 4_000L), sens, thumbSet)
        detector.onLandmarks(HandLandmarksSample(thumbDown, neuralGestureName = "Thumb_Up", neuralConfidence = 0.90f, timestampMs = 4_150L), sens, thumbSet)
        val mismatched = detector.onLandmarks(HandLandmarksSample(thumbDown, neuralGestureName = "Thumb_Up", neuralConfidence = 0.90f, timestampMs = 4_300L), sens, thumbSet)
        assertNull(mismatched.triggered)

        // Thumb Down with neural Thumb_Down triggers cleanly
        detector.onLandmarks(HandLandmarksSample(thumbDown, neuralGestureName = "Thumb_Down", neuralConfidence = 0.86f, timestampMs = 5_000L), sens, thumbSet)
        detector.onLandmarks(HandLandmarksSample(thumbDown, neuralGestureName = "Thumb_Down", neuralConfidence = 0.86f, timestampMs = 5_150L), sens, thumbSet)
        val downFired = detector.onLandmarks(HandLandmarksSample(thumbDown, neuralGestureName = "Thumb_Down", neuralConfidence = 0.88f, timestampMs = 5_300L), sens, thumbSet)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.THUMB_DOWN), downFired.triggered)
    }

    @Test
    fun closedPalmRequiresNeuralClosedFistAndRejectsNeuralNull() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val fistOnly = setOf(HandGesture.CLOSED_PALM)
        val fist = makeHand(thumbExt = false, indexExt = false, middleExt = false, ringExt = false, pinkyExt = false)

        // Curled hand with neural=null must NOT false-trigger Closed palm
        detector.onLandmarks(HandLandmarksSample(fist, neuralGestureName = null, neuralConfidence = 0.78f, timestampMs = 1_000L), sens, fistOnly)
        detector.onLandmarks(HandLandmarksSample(fist, neuralGestureName = null, neuralConfidence = 0.78f, timestampMs = 1_150L), sens, fistOnly)
        val noNeural = detector.onLandmarks(HandLandmarksSample(fist, neuralGestureName = null, neuralConfidence = 0.78f, timestampMs = 1_300L), sens, fistOnly)
        assertNull(noNeural.triggered)
    }

    @Test
    fun customPoseEnforcesSavedOrientationAndLegacyUprightFallback() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val uprightCustom = makeHand(thumbExt = false, indexExt = true, middleExt = false, ringExt = false, pinkyExt = true)
        val sidewaysCustom = uprightCustom.map { pt -> HandLandmarkPoint(pt.y, pt.x, pt.z) }
        val sig = HandGestureDetector.extractSignature(uprightCustom)!!
        val uprightOrient = HandGestureDetector.extractOrientation(uprightCustom)!!
        val sidewaysOrient = HandGestureDetector.extractOrientation(sidewaysCustom)!!

        // 1. Legacy saved pose (null orientation) must reject sideways resting hand
        val legacyPose = CustomHandPose("legacy", "Legacy Vol+", SwitchAction.VOLUME_UP, sig, 1_000L)
        detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 1_000L), sens, emptySet(), listOf(legacyPose))
        detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 1_150L), sens, emptySet(), listOf(legacyPose))
        val legacySideways = detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 1_300L), sens, emptySet(), listOf(legacyPose))
        assertNull(legacySideways.triggered)

        // 2. Saved upright pose must reject 90-degree rotated hand
        val uprightPose = CustomHandPose("up", "Upright", SwitchAction.VOLUME_UP, sig, 1_000L, uprightOrient.first, uprightOrient.second)
        detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 2_000L), sens, emptySet(), listOf(uprightPose))
        detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 2_150L), sens, emptySet(), listOf(uprightPose))
        val rotatedReject = detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 2_300L), sens, emptySet(), listOf(uprightPose))
        assertNull(rotatedReject.triggered)

        // 3. Intentionally recorded sideways pose (accessibility) DOES match sideways hand
        val sidewaysPose = CustomHandPose("side", "Sideways", SwitchAction.VOLUME_UP, sig, 1_000L, sidewaysOrient.first, sidewaysOrient.second)
        detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 3_000L), sens, emptySet(), listOf(sidewaysPose))
        detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 3_150L), sens, emptySet(), listOf(sidewaysPose))
        val sidewaysMatch = detector.onLandmarks(HandLandmarksSample(sidewaysCustom, timestampMs = 3_300L), sens, emptySet(), listOf(sidewaysPose))
        assertEquals(HandGestureTrigger.Custom(sidewaysPose), sidewaysMatch.triggered)
    }

    @Test
    fun customPoseRejectsSingleFeatureOutlier() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val hand = makeHand(thumbExt = false, indexExt = true, middleExt = false, ringExt = false, pinkyExt = true)
        val sig = HandGestureDetector.extractSignature(hand)!!
        val orient = HandGestureDetector.extractOrientation(hand)!!

        // Perturb a single feature by 0.25 (MAE is only 0.025 <= 0.095, but maxDiff 0.25 > 0.18)
        val outlierSig = sig.toMutableList().also { it[9] = it[9] + 0.25f }
        val pose = CustomHandPose("outlier", "Outlier", SwitchAction.VOLUME_UP, outlierSig, 1_000L, orient.first, orient.second)

        detector.onLandmarks(HandLandmarksSample(hand, timestampMs = 1_000L), sens, emptySet(), listOf(pose))
        detector.onLandmarks(HandLandmarksSample(hand, timestampMs = 1_150L), sens, emptySet(), listOf(pose))
        val decision = detector.onLandmarks(HandLandmarksSample(hand, timestampMs = 1_300L), sens, emptySet(), listOf(pose))
        assertNull(decision.triggered)
    }

    @Test
    fun sideEdgeClippedAndSmallHandsAreRejected() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val palm = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)

        // Side-edge gripping hand (knuckle at x > 0.97)
        val rightEdgePalm = palm.map { pt -> HandLandmarkPoint(pt.x + 0.36f, pt.y, pt.z) }
        detector.onLandmarks(HandLandmarksSample(rightEdgePalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 1_000L), sens)
        detector.onLandmarks(HandLandmarksSample(rightEdgePalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 1_150L), sens)
        val edgeDecision = detector.onLandmarks(HandLandmarksSample(rightEdgePalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 1_300L), sens)
        assertNull(edgeDecision.triggered)

        // Small distant hand (imagePalmScale = 0.06 < 0.07)
        val smallPalm = palm.map { HandLandmarkPoint(0.5f + (it.x - 0.5f) * 0.20f, 0.5f + (it.y - 0.5f) * 0.20f, 0f) }
        detector.onLandmarks(HandLandmarksSample(smallPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 2_000L), sens)
        detector.onLandmarks(HandLandmarksSample(smallPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 2_150L), sens)
        val smallDecision = detector.onLandmarks(HandLandmarksSample(smallPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 2_300L), sens)
        assertNull(smallDecision.triggered)
    }

    @Test
    fun movingHandAndLargeFrameGapResetHold() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST // 250ms hold
        val palmA = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)
        // Shift hand horizontally by 0.28 (> 0.85 * 0.30 palmScale = 0.255) to simulate a passing hand
        val palmShifted = palmA.map { pt -> HandLandmarkPoint((pt.x + 0.28f).coerceAtMost(0.95f), pt.y, pt.z) }

        detector.onLandmarks(HandLandmarksSample(palmA, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 1_000L), sens)
        detector.onLandmarks(HandLandmarksSample(palmA, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 1_150L), sens)
        // Moving across frame resets anchor and must NOT trigger on this frame
        val moved = detector.onLandmarks(HandLandmarksSample(palmShifted, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 1_300L), sens)
        assertNull(moved.triggered)
        assertEquals(0f, moved.holdProgress, 0.001f)

        // Large inter-frame gap (> 600ms) also resets candidate so stale frames cannot confirm a hold
        detector.onLandmarks(HandLandmarksSample(palmA, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 3_000L), sens)
        detector.onLandmarks(HandLandmarksSample(palmA, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 3_150L), sens)
        val afterGap = detector.onLandmarks(HandLandmarksSample(palmA, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = 3_900L), sens)
        assertNull(afterGap.triggered)
        assertEquals(0f, afterGap.holdProgress, 0.001f)
    }

    @Test
    fun rejectedFramesReportWhyTheyWereRejected() {
        val sens = HandGestureSensitivity.FAST
        val palm = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)
        fun sample(pts: List<HandLandmarkPoint>, ts: Long, handedness: Float = 1f) =
            HandLandmarksSample(pts, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, handednessConfidence = handedness, timestampMs = ts)

        // Low handedness confidence
        val lowHandedness = HandGestureDetector().onLandmarks(sample(palm, 1_000L, handedness = 0.5f), sens)
        assertEquals(HandGestureRejection.LOW_HANDEDNESS, lowHandedness.rejection)
        assertNotNull(lowHandedness.rejectionDetail)

        // Small distant hand (imagePalmScale = 0.06 < 0.07)
        val smallPalm = palm.map { HandLandmarkPoint(0.5f + (it.x - 0.5f) * 0.20f, 0.5f + (it.y - 0.5f) * 0.20f, 0f) }
        val tooFar = HandGestureDetector().onLandmarks(sample(smallPalm, 1_000L), sens)
        assertEquals(HandGestureRejection.HAND_TOO_FAR, tooFar.rejection)
        assertTrue(tooFar.rejectionDetail!!.startsWith("palmScale=0.06"))

        // Pinky knuckle past the right edge (x > 0.97) while 17 points stay in bounds
        val rightEdgePalm = palm.map { pt -> HandLandmarkPoint(pt.x + 0.36f, pt.y, pt.z) }
        val clipped = HandGestureDetector().onLandmarks(sample(rightEdgePalm, 1_000L), sens)
        assertEquals(HandGestureRejection.KNUCKLES_CLIPPED, clipped.rejection)

        // Wrist, thumb base and pinky knuckle off the bottom of the frame (only 16 of 21 points in view)
        val lowPalm = palm.map { pt -> HandLandmarkPoint(pt.x, pt.y + 0.45f, pt.z) }
        val outOfFrame = HandGestureDetector().onLandmarks(sample(lowPalm, 1_000L), sens)
        assertEquals(HandGestureRejection.HAND_OUT_OF_FRAME, outOfFrame.rejection)

        // Hand lying sideways: tracked fine but built-in poses need an upright hand
        val sidewaysPalm = palm.map { pt -> HandLandmarkPoint(pt.y, pt.x, pt.z) }
        val sideways = HandGestureDetector().onLandmarks(sample(sidewaysPalm, 1_000L), sens)
        assertEquals(HandGestureRejection.NOT_UPRIGHT, sideways.rejection)

        // A clean first frame of a pose is not a rejection
        val fresh = HandGestureDetector().onLandmarks(sample(palm, 1_000L), sens)
        assertNull(fresh.rejection)
        assertNull(fresh.rejectionDetail)
    }

    @Test
    fun handAtOldTooFarLimitNowTriggers() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST
        val palm = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)
        // imagePalmScale = 0.09: rejected under the old 0.11 limit, about 75 cm from the camera
        val farPalm = palm.map { HandLandmarkPoint(0.5f + (it.x - 0.5f) * 0.30f, 0.5f + (it.y - 0.5f) * 0.30f, 0f) }
        fun sample(ts: Long) = HandLandmarksSample(farPalm, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = ts)

        assertNull(detector.onLandmarks(sample(1_000L), sens).rejection)
        detector.onLandmarks(sample(1_150L), sens)
        val fired = detector.onLandmarks(sample(1_300L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PALM_OPEN), fired.triggered)
    }

    @Test
    fun holdResetsAndCooldownReportReasons() {
        val detector = HandGestureDetector()
        val sens = HandGestureSensitivity.FAST // 250ms hold, 800ms cooldown
        val palm = makeHand(thumbExt = true, indexExt = true, middleExt = true, ringExt = true, pinkyExt = true)
        val palmShifted = palm.map { pt -> HandLandmarkPoint((pt.x + 0.28f).coerceAtMost(0.95f), pt.y, pt.z) }
        fun sample(pts: List<HandLandmarkPoint>, ts: Long) =
            HandLandmarksSample(pts, neuralGestureName = "Open_Palm", neuralConfidence = 0.95f, timestampMs = ts)

        detector.onLandmarks(sample(palm, 1_000L), sens)
        val moved = detector.onLandmarks(sample(palmShifted, 1_150L), sens)
        assertEquals(HandGestureRejection.HOLD_RESET_MOVED, moved.rejection)

        val gap = detector.onLandmarks(sample(palmShifted, 1_900L), sens)
        assertEquals(HandGestureRejection.HOLD_RESET_GAP, gap.rejection)

        detector.onLandmarks(sample(palmShifted, 2_050L), sens)
        val fired = detector.onLandmarks(sample(palmShifted, 2_200L), sens)
        assertEquals(HandGestureTrigger.BuiltIn(HandGesture.PALM_OPEN), fired.triggered)
        assertNull(fired.rejection)

        val cooling = detector.onLandmarks(sample(palmShifted, 2_400L), sens)
        assertEquals(HandGestureRejection.COOLDOWN, cooling.rejection)
    }
}
