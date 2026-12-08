package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CustomHandPose
import com.chero.autoswipe.data.CustomHandPoseStore
import com.chero.autoswipe.data.HandGesture
import com.chero.autoswipe.data.HandGestureSensitivity
import com.chero.autoswipe.data.SwitchAction
import kotlin.math.abs
import kotlin.math.sqrt

/** Normalized 3D hand landmark coordinate (from MediaPipe image or world landmarks). */
data class HandLandmarkPoint(
    val x: Float,
    val y: Float,
    val z: Float = 0f
)

/** Single MediaPipe GestureRecognizer frame input for [HandGestureDetector]. */
data class HandLandmarksSample(
    val imageLandmarks: List<HandLandmarkPoint>,
    val worldLandmarks: List<HandLandmarkPoint> = emptyList(),
    val neuralGestureName: String? = null,
    val neuralConfidence: Float = 0f,
    val handednessConfidence: Float = 1f,
    val timestampMs: Long
)

/** Either one of the 8 built-in hand gestures or a user-recorded [CustomHandPose]. */
sealed class HandGestureTrigger {
    abstract val label: String

    data class BuiltIn(val gesture: HandGesture) : HandGestureTrigger() {
        override val label: String = gesture.label
    }

    data class Custom(val pose: CustomHandPose) : HandGestureTrigger() {
        override val label: String = pose.name
    }
}

/** Why a frame with a hand in it did not count toward (or reset) a gesture. */
enum class HandGestureRejection(val hint: String) {
    LOW_HANDEDNESS("Not sure it's a hand"),
    HAND_TOO_FAR("Hand too far - bring it closer"),
    HAND_OUT_OF_FRAME("Hand partly out of view"),
    KNUCKLES_CLIPPED("Knuckles cut off at the edge"),
    MISSING_LANDMARKS("Hand points missing"),
    PALM_ANGLE("Palm turned too far sideways"),
    COOLDOWN("Cooldown after last gesture"),
    NOT_UPRIGHT("Hand not upright"),
    NO_POSE_MATCH("Pose not recognized"),
    HOLD_RESET_MOVED("Hand moved during hold"),
    HOLD_RESET_GAP("Hand lost during hold")
}

data class HandGestureDecision(
    val triggered: HandGestureTrigger? = null,
    /** Set when this frame was rejected or restarted a hold; null when it counted normally. */
    val rejection: HandGestureRejection? = null,
    /** Measured value behind [rejection], for logs (for example "palmScale=0.08<0.11"). */
    val rejectionDetail: String? = null,
    val detectedCandidate: HandGestureTrigger? = null,
    val holdProgress: Float = 0f,
    val pinchRatio: Float = 0f,
    val neuralLabel: String? = null,
    val neuralConfidence: Float = 0f,
    val isLatched: Boolean = false,
    val inCooldown: Boolean = false,
    val isContinuousRepeat: Boolean = false,
    val liveSignature: List<Float>? = null,
    val liveOrientation: Pair<Float, Float>? = null
)

/**
 * Pure, JVM-testable hybrid neural + 3D-landmark hand gesture classifier and state machine.
 *
 * Combines:
 * - Google MediaPipe GestureRecognizer neural categories (`Open_Palm`, `Victory`, `Closed_Fist`)
 *   fused with 21-point 3D hand geometry for Palm Open, Peace Sign, 3-Finger Sign, and Closed Palm.
 * - Brisk directional Pinch-In and Pinch-Out detection on thumb-to-index distance with cooldown
 *   anti-rebound so relaxing fingers after a pinch never misfires the opposite gesture.
 * - Scale- and position-invariant 10-float 3D custom hand pose matching for users with arthritis,
 *   finger injury, or limited hand mobility.
 */
class HandGestureDetector {

