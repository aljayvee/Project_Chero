package com.chero.autoswipe.engine

import com.chero.autoswipe.data.HeadGesture
import com.chero.autoswipe.data.HeadMotionSensitivity
import kotlin.math.abs

/**
 * Single on-device head orientation sample extracted from ML Kit Face Detection.
 *
 * Sign conventions (from the viewer's perspective):
 * - [yawRightPositiveDeg]: positive = viewer turned head right, negative = turned head left.
 * - [pitchUpPositiveDeg]: positive = viewer tilted chin up, negative = nodded head down.
 */
data class HeadPoseSample(
    val yawRightPositiveDeg: Float,
    val pitchUpPositiveDeg: Float,
    val timestampMs: Long
)

data class HeadMotionDecision(
    val triggeredGesture: HeadGesture? = null,
    val activeCandidate: HeadGesture? = null,
    val holdProgress: Float = 0f,
    val deltaYawDeg: Float = 0f,
    val deltaPitchDeg: Float = 0f,
    val baselineReady: Boolean = false,
    val isLatchedWaitingReturn: Boolean = false,
    val inCooldown: Boolean = false
)

/**
 * Pure, JVM-testable head-gesture state machine for hands-free assistive control.
 *
 * Key properties for real-world accessibility:
 * - Auto-calibrates neutral posture so users lying down, reclined, or sitting at an angle
 *   do not need to hold their head at absolute 0 degrees.
 * - Slowly adapts neutral baseline only while calm inside the deadzone, freezing adaptation
 *   the moment a deliberate head turn or nod starts.
 * - Requires a brief dwell hold ([HeadMotionSensitivity.holdConfirmMs]) to filter tremors and
 *   accidental glances.
 * - Latches after firing until the head returns near neutral, so turning away to talk never
 *   triggers repeated skips.
 */
class HeadMotionDetector {

    companion object {
        const val CALIBRATION_SAMPLES = 4
        const val NEUTRAL_RETURN_FRACTION = 0.55f
        const val BASELINE_EMA_ALPHA = 0.05f
        const val AXIS_DOMINANCE_MARGIN = 1.2f
        const val FACE_LOST_RECALIBRATE_MS = 3_000L
    }

    private var calibrationCount = 0
    private var calibrationYawSum = 0f
    private var calibrationPitchSum = 0f
    private var baselineYawDeg = 0f
    private var baselinePitchDeg = 0f
    private var baselineReady = false

    private var candidateGesture: HeadGesture? = null
    private var candidateStartMs = 0L
    private var latchedWaitingReturn = false
    private var cooldownUntilMs = 0L
    private var lastFaceSeenMs = 0L

    fun reset() {
        calibrationCount = 0
        calibrationYawSum = 0f
        calibrationPitchSum = 0f
        baselineYawDeg = 0f
        baselinePitchDeg = 0f
        baselineReady = false
        candidateGesture = null
        candidateStartMs = 0L
        latchedWaitingReturn = false
        cooldownUntilMs = 0L
        lastFaceSeenMs = 0L
    }

    /** Clears neutral pose so the next few frames lock in the user's current resting posture. */
    fun recenter() {
        calibrationCount = 0
        calibrationYawSum = 0f
        calibrationPitchSum = 0f
        baselineReady = false
        candidateGesture = null
        candidateStartMs = 0L
        latchedWaitingReturn = false
    }

    fun onNoFace(timestampMs: Long): HeadMotionDecision {
        candidateGesture = null
        candidateStartMs = 0L
        if (lastFaceSeenMs > 0L && timestampMs - lastFaceSeenMs >= FACE_LOST_RECALIBRATE_MS) {
            recenter()
        }
        return HeadMotionDecision(
            baselineReady = baselineReady,
            isLatchedWaitingReturn = latchedWaitingReturn,
            inCooldown = timestampMs < cooldownUntilMs
        )
    }

