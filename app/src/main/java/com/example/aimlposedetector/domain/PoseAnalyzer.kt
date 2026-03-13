package com.example.aimlposedetector.domain

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min

data class PoseAnalysisResult(
    val isGoodForm: Boolean,
    val feedbackMessage: String,
    val repCount: Int = 0,
    /** True only on the single frame a rep was just completed. */
    val repJustCompleted: Boolean = false,
    /** True only when posture transitions from good → bad. */
    val postureAlert: Boolean = false
)

/**
 * Analyses pose landmarks for each exercise type.
 *
 * Green skeleton = the person is currently performing the exercise with correct form.
 * Red skeleton   = posture is wrong or not performing the exercise.
 *
 * A rep is counted ONLY when a full correct motion cycle is completed.
 */
class PoseAnalyzer {

    // ── Landmark indices (BlazePose / MediaPipe) ─────────────────────────
    private object J {
        const val EAR_R = 8;       const val EAR_L = 7
        const val SHOULDER_R = 12; const val SHOULDER_L = 11
        const val ELBOW_R = 14;    const val ELBOW_L = 13
        const val WRIST_R = 16;    const val WRIST_L = 15
        const val HIP_R = 24;      const val HIP_L = 23
        const val KNEE_R = 26;     const val KNEE_L = 25
        const val ANKLE_R = 28;    const val ANKLE_L = 27
    }

    // ── Bicep‑curl state ─────────────────────────────────────────────────
    private var curlWasExtended = false
    private var curlReps = 0

    // ── Pushup state ─────────────────────────────────────────────────────
    private var pushWasTop = false
    private var pushReps = 0

    // ── Hamstring-pull (Scissors) state ──────────────────────────────────
    // Tracks the full cycle: Starting Leg Up -> Opposite Leg Up -> Starting Leg Up (Rep Done)
    private var hamstringState = 0
    private var hamstringStartingLeg = ""
    private var hamstringReps = 0

    // ── Shared: track previous good/bad to detect transitions ──────────
    private var wasGoodForm = false

    /** Resets all rep counts and cycle state back to zero. */
    fun resetCounts() {
        curlWasExtended = false
        curlReps = 0

        pushWasTop = false
        pushReps = 0

        hamstringState = 0
        hamstringStartingLeg = ""
        hamstringReps = 0

        wasGoodForm = false
    }

    // ── Public entry point ───────────────────────────────────────────────
    fun analyze(
        exerciseType: ExerciseType,
        poseResult: PoseLandmarkerResult?
    ): PoseAnalysisResult {
        if (poseResult == null || poseResult.landmarks().isEmpty()) {
            return PoseAnalysisResult(
                isGoodForm = false,
                feedbackMessage = "No pose detected – step into frame.",
                repCount = repCountFor(exerciseType)
            )
        }
        val lm = poseResult.landmarks()[0]
        return when (exerciseType) {
            ExerciseType.BICEP_CURL -> analyzeBicepCurl(lm)
            ExerciseType.PUSHUP    -> analyzePushup(lm)
            ExerciseType.STANDING  -> analyzeStanding(lm)
            ExerciseType.HAMSTRING_PULL -> analyzeHamstringPull(lm, poseResult.timestampMs())
        }
    }

    private fun repCountFor(type: ExerciseType): Int = when (type) {
        ExerciseType.BICEP_CURL -> curlReps
        ExerciseType.PUSHUP     -> pushReps
        ExerciseType.STANDING   -> 0
        ExerciseType.HAMSTRING_PULL -> hamstringReps
    }

    // ── Helpers ──────────────────────────────────────────────────────────
    fun calculateAngle(
        a: NormalizedLandmark, b: NormalizedLandmark, c: NormalizedLandmark
    ): Double {
        val abX = (a.x() - b.x()).toDouble()
        val abY = (a.y() - b.y()).toDouble()
        val cbX = (c.x() - b.x()).toDouble()
        val cbY = (c.y() - b.y()).toDouble()
        val rad = atan2(cbY, cbX) - atan2(abY, abX)
        var deg = Math.toDegrees(rad)
        deg = ((deg + 360) % 360)
        deg = min(deg, 360 - deg)
        return deg
    }

    private fun pt(landmarks: List<NormalizedLandmark>, idx: Int): NormalizedLandmark? =
        if (idx in landmarks.indices) landmarks[idx] else null