    companion object {
        const val LANDMARK_COUNT = 21
        const val NEURAL_CONFIDENCE_MIN = 0.72f
        const val PEACE_NEURAL_CONFIDENCE_MIN = 0.72f
        const val PEACE_MIN_V_SPREAD_RATIO = 0.35f
        const val PEACE_NEURAL_MIN_V_SPREAD_RATIO = 0.28f
        const val PEACE_UPRIGHT_MIN_DY_RATIO = 0.35f
        const val HAND_UPRIGHT_MIN_DY_RATIO = 0.35f
        const val THUMB_VERTICAL_MIN_DY_RATIO = 0.35f
        /**
         * Smallest wrist-to-middle-knuckle length, as a fraction of the frame, that still counts as
         * a hand. With a ~75 degree front camera, 0.07 is a hand roughly 90 cm away (0.11 was about
         * 58 cm). Field tests logged real hands rejected at 0.03-0.08. Going lower lets hands of
         * people farther behind the user trigger gestures, and gives the model fewer pixels.
         */
        const val MIN_IMAGE_PALM_SCALE = 0.07f
        /** Real human hands score ~0.90-0.99 handedness; head/hair/face hallucinations score much lower. */
        const val MIN_HANDEDNESS_CONFIDENCE = 0.84f
        /** Minimum landmarks cleanly inside frame (rejects partial head/hair/phone-grip peeking at borders). */
        const val MIN_IN_BOUNDS_LANDMARKS = 17
        const val EDGE_IN_BOUNDS_MIN = 0.02f
        const val EDGE_IN_BOUNDS_MAX = 0.98f
        const val SIDE_CLIP_MIN_X = 0.03f
        const val SIDE_CLIP_MAX_X = 0.97f
        const val BOTTOM_CLIP_MAX_Y = 0.96f
        const val MIN_PALM_ASPECT_RATIO = 0.35f
        const val MAX_PALM_ASPECT_RATIO = 1.30f
        /** Minimum consecutive matching frames required before a static hold triggers. */
        const val MIN_HOLD_CONFIRM_FRAMES = 3
        /** Maximum allowed gap between matching frames during a hold before resetting. */
        const val MAX_CANDIDATE_FRAME_GAP_MS = 600L
        /** Maximum wrist drift (as multiple of palm scale) allowed while holding steady to confirm. */
        const val MAX_HOLD_WRIST_DRIFT_RATIO = 0.85f
        /** Static pose must be continuously absent this long before its one-shot latch clears. */
        const val UNLATCH_ABSENCE_MS = 700L
        /** Steady interval between volume steps while holding a continuous volume gesture (~2 steps/sec). */
        const val CONTINUOUS_VOLUME_STEP_INTERVAL_MS = 500L
        /** Absence window to release a continuous volume hold cleanly without rapid flicker re-arming. */
        const val CONTINUOUS_UNLATCH_ABSENCE_MS = 400L
        /** Post-release guard after lowering a continuous volume gesture so lowering does not re-trigger. */
        const val CONTINUOUS_RELEASE_COOLDOWN_MS = 900L
        const val CUSTOM_POSE_MAX_MAE = 0.095f
        const val CUSTOM_POSE_MAX_FEATURE_DIFF = 0.18f
        /** Minimum cosine similarity (~45 degrees) between live and saved hand orientation vectors. */
        const val CUSTOM_POSE_MIN_ORIENTATION_COS = 0.707f

        const val PINCH_OPEN_THRESHOLD = 0.50f
        const val PINCH_CLOSED_THRESHOLD = 0.28f
        const val PINCH_CLOSED_START_THRESHOLD = 0.30f
        const val PINCH_SPREAD_THRESHOLD = 0.58f
        const val PINCH_TRANSITION_WINDOW_MS = 650L
        const val PINCH_OUT_MIN_START_HOLD_MS = 140L

        /** Standard MediaPipe 21-point hand skeleton bone connections for UI Canvas overlay. */
        val HAND_CONNECTIONS: List<Pair<Int, Int>> = listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 4,       // Thumb
            0 to 5, 5 to 6, 6 to 7, 7 to 8,       // Index
            5 to 9, 9 to 10, 10 to 11, 11 to 12,  // Middle
            9 to 13, 13 to 14, 14 to 15, 15 to 16,// Ring
            13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20 // Pinky + palm
        )

        /**
         * Extracts a compact 10-float scale- and position-invariant signature from 21 landmarks:
         * - [0..4]: tip-to-wrist distances for thumb, index, middle, ring, pinky (normalized & scaled)
         * - [5..8]: adjacent fingertip spreads (4-8, 8-12, 12-16, 16-20) / palmScale
         * - [9]: thumb-to-pinky spread (4-20) / palmScale
         */
        fun extractSignature(landmarks: List<HandLandmarkPoint>): List<Float>? {
            if (landmarks.size < LANDMARK_COUNT) return null
            val palmScale = distance(landmarks[0], landmarks[9])
            if (palmScale < 1e-4f) return null
            val inv = 1f / palmScale
            return listOf(
                distance(landmarks[0], landmarks[4]) * inv * 0.5f,
                distance(landmarks[0], landmarks[8]) * inv * 0.5f,
                distance(landmarks[0], landmarks[12]) * inv * 0.5f,
                distance(landmarks[0], landmarks[16]) * inv * 0.5f,
                distance(landmarks[0], landmarks[20]) * inv * 0.5f,
                distance(landmarks[4], landmarks[8]) * inv,
                distance(landmarks[8], landmarks[12]) * inv,
                distance(landmarks[12], landmarks[16]) * inv,
                distance(landmarks[16], landmarks[20]) * inv,
                distance(landmarks[4], landmarks[20]) * inv
            )
        }

        fun averageSignatures(samples: List<List<Float>>): List<Float>? {
            val valid = samples.filter { it.size == CustomHandPoseStore.SIGNATURE_SIZE }
            if (valid.isEmpty()) return null
            val out = FloatArray(CustomHandPoseStore.SIGNATURE_SIZE)
            for (s in valid) {
                for (i in out.indices) {
                    out[i] += s[i]
                }
            }
            val n = valid.size.toFloat()
            return List(out.size) { i -> out[i] / n }
        }

        fun signatureMae(a: List<Float>, b: List<Float>): Float {
            if (a.size != CustomHandPoseStore.SIGNATURE_SIZE || b.size != CustomHandPoseStore.SIGNATURE_SIZE) {
                return Float.MAX_VALUE
            }
            var sum = 0f
            for (i in 0 until CustomHandPoseStore.SIGNATURE_SIZE) {
                sum += abs(a[i] - b[i])
            }
            return sum / CustomHandPoseStore.SIGNATURE_SIZE.toFloat()
        }