    fun onPose(
        sample: HeadPoseSample,
        sensitivity: HeadMotionSensitivity,
        enabledGestures: Set<HeadGesture> = HeadGesture.entries.toSet()
    ): HeadMotionDecision {
        val nowMs = sample.timestampMs
        if (lastFaceSeenMs > 0L && nowMs - lastFaceSeenMs >= FACE_LOST_RECALIBRATE_MS) {
            recenter()
        }
        lastFaceSeenMs = nowMs

        if (!baselineReady) {
            calibrationCount++
            calibrationYawSum += sample.yawRightPositiveDeg
            calibrationPitchSum += sample.pitchUpPositiveDeg
            baselineYawDeg = calibrationYawSum / calibrationCount
            baselinePitchDeg = calibrationPitchSum / calibrationCount
            if (calibrationCount >= CALIBRATION_SAMPLES) {
                baselineReady = true
            }
            return HeadMotionDecision(
                deltaYawDeg = 0f,
                deltaPitchDeg = 0f,
                baselineReady = baselineReady,
                inCooldown = nowMs < cooldownUntilMs
            )
        }

        val deltaYaw = sample.yawRightPositiveDeg - baselineYawDeg
        val deltaPitch = sample.pitchUpPositiveDeg - baselinePitchDeg
        val yawReturnBand = sensitivity.yawThresholdDeg * NEUTRAL_RETURN_FRACTION
        val pitchReturnBand = sensitivity.pitchThresholdDeg * NEUTRAL_RETURN_FRACTION
        val inNeutralBand = abs(deltaYaw) <= yawReturnBand && abs(deltaPitch) <= pitchReturnBand

        if (latchedWaitingReturn) {
            if (inNeutralBand) {
                latchedWaitingReturn = false
            } else {
                candidateGesture = null
                candidateStartMs = 0L
                return HeadMotionDecision(
                    deltaYawDeg = deltaYaw,
                    deltaPitchDeg = deltaPitch,
                    baselineReady = true,
                    isLatchedWaitingReturn = true,
                    inCooldown = nowMs < cooldownUntilMs
                )
            }
        }

        // Gently adapt resting posture only while calm inside the neutral band
        if (inNeutralBand) {
            baselineYawDeg += (sample.yawRightPositiveDeg - baselineYawDeg) * BASELINE_EMA_ALPHA
            baselinePitchDeg += (sample.pitchUpPositiveDeg - baselinePitchDeg) * BASELINE_EMA_ALPHA
            candidateGesture = null
            candidateStartMs = 0L
            return HeadMotionDecision(
                deltaYawDeg = deltaYaw,
                deltaPitchDeg = deltaPitch,
                baselineReady = true,
                inCooldown = nowMs < cooldownUntilMs
            )
        }

        val inCooldown = nowMs < cooldownUntilMs
        if (inCooldown) {
            candidateGesture = null
            candidateStartMs = 0L
            return HeadMotionDecision(
                deltaYawDeg = deltaYaw,
                deltaPitchDeg = deltaPitch,
                baselineReady = true,
                inCooldown = true
            )
        }

        val detected = classifyDominantGesture(deltaYaw, deltaPitch, sensitivity, enabledGestures)
        if (detected == null) {
            candidateGesture = null
            candidateStartMs = 0L
            return HeadMotionDecision(
                deltaYawDeg = deltaYaw,
                deltaPitchDeg = deltaPitch,
                baselineReady = true
            )
        }

        if (candidateGesture != detected) {
            candidateGesture = detected
            candidateStartMs = nowMs
            return HeadMotionDecision(
                activeCandidate = detected,
                holdProgress = 0f,
                deltaYawDeg = deltaYaw,
                deltaPitchDeg = deltaPitch,
                baselineReady = true
            )
        }

        val heldMs = (nowMs - candidateStartMs).coerceAtLeast(0L)
        val progress = if (sensitivity.holdConfirmMs <= 0L) {
            1f
        } else {
            (heldMs.toFloat() / sensitivity.holdConfirmMs.toFloat()).coerceIn(0f, 1f)
        }

        if (heldMs >= sensitivity.holdConfirmMs) {
            candidateGesture = null
            candidateStartMs = 0L
            latchedWaitingReturn = true
            cooldownUntilMs = nowMs + sensitivity.cooldownMs
            return HeadMotionDecision(
                triggeredGesture = detected,
                activeCandidate = detected,
                holdProgress = 1f,
                deltaYawDeg = deltaYaw,
                deltaPitchDeg = deltaPitch,
                baselineReady = true,
                isLatchedWaitingReturn = true,
                inCooldown = true
            )
        }

        return HeadMotionDecision(
            activeCandidate = detected,
            holdProgress = progress,
            deltaYawDeg = deltaYaw,
            deltaPitchDeg = deltaPitch,
            baselineReady = true
        )
    }

    private fun classifyDominantGesture(
        deltaYaw: Float,
        deltaPitch: Float,
        sensitivity: HeadMotionSensitivity,
        enabledGestures: Set<HeadGesture>
    ): HeadGesture? {
        val yawRatio = abs(deltaYaw) / sensitivity.yawThresholdDeg
        val pitchRatio = abs(deltaPitch) / sensitivity.pitchThresholdDeg

        val yawCandidate = if (yawRatio >= 1f) {
            if (deltaYaw > 0f) HeadGesture.TURN_RIGHT else HeadGesture.TURN_LEFT
        } else {
            null
        }
        val pitchCandidate = if (pitchRatio >= 1f) {
            if (deltaPitch > 0f) HeadGesture.TILT_UP else HeadGesture.NOD_DOWN
        } else {
            null
        }

        val validYaw = yawCandidate?.takeIf { it in enabledGestures }
        val validPitch = pitchCandidate?.takeIf { it in enabledGestures }

        return when {
            validYaw != null && validPitch == null -> {
                if (pitchRatio < 0.85f || yawRatio >= pitchRatio * AXIS_DOMINANCE_MARGIN) validYaw else null
            }
            validPitch != null && validYaw == null -> {
                if (yawRatio < 0.85f || pitchRatio >= yawRatio * AXIS_DOMINANCE_MARGIN) validPitch else null
            }
            validYaw != null && validPitch != null -> {
                when {
                    yawRatio >= pitchRatio * AXIS_DOMINANCE_MARGIN -> validYaw
                    pitchRatio >= yawRatio * AXIS_DOMINANCE_MARGIN -> validPitch
                    else -> null
                }
            }
            else -> null
        }
    }
}