    // =====================================================================
    //  BICEP CURL
    // =====================================================================
    private fun analyzeBicepCurl(landmarks: List<NormalizedLandmark>): PoseAnalysisResult {
        var shoulder = pt(landmarks, J.SHOULDER_R)
        var elbow    = pt(landmarks, J.ELBOW_R)
        var wrist    = pt(landmarks, J.WRIST_R)
        var hip      = pt(landmarks, J.HIP_R)

        if (shoulder == null || elbow == null || wrist == null || hip == null) {
            shoulder = pt(landmarks, J.SHOULDER_L)
            elbow    = pt(landmarks, J.ELBOW_L)
            wrist    = pt(landmarks, J.WRIST_L)
            hip      = pt(landmarks, J.HIP_L)
        }

        if (shoulder == null || elbow == null || wrist == null || hip == null) {
            return PoseAnalysisResult(false, "Show your arm and torso.", curlReps)
        }

        val elbowAngle = calculateAngle(shoulder, elbow, wrist)
        val isUpright = hip.y() > shoulder.y()
        val elbowBelowShoulder = elbow.y() > shoulder.y()
        val formOk = isUpright && elbowBelowShoulder
        val isGoodNow = formOk

        val isExtended = elbowAngle > 150.0
        val isCurled   = elbowAngle < 50.0

        var justCompleted = false

        if (isExtended && formOk) {
            curlWasExtended = true
        }
        if (isCurled && formOk && curlWasExtended) {
            curlReps += 1
            curlWasExtended = false
            justCompleted = true
        }

        val postureWentBad = wasGoodForm && !isGoodNow
        wasGoodForm = isGoodNow

        val feedback = when {
            !isGoodNow && !isUpright -> "Wrong posture! Stand upright."
            !isGoodNow && !elbowBelowShoulder -> "Wrong posture! Keep upper arm down."
            justCompleted -> "Bicep curl $curlReps done!"
            else -> "Correct pose  |  Reps: $curlReps"
        }

        return PoseAnalysisResult(isGoodNow, feedback, curlReps, justCompleted, postureWentBad)
    }

    // =====================================================================
    //  PUSHUP
    // =====================================================================
    private fun analyzePushup(landmarks: List<NormalizedLandmark>): PoseAnalysisResult {
        var shoulder = pt(landmarks, J.SHOULDER_R)
        var elbow    = pt(landmarks, J.ELBOW_R)
        var wrist    = pt(landmarks, J.WRIST_R)
        var hip      = pt(landmarks, J.HIP_R)
        var ankle    = pt(landmarks, J.ANKLE_R)

        if (shoulder == null || elbow == null || wrist == null || hip == null || ankle == null) {
            shoulder = pt(landmarks, J.SHOULDER_L)
            elbow    = pt(landmarks, J.ELBOW_L)
            wrist    = pt(landmarks, J.WRIST_L)
            hip      = pt(landmarks, J.HIP_L)
            ankle    = pt(landmarks, J.ANKLE_L)
        }

        if (shoulder == null || elbow == null || wrist == null || hip == null || ankle == null) {
            return PoseAnalysisResult(false, "Show your full side for pushups.", pushReps)
        }

        val elbowAngle = calculateAngle(shoulder, elbow, wrist)
        val bodyAngle  = calculateAngle(shoulder, hip, ankle)

        val shoulderHipYDiff = abs(shoulder.y() - hip.y())
        val hipFarBelowShoulder   = (hip.y() - shoulder.y()) > 0.13f
        val ankleFarBelowShoulder = (ankle.y() - shoulder.y()) > 0.35f
        val isHorizontal = shoulderHipYDiff < 0.20f && !hipFarBelowShoulder && !ankleFarBelowShoulder
        val bodyStraight = bodyAngle > 150.0

        val isGoodNow = isHorizontal

        val isTop    = elbowAngle > 150.0
        val isBottom = elbowAngle < 90.0

        var justCompleted = false

        if (isTop && isHorizontal) {
            pushWasTop = true
        }
        if (isBottom && isHorizontal && pushWasTop) {
            pushReps += 1
            pushWasTop = false
            justCompleted = true
        }

        val postureWentBad = wasGoodForm && !isGoodNow
        wasGoodForm = isGoodNow

        val feedback = when {
            !isGoodNow && !isHorizontal -> "Wrong posture! Get into pushup position."
            justCompleted -> "Pushup $pushReps done!"
            isGoodNow && !bodyStraight -> "Correct pose  |  Reps: $pushReps  (straighten back)"
            else -> "Correct pose  |  Reps: $pushReps"
        }

        return PoseAnalysisResult(isGoodNow, feedback, pushReps, justCompleted, postureWentBad)
    }

    // =====================================================================
    //  STANDING POSTURE
    // =====================================================================
    private fun analyzeStanding(landmarks: List<NormalizedLandmark>): PoseAnalysisResult {
        var ear      = pt(landmarks, J.EAR_R)
        var shoulder = pt(landmarks, J.SHOULDER_R)
        var hip      = pt(landmarks, J.HIP_R)

        if (ear == null || shoulder == null || hip == null) {
            ear      = pt(landmarks, J.EAR_L)
            shoulder = pt(landmarks, J.SHOULDER_L)
            hip      = pt(landmarks, J.HIP_L)
        }

        if (ear == null || shoulder == null || hip == null) {
            return PoseAnalysisResult(false, "Stand so your ear, shoulder and hip are visible.", 0)
        }

        val angle = calculateAngle(ear, shoulder, hip)
        val isUpright = hip.y() > shoulder.y()
        val goodPosture = isUpright && angle >= 160.0

        val postureWentBad = wasGoodForm && !goodPosture
        wasGoodForm = goodPosture

        val feedback = when {
            !goodPosture && !isUpright -> "Wrong posture! Stand upright."
            !goodPosture -> "Wrong posture! Pull head back over shoulders."
            else -> "Correct pose"
        }

        return PoseAnalysisResult(goodPosture, feedback, 0, false, postureWentBad)
    }