        fun signatureMaxDiff(a: List<Float>, b: List<Float>): Float {
            if (a.size != CustomHandPoseStore.SIGNATURE_SIZE || b.size != CustomHandPoseStore.SIGNATURE_SIZE) {
                return Float.MAX_VALUE
            }
            var maxDiff = 0f
            for (i in 0 until CustomHandPoseStore.SIGNATURE_SIZE) {
                val d = abs(a[i] - b[i])
                if (d > maxDiff) maxDiff = d
            }
            return maxDiff
        }

        /** Extracts the normalized 2D wrist-to-middle-MCP orientation vector in upright image space. */
        fun extractOrientation(landmarks: List<HandLandmarkPoint>): Pair<Float, Float>? {
            if (landmarks.size < LANDMARK_COUNT) return null
            val dx = landmarks[9].x - landmarks[0].x
            val dy = landmarks[9].y - landmarks[0].y
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-4f) return null
            return (dx / len) to (dy / len)
        }

        fun averageOrientations(samples: List<Pair<Float, Float>>): Pair<Float, Float>? {
            if (samples.isEmpty()) return null
            var sumX = 0f
            var sumY = 0f
            for ((x, y) in samples) {
                if (x.isFinite() && y.isFinite()) {
                    sumX += x
                    sumY += y
                }
            }
            val len = sqrt(sumX * sumX + sumY * sumY)
            if (len < 1e-4f) return null
            return (sumX / len) to (sumY / len)
        }

        fun orientationCosine(a: Pair<Float, Float>, b: Pair<Float, Float>): Float =
            a.first * b.first + a.second * b.second

        private fun distance(a: HandLandmarkPoint, b: HandLandmarkPoint): Float {
            val dx = a.x - b.x
            val dy = a.y - b.y
            val dz = a.z - b.z
            return sqrt(dx * dx + dy * dy + dz * dz)
        }
    }

    private var candidateTrigger: HandGestureTrigger? = null
    private var candidateStartMs: Long = 0L
    private var candidateFrameCount: Int = 0
    private var lastCandidateFrameMs: Long = 0L
    private var candidateAnchorWristX: Float = 0f
    private var candidateAnchorWristY: Float = 0f
    private var latchedTrigger: HandGestureTrigger? = null
    private var latchedWasContinuous: Boolean = false
    private var lastContinuousRepeatMs: Long = 0L
    private var latchAbsentSinceMs: Long = 0L
    private var cooldownUntilMs: Long = 0L

    // Dynamic Pinch-In / Pinch-Out trackers
    private var lastOpenPinchMs: Long = 0L
    private var pinchInHoldStartMs: Long = 0L
    private var pinchClosedSinceMs: Long = 0L
    private var pinchOutArmedUntilMs: Long = 0L

    private fun clearCandidate() {
        candidateTrigger = null
        candidateStartMs = 0L
        candidateFrameCount = 0
        lastCandidateFrameMs = 0L
        candidateAnchorWristX = 0f
        candidateAnchorWristY = 0f
    }

    fun reset() {
        clearCandidate()
        latchedTrigger = null
        latchedWasContinuous = false
        lastContinuousRepeatMs = 0L
        latchAbsentSinceMs = 0L
        cooldownUntilMs = 0L
        resetPinchState()
    }

    private fun resetPinchState() {
        lastOpenPinchMs = 0L
        pinchInHoldStartMs = 0L
        pinchClosedSinceMs = 0L
        pinchOutArmedUntilMs = 0L
    }

    private fun noteLatchAbsence(nowMs: Long) {
        if (latchedTrigger == null) {
            latchAbsentSinceMs = 0L
            return
        }
        val requiredAbsenceMs = if (latchedWasContinuous) {
            CONTINUOUS_UNLATCH_ABSENCE_MS
        } else {
            UNLATCH_ABSENCE_MS
        }
        if (latchAbsentSinceMs == 0L) {
            latchAbsentSinceMs = nowMs
        } else if ((nowMs - latchAbsentSinceMs) >= requiredAbsenceMs) {
            val wasContinuous = latchedWasContinuous
            latchedTrigger = null
            latchedWasContinuous = false
            lastContinuousRepeatMs = 0L
            latchAbsentSinceMs = 0L
            if (wasContinuous) {
                cooldownUntilMs = maxOf(cooldownUntilMs, nowMs + CONTINUOUS_RELEASE_COOLDOWN_MS)
            }
        }
    }

    fun onNoHand(timestampMs: Long): HandGestureDecision {
        clearCandidate()
        noteLatchAbsence(timestampMs)
        resetPinchState()
        return HandGestureDecision(
            isLatched = latchedTrigger != null,
            inCooldown = timestampMs < cooldownUntilMs
        )
    }

    private fun reject(
        timestampMs: Long,
        reason: HandGestureRejection,
        detail: String?
    ): HandGestureDecision = onNoHand(timestampMs).copy(rejection = reason, rejectionDetail = detail)

    private fun fmt(value: Float): String = "%.2f".format(java.util.Locale.US, value)

    fun onLandmarks(
        sample: HandLandmarksSample,
        sensitivity: HandGestureSensitivity,
        enabledBuiltIns: Set<HandGesture> = HandGesture.entries.toSet(),
        customPoses: List<CustomHandPose> = emptyList(),
        allowDisabledInCalibration: Boolean = false,
        isContinuousRepeatTrigger: (HandGestureTrigger) -> Boolean = { false }
    ): HandGestureDecision {
        if (sample.handednessConfidence < MIN_HANDEDNESS_CONFIDENCE) {
            return reject(
                sample.timestampMs,
                HandGestureRejection.LOW_HANDEDNESS,
                "handedness=${fmt(sample.handednessConfidence)}<$MIN_HANDEDNESS_CONFIDENCE"
            )
        }

        val imagePts = sample.imageLandmarks
        var imagePalmScale = 0f
        if (imagePts.size >= LANDMARK_COUNT) {
            imagePalmScale = distance(imagePts[0], imagePts[9])
            if (imagePalmScale < MIN_IMAGE_PALM_SCALE) {
                return reject(
                    sample.timestampMs,
                    HandGestureRejection.HAND_TOO_FAR,
                    "palmScale=${fmt(imagePalmScale)}<$MIN_IMAGE_PALM_SCALE"
                )
            }
            var inBoundsCount = 0
            for (i in 0 until LANDMARK_COUNT) {
                val p = imagePts[i]
                if (p.x in EDGE_IN_BOUNDS_MIN..EDGE_IN_BOUNDS_MAX &&
                    p.y in EDGE_IN_BOUNDS_MIN..EDGE_IN_BOUNDS_MAX
                ) {
                    inBoundsCount++
                }
            }
            val knucklesClipped = imagePts[5].y > BOTTOM_CLIP_MAX_Y ||
                imagePts[9].y > BOTTOM_CLIP_MAX_Y ||
                imagePts[13].y > BOTTOM_CLIP_MAX_Y ||
                imagePts[17].y > BOTTOM_CLIP_MAX_Y ||
                imagePts[5].x < SIDE_CLIP_MIN_X || imagePts[5].x > SIDE_CLIP_MAX_X ||
                imagePts[9].x < SIDE_CLIP_MIN_X || imagePts[9].x > SIDE_CLIP_MAX_X ||
                imagePts[13].x < SIDE_CLIP_MIN_X || imagePts[13].x > SIDE_CLIP_MAX_X ||
                imagePts[17].x < SIDE_CLIP_MIN_X || imagePts[17].x > SIDE_CLIP_MAX_X
            if (inBoundsCount < MIN_IN_BOUNDS_LANDMARKS) {
                return reject(
                    sample.timestampMs,
                    HandGestureRejection.HAND_OUT_OF_FRAME,
                    "inBounds=$inBoundsCount<$MIN_IN_BOUNDS_LANDMARKS"
                )
            }
            if (knucklesClipped) {
                return reject(sample.timestampMs, HandGestureRejection.KNUCKLES_CLIPPED, null)
            }
        }

        val pts = if (sample.worldLandmarks.size >= LANDMARK_COUNT) {
            sample.worldLandmarks
        } else {
            imagePts
        }
        if (pts.size < LANDMARK_COUNT) {
            return reject(
                sample.timestampMs,
                HandGestureRejection.MISSING_LANDMARKS,
                "landmarks=${pts.size}<$LANDMARK_COUNT"
            )
        }

        val nowMs = sample.timestampMs
        val palmScale = distance(pts[0], pts[9])
        if (palmScale < 1e-4f) {
            return reject(nowMs, HandGestureRejection.MISSING_LANDMARKS, "palmScale~0")
        }
        val palmAspect = distance(pts[5], pts[17]) / palmScale
        if (palmAspect < MIN_PALM_ASPECT_RATIO || palmAspect > MAX_PALM_ASPECT_RATIO) {
            return reject(
                nowMs,
                HandGestureRejection.PALM_ANGLE,
                "palmAspect=${fmt(palmAspect)} outside $MIN_PALM_ASPECT_RATIO..$MAX_PALM_ASPECT_RATIO"
            )
        }

        val signature = extractSignature(pts)
        val pinchRatio = distance(pts[4], pts[8]) / palmScale
        val indexMiddleTipRatio = distance(pts[8], pts[12]) / palmScale
        val uprightRef = if (imagePts.size >= LANDMARK_COUNT && imagePalmScale > 1e-4f) {
            imagePts to imagePalmScale
        } else {
            pts to palmScale
        }
        val liveOrientation = extractOrientation(uprightRef.first)
        val handUpright = (uprightRef.first[0].y - uprightRef.first[9].y) >= uprightRef.second * HAND_UPRIGHT_MIN_DY_RATIO
        val peaceUpright = handUpright &&
            (uprightRef.first[5].y - uprightRef.first[8].y) >= uprightRef.second * PEACE_UPRIGHT_MIN_DY_RATIO &&
            (uprightRef.first[9].y - uprightRef.first[12].y) >= uprightRef.second * PEACE_UPRIGHT_MIN_DY_RATIO
        val thumbPointingUp = (uprightRef.first[2].y - uprightRef.first[4].y) >= uprightRef.second * THUMB_VERTICAL_MIN_DY_RATIO
        val thumbPointingDown = (uprightRef.first[4].y - uprightRef.first[2].y) >= uprightRef.second * THUMB_VERTICAL_MIN_DY_RATIO
        val inCooldown = nowMs < cooldownUntilMs

        if (inCooldown) {
            clearCandidate()
            resetPinchState()
            return HandGestureDecision(
                rejection = HandGestureRejection.COOLDOWN,
                rejectionDetail = "remainingMs=${cooldownUntilMs - nowMs}",
                pinchRatio = pinchRatio,
                neuralLabel = sample.neuralGestureName,
                neuralConfidence = sample.neuralConfidence,
                isLatched = latchedTrigger != null,
                inCooldown = true,
                liveSignature = signature,
                liveOrientation = liveOrientation
            )
        }

        val fingerState = analyzeFingers(pts, palmScale)

        // 1. Evaluate dynamic Pinch-In / Pinch-Out first when hand is not a tight fist
        val pinchEligible = !fingerState.allFourCurled && (distance(pts[0], pts[8]) / palmScale) >= 1.05f
        val wantPinchIn = allowDisabledInCalibration || HandGesture.PINCH_IN in enabledBuiltIns
        val wantPinchOut = allowDisabledInCalibration || HandGesture.PINCH_OUT in enabledBuiltIns

        if (pinchEligible && (wantPinchIn || wantPinchOut)) {
            val pinchTrigger = evaluatePinchTransitions(
                pinchRatio = pinchRatio,
                nowMs = nowMs,
                sensitivity = sensitivity,
                wantPinchIn = wantPinchIn,
                wantPinchOut = wantPinchOut
            )
            if (pinchTrigger != null) {
                clearCandidate()
                latchedTrigger = null
                latchedWasContinuous = false
                lastContinuousRepeatMs = 0L
                latchAbsentSinceMs = 0L
                resetPinchState()
                cooldownUntilMs = nowMs + sensitivity.cooldownMs
                return HandGestureDecision(
                    triggered = pinchTrigger,
                    detectedCandidate = pinchTrigger,
                    holdProgress = 1f,
                    pinchRatio = pinchRatio,
                    neuralLabel = sample.neuralGestureName,
                    neuralConfidence = sample.neuralConfidence,
                    isLatched = false,
                    inCooldown = true,
                    liveSignature = signature,
                    liveOrientation = liveOrientation
                )
            }
        } else {
            resetPinchState()
        }

        // 2. Classify static pose (Custom poses take priority, then hybrid neural + 3D built-ins)
        val staticMatch = classifyStaticPose(
            fingerState = fingerState,
            indexMiddleTipRatio = indexMiddleTipRatio,
            handUpright = handUpright,
            peaceUpright = peaceUpright,
            thumbPointingUp = thumbPointingUp,
            thumbPointingDown = thumbPointingDown,
            signature = signature,
            liveOrientation = liveOrientation,
            neuralName = sample.neuralGestureName,
            neuralConfidence = sample.neuralConfidence,
            enabledBuiltIns = enabledBuiltIns,
            customPoses = customPoses,
            allowDisabledInCalibration = allowDisabledInCalibration
        )

        if (staticMatch == null) {
            clearCandidate()
            noteLatchAbsence(nowMs)
            return HandGestureDecision(
                rejection = if (handUpright) {
                    HandGestureRejection.NO_POSE_MATCH
                } else {
                    HandGestureRejection.NOT_UPRIGHT
                },
                rejectionDetail = "neural=${sample.neuralGestureName}/${fmt(sample.neuralConfidence)}, " +
                    "pinch=${fmt(pinchRatio)}",
                pinchRatio = pinchRatio,
                neuralLabel = sample.neuralGestureName,
                neuralConfidence = sample.neuralConfidence,
                isLatched = latchedTrigger != null,
                liveSignature = signature,
                liveOrientation = liveOrientation
            )
        }

        // Stay latched while the same static pose is still held (or returned after a brief flicker)
        if (latchedTrigger == staticMatch) {
            val requiredAbsenceMs = if (latchedWasContinuous) {
                CONTINUOUS_UNLATCH_ABSENCE_MS
            } else {
                UNLATCH_ABSENCE_MS
            }
            val genuinelyLeftAndReturned = latchAbsentSinceMs > 0L &&
                (nowMs - latchAbsentSinceMs) >= requiredAbsenceMs
            if (!genuinelyLeftAndReturned) {
                latchAbsentSinceMs = 0L
                // Continuous hold-to-slide volume: step slowly at a steady pace until the user lowers their hand
                if (latchedWasContinuous && isContinuousRepeatTrigger(staticMatch)) {
                    val repeatDue = (nowMs - lastContinuousRepeatMs) >= CONTINUOUS_VOLUME_STEP_INTERVAL_MS
                    if (repeatDue) {
                        lastContinuousRepeatMs = nowMs
                        return HandGestureDecision(
                            triggered = staticMatch,
                            detectedCandidate = staticMatch,
                            holdProgress = 1f,
                            pinchRatio = pinchRatio,
                            neuralLabel = sample.neuralGestureName,
                            neuralConfidence = sample.neuralConfidence,
                            isLatched = true,
                            isContinuousRepeat = true,
                            liveSignature = signature,
                            liveOrientation = liveOrientation
                        )
                    }
                }
                return HandGestureDecision(
                    detectedCandidate = staticMatch,
                    holdProgress = 1f,
                    pinchRatio = pinchRatio,
                    neuralLabel = sample.neuralGestureName,
                    neuralConfidence = sample.neuralConfidence,
                    isLatched = true,
                    liveSignature = signature,
                    liveOrientation = liveOrientation
                )
            }
            latchedTrigger = null
            latchedWasContinuous = false
            lastContinuousRepeatMs = 0L
            latchAbsentSinceMs = 0L
        } else if (latchedTrigger != null) {
            // Do not clear old latch on a single transient frame of a different pose;
            // allow the new pose to build its own hold, and only unlatch once absence passes or new pose triggers
            noteLatchAbsence(nowMs)
        }

        val wristX = uprightRef.first[0].x
        val wristY = uprightRef.first[0].y
        val maxWristDrift = uprightRef.second * MAX_HOLD_WRIST_DRIFT_RATIO
        val wristDrift = if (candidateFrameCount > 0) {
            val dx = wristX - candidateAnchorWristX
            val dy = wristY - candidateAnchorWristY
            sqrt(dx * dx + dy * dy)
        } else {
            0f
        }
        val frameGapTooLarge = lastCandidateFrameMs > 0L && (nowMs - lastCandidateFrameMs) > MAX_CANDIDATE_FRAME_GAP_MS

        if (candidateTrigger != staticMatch || frameGapTooLarge || wristDrift > maxWristDrift) {
            // Only a reset of the same pose is a rejection; switching to a new pose is a fresh start.
            val resetReason = when {
                candidateTrigger != staticMatch -> null
                frameGapTooLarge -> HandGestureRejection.HOLD_RESET_GAP
                else -> HandGestureRejection.HOLD_RESET_MOVED
            }
            val resetDetail = when (resetReason) {
                HandGestureRejection.HOLD_RESET_GAP -> "gapMs=${nowMs - lastCandidateFrameMs}>$MAX_CANDIDATE_FRAME_GAP_MS"
                HandGestureRejection.HOLD_RESET_MOVED -> "drift=${fmt(wristDrift)}>${fmt(maxWristDrift)}"
                else -> null
            }
            candidateTrigger = staticMatch
            candidateStartMs = nowMs
            candidateFrameCount = 1
            lastCandidateFrameMs = nowMs
            candidateAnchorWristX = wristX
            candidateAnchorWristY = wristY
            return HandGestureDecision(
                rejection = resetReason,
                rejectionDetail = resetDetail,
                detectedCandidate = staticMatch,
                holdProgress = 0f,
                pinchRatio = pinchRatio,
                neuralLabel = sample.neuralGestureName,
                neuralConfidence = sample.neuralConfidence,
                liveSignature = signature,
                liveOrientation = liveOrientation
            )
        }

        candidateFrameCount++
        lastCandidateFrameMs = nowMs

        val heldMs = (nowMs - candidateStartMs).coerceAtLeast(0L)
        val timeProgress = if (sensitivity.holdConfirmMs <= 0L) {
            1f
        } else {
            (heldMs.toFloat() / sensitivity.holdConfirmMs.toFloat()).coerceIn(0f, 1f)
        }
        val frameProgress = (candidateFrameCount.toFloat() / MIN_HOLD_CONFIRM_FRAMES.toFloat()).coerceIn(0f, 1f)
        val progress = minOf(timeProgress, frameProgress)

        if (heldMs >= sensitivity.holdConfirmMs && candidateFrameCount >= MIN_HOLD_CONFIRM_FRAMES) {
            val continuous = !allowDisabledInCalibration && isContinuousRepeatTrigger(staticMatch)
            clearCandidate()
            latchedTrigger = staticMatch
            latchedWasContinuous = continuous
            lastContinuousRepeatMs = if (continuous) nowMs else 0L
            latchAbsentSinceMs = 0L
            cooldownUntilMs = if (continuous) 0L else nowMs + sensitivity.cooldownMs
            resetPinchState()
            return HandGestureDecision(
                triggered = staticMatch,
                detectedCandidate = staticMatch,
                holdProgress = 1f,
                pinchRatio = pinchRatio,
                neuralLabel = sample.neuralGestureName,
                neuralConfidence = sample.neuralConfidence,
                isLatched = true,
                inCooldown = !continuous,
                liveSignature = signature,
                liveOrientation = liveOrientation
            )
        }

        return HandGestureDecision(
            detectedCandidate = staticMatch,
            holdProgress = progress.coerceAtMost(0.99f),
            pinchRatio = pinchRatio,
            neuralLabel = sample.neuralGestureName,
            neuralConfidence = sample.neuralConfidence,
            liveSignature = signature,
            liveOrientation = liveOrientation
        )
    }

    private fun evaluatePinchTransitions(
        pinchRatio: Float,
        nowMs: Long,
        sensitivity: HandGestureSensitivity,
        wantPinchIn: Boolean,
        wantPinchOut: Boolean
    ): HandGestureTrigger? {
        // Pinch-Out check: fingers started pinched (>= 140ms) and now briskly spread wide
        if (wantPinchOut && pinchOutArmedUntilMs > 0L) {
            if (nowMs <= pinchOutArmedUntilMs && pinchRatio >= PINCH_SPREAD_THRESHOLD) {
                return HandGestureTrigger.BuiltIn(HandGesture.PINCH_OUT)
            }
            if (nowMs > pinchOutArmedUntilMs) {
                pinchOutArmedUntilMs = 0L
            }
        }

        // Track open state (arming Pinch-In)
        if (pinchRatio >= PINCH_OPEN_THRESHOLD) {
            lastOpenPinchMs = nowMs
            pinchInHoldStartMs = 0L
            pinchClosedSinceMs = 0L
            return null
        }

        // Track closed/pinched state
        if (pinchRatio <= PINCH_CLOSED_START_THRESHOLD) {
            if (pinchClosedSinceMs == 0L) {
                pinchClosedSinceMs = nowMs
            } else if (wantPinchOut && (nowMs - pinchClosedSinceMs) >= PINCH_OUT_MIN_START_HOLD_MS) {
                pinchOutArmedUntilMs = nowMs + PINCH_TRANSITION_WINDOW_MS
            }

            // Pinch-In: recently transitioned from open -> tightly pinched + brief hold
            if (wantPinchIn &&
                pinchRatio <= PINCH_CLOSED_THRESHOLD &&
                lastOpenPinchMs > 0L &&
                (nowMs - lastOpenPinchMs) <= PINCH_TRANSITION_WINDOW_MS
            ) {
                if (pinchInHoldStartMs == 0L) {
                    pinchInHoldStartMs = nowMs
                } else if ((nowMs - pinchInHoldStartMs) >= sensitivity.pinchHoldMs) {
                    return HandGestureTrigger.BuiltIn(HandGesture.PINCH_IN)
                }
            }
        } else {
            // In intermediate zone between open and closed
            pinchInHoldStartMs = 0L
            if (pinchClosedSinceMs > 0L &&
                wantPinchOut &&
                (nowMs - pinchClosedSinceMs) >= PINCH_OUT_MIN_START_HOLD_MS
            ) {
                pinchOutArmedUntilMs = nowMs + PINCH_TRANSITION_WINDOW_MS
            }
            pinchClosedSinceMs = 0L
        }

        return null
    }

    private fun classifyStaticPose(
        fingerState: FingerState,
        indexMiddleTipRatio: Float,
        handUpright: Boolean,
        peaceUpright: Boolean,
        thumbPointingUp: Boolean,
        thumbPointingDown: Boolean,
        signature: List<Float>?,
        liveOrientation: Pair<Float, Float>?,
        neuralName: String?,
        neuralConfidence: Float,
        enabledBuiltIns: Set<HandGesture>,
        customPoses: List<CustomHandPose>,
        allowDisabledInCalibration: Boolean
    ): HandGestureTrigger? {
        // 1. User-recorded custom hand poses take priority when signature AND orientation cleanly match
        if (signature != null && customPoses.isNotEmpty()) {
            var bestPose: CustomHandPose? = null
            var bestMae = CUSTOM_POSE_MAX_MAE
            for (pose in customPoses) {
                if (!allowDisabledInCalibration && pose.action == SwitchAction.NONE) continue
                val orientationMatches = if (pose.orientationDx != null && pose.orientationDy != null) {
                    liveOrientation != null &&
                        orientationCosine(liveOrientation, pose.orientationDx to pose.orientationDy) >=
                        CUSTOM_POSE_MIN_ORIENTATION_COS
                } else {
                    // Legacy saved poses without orientation require an intentionally upright hand
                    handUpright
                }
                if (!orientationMatches) continue
                val maxDiff = signatureMaxDiff(signature, pose.signature)
                if (maxDiff > CUSTOM_POSE_MAX_FEATURE_DIFF) continue
                val mae = signatureMae(signature, pose.signature)
                if (mae <= bestMae) {
                    bestMae = mae
                    bestPose = pose
                }
            }
            if (bestPose != null) {
                return HandGestureTrigger.Custom(bestPose)
            }
        }

        val strongNeural = neuralConfidence >= NEURAL_CONFIDENCE_MIN

        // 2. Native MediaPipe Thumb Up / Thumb Down (fist is naturally horizontal, so evaluated before handUpright)
        val isThumbUp = strongNeural &&
            neuralName == "Thumb_Up" &&
            fingerState.allFourCurled &&
            fingerState.thumbExt &&
            thumbPointingUp
        if (isThumbUp && (allowDisabledInCalibration || HandGesture.THUMB_UP in enabledBuiltIns)) {
            return HandGestureTrigger.BuiltIn(HandGesture.THUMB_UP)
        }

        val isThumbDown = strongNeural &&
            neuralName == "Thumb_Down" &&
            fingerState.allFourCurled &&
            fingerState.thumbExt &&
            thumbPointingDown
        if (isThumbDown && (allowDisabledInCalibration || HandGesture.THUMB_DOWN in enabledBuiltIns)) {
            return HandGestureTrigger.BuiltIn(HandGesture.THUMB_DOWN)
        }

        // Remaining built-in static poses require an intentionally raised upright hand (knuckles above wrist)
        // so sideways/downward phone-grip hands or hands resting on a chin/pillow never false-trigger
        if (!handUpright) {
            return null
        }

        // 3. Check 3-Finger Sign before neural Open_Palm/Victory since canned model has no 3-finger class
        val isThreeFinger = (fingerState.indexExt && fingerState.middleExt && fingerState.ringExt && fingerState.pinkyCurled) ||
            (fingerState.thumbExt && fingerState.indexExt && fingerState.middleExt && fingerState.ringCurled && fingerState.pinkyCurled)
        if (isThreeFinger && (allowDisabledInCalibration || HandGesture.THREE_FINGER in enabledBuiltIns)) {
            return HandGestureTrigger.BuiltIn(HandGesture.THREE_FINGER)
        }

        // 4. Palm Open (Neural Open_Palm verified by >= 4 extended fingers, OR all 5 fingers extended)
        val isPalmOpen = (strongNeural && neuralName == "Open_Palm" && fingerState.extendedFourCount >= 4) ||
            (fingerState.thumbExt && fingerState.indexExt && fingerState.middleExt && fingerState.ringExt && fingerState.pinkyExt)
        if (isPalmOpen && (allowDisabledInCalibration || HandGesture.PALM_OPEN in enabledBuiltIns)) {
            return HandGestureTrigger.BuiltIn(HandGesture.PALM_OPEN)
        }

        // 5. Peace Sign: require upright index + middle fingers in a clear V with ring & pinky curled
        //    so sideways/downward phone-grip fingers or relaxed parallel fingers never false-trigger
        val neuralPeace = neuralConfidence >= PEACE_NEURAL_CONFIDENCE_MIN &&
            neuralName == "Victory" &&
            fingerState.indexExt &&
            fingerState.middleExt &&
            fingerState.ringCurled &&
            fingerState.pinkyCurled &&
            peaceUpright &&
            indexMiddleTipRatio >= PEACE_NEURAL_MIN_V_SPREAD_RATIO
        val geometricPeace = fingerState.indexExt &&
            fingerState.middleExt &&
            fingerState.ringCurled &&
            fingerState.pinkyCurled &&
            !fingerState.thumbExt &&
            peaceUpright &&
            indexMiddleTipRatio >= PEACE_MIN_V_SPREAD_RATIO
        val isPeaceSign = neuralPeace || geometricPeace
        if (isPeaceSign && (allowDisabledInCalibration || HandGesture.PEACE_SIGN in enabledBuiltIns)) {
            return HandGestureTrigger.BuiltIn(HandGesture.PEACE_SIGN)
        }

        // 6. Closed Palm / Fist: require MediaPipe Closed_Fist neural confirmation + curled fingers + tucked thumb
        //    so gripping/resting curled hands with neural=None never trigger accidental swipe-backs
        val isClosedPalm = strongNeural &&
            neuralName == "Closed_Fist" &&
            fingerState.allFourCurled &&
            !fingerState.thumbExt
        if (isClosedPalm && (allowDisabledInCalibration || HandGesture.CLOSED_PALM in enabledBuiltIns)) {
            return HandGestureTrigger.BuiltIn(HandGesture.CLOSED_PALM)
        }

        return null
    }

    private data class FingerState(
        val thumbExt: Boolean,
        val indexExt: Boolean,
        val middleExt: Boolean,
        val ringExt: Boolean,
        val pinkyExt: Boolean,
        val indexCurled: Boolean,
        val middleCurled: Boolean,
        val ringCurled: Boolean,
        val pinkyCurled: Boolean,
        val allFourTightlyCurled: Boolean
    ) {
        val allFourCurled: Boolean
            get() = indexCurled && middleCurled && ringCurled && pinkyCurled

        val extendedFourCount: Int
            get() = (if (indexExt) 1 else 0) +
                (if (middleExt) 1 else 0) +
                (if (ringExt) 1 else 0) +
                (if (pinkyExt) 1 else 0)
    }

    private fun analyzeFingers(pts: List<HandLandmarkPoint>, palmScale: Float): FingerState {
        val wrist = pts[0]

        fun isExtended(mcpIdx: Int, pipIdx: Int, tipIdx: Int): Boolean {
            val tipToWrist = distance(wrist, pts[tipIdx])
            val pipToWrist = distance(wrist, pts[pipIdx])
            val mcpToWrist = distance(wrist, pts[mcpIdx])
            val tipToMcp = distance(pts[mcpIdx], pts[tipIdx])
            val pipToMcp = distance(pts[mcpIdx], pts[pipIdx])
            return tipToWrist > pipToWrist * 1.12f &&
                tipToWrist > mcpToWrist * 1.28f &&
                tipToMcp > pipToMcp * 1.35f
        }

        fun isCurled(mcpIdx: Int, pipIdx: Int, tipIdx: Int): Boolean {
            val tipToWrist = distance(wrist, pts[tipIdx])
            val pipToWrist = distance(wrist, pts[pipIdx])
            val tipToMcp = distance(pts[mcpIdx], pts[tipIdx])
            val pipToMcp = distance(pts[mcpIdx], pts[pipIdx])
            return tipToWrist < pipToWrist * 1.05f || tipToMcp < pipToMcp * 1.20f
        }

        fun isTightlyCurled(pipIdx: Int, tipIdx: Int): Boolean {
            val tipToWrist = distance(wrist, pts[tipIdx])
            val pipToWrist = distance(wrist, pts[pipIdx])
            return tipToWrist < pipToWrist * 0.98f
        }

        val thumbTipToPinky = distance(pts[4], pts[17])
        val thumbIpToPinky = distance(pts[3], pts[17])
        val thumbTipToIndexMcp = distance(pts[4], pts[5])
        val thumbExt = thumbTipToPinky > thumbIpToPinky * 1.08f && thumbTipToIndexMcp > palmScale * 0.45f

        return FingerState(
            thumbExt = thumbExt,
            indexExt = isExtended(5, 6, 8),
            middleExt = isExtended(9, 10, 12),
            ringExt = isExtended(13, 14, 16),
            pinkyExt = isExtended(17, 18, 20),
            indexCurled = isCurled(5, 6, 8),
            middleCurled = isCurled(9, 10, 12),
            ringCurled = isCurled(13, 14, 16),
            pinkyCurled = isCurled(17, 18, 20),
            allFourTightlyCurled = isTightlyCurled(6, 8) &&
                isTightlyCurled(10, 12) &&
                isTightlyCurled(14, 16) &&
                isTightlyCurled(18, 20)
        )
    }
}