    // =====================================================================
    //  HAMSTRING PULL (Supine Pilates Scissors)
    // =====================================================================
    //
    //  Correct hamstring stretch posture (GREEN skeleton):
    //    1. Person is lying on their back (shoulder and hip at similar Y).
    //
    //  Rep cycle:
    //    • 1 full rep = Starting Leg Up -> Opposite Leg Up -> Starting Leg Up.
    // =====================================================================
    private fun analyzeHamstringPull(
        landmarks: List<NormalizedLandmark>,
        frameTimeMs: Long
    ): PoseAnalysisResult {

        val shoulder = pt(landmarks, J.SHOULDER_R) ?: pt(landmarks, J.SHOULDER_L)
        val hip      = pt(landmarks, J.HIP_R) ?: pt(landmarks, J.HIP_L)
        val kneeR    = pt(landmarks, J.KNEE_R)
        val ankleR   = pt(landmarks, J.ANKLE_R)
        val kneeL    = pt(landmarks, J.KNEE_L)
        val ankleL   = pt(landmarks, J.ANKLE_L)

        if (shoulder == null || hip == null || kneeR == null || ankleR == null || kneeL == null || ankleL == null) {
            return PoseAnalysisResult(false, "Show your full body side-on.", hamstringReps)
        }

        // ── Form checks ───────────────────────────────────────────────────
        val isLyingDown = abs(shoulder.y() - hip.y()) < 0.35f

        val rightLegStraight = calculateAngle(hip, kneeR, ankleR) > 130.0
        val leftLegStraight  = calculateAngle(hip, kneeL, ankleL) > 130.0
        val legsStraight = rightLegStraight && leftLegStraight

        val isGoodNow = isLyingDown

        // ── Rep counting ─────────────────────────────────────────────────
        val legAngle = calculateAngle(ankleR, hip, ankleL)

        // Up: legs spread apart with one ankle significantly higher on screen.
        val isRightUp = legAngle > 60.0 && ankleR.y() < (ankleL.y() - 0.05f)
        val isLeftUp  = legAngle > 60.0 && ankleL.y() < (ankleR.y() - 0.05f)

        var justCompleted = false

        // State Machine: Leg A Up (State 1) -> Leg B Up (State 2) -> Leg A Up (Rep Done, back to State 1)
        if (isGoodNow) {
            if (isRightUp) {
                if (hamstringState == 0) {
                    hamstringStartingLeg = "RIGHT"
                    hamstringState = 1
                } else if (hamstringState == 1 && hamstringStartingLeg == "LEFT") {
                    hamstringState = 2 // Opposite leg reached
                } else if (hamstringState == 2 && hamstringStartingLeg == "RIGHT") {
                    hamstringReps += 1
                    justCompleted = true
                    hamstringState = 1 // Reset state to 1 for the next consecutive cycle
                }
            } else if (isLeftUp) {
                if (hamstringState == 0) {
                    hamstringStartingLeg = "LEFT"
                    hamstringState = 1
                } else if (hamstringState == 1 && hamstringStartingLeg == "RIGHT") {
                    hamstringState = 2 // Opposite leg reached
                } else if (hamstringState == 2 && hamstringStartingLeg == "LEFT") {
                    hamstringReps += 1
                    justCompleted = true
                    hamstringState = 1 // Reset state to 1 for the next consecutive cycle
                }
            }
        }

        // ── Detect good→bad transition for voice alert ──────────────────
        val postureWentBad = wasGoodForm && !isGoodNow
        wasGoodForm = isGoodNow

        // ── Feedback text ────────────────────────────────────────────────
        val feedback = when {
            !isGoodNow && !isLyingDown ->
                "Wrong posture! Lie flat on your back."
            justCompleted ->
                "Hamstring Pull $hamstringReps done!"
            isGoodNow && !legsStraight ->
                "Correct pose  |  Reps: $hamstringReps  (keep legs straight)"
            else ->
                "Correct pose  |  Reps: $hamstringReps"
        }

        return PoseAnalysisResult(
            isGoodForm = isGoodNow,
            feedbackMessage = feedback,
            repCount = hamstringReps,
            repJustCompleted = justCompleted,
            postureAlert = postureWentBad
        )
    }
}