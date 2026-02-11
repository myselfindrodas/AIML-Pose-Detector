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
    // We read BOTH sides and pick the one with the more visible (lower
    // visibility score is worse) landmarks, so the app works from any
    // camera angle – frontal, left‑side, right‑side.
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
    private var curlWasExtended = false   // saw a "fully extended" frame
    private var curlReps = 0

    // ── Pushup state ─────────────────────────────────────────────────────
    private var pushWasTop = false        // saw a "top / arms locked" frame
    private var pushReps = 0

    // ── Shared: track previous good/bad to detect transitions ──────────
    private var wasGoodForm = false

    /** Resets all rep counts and cycle state back to zero. */
    fun resetCounts() {
        curlWasExtended = false
        curlReps = 0
        pushWasTop = false
        pushReps = 0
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
        }
    }

    private fun repCountFor(type: ExerciseType): Int = when (type) {
        ExerciseType.BICEP_CURL -> curlReps
        ExerciseType.PUSHUP     -> pushReps
        ExerciseType.STANDING   -> 0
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
    //
    //  Correct curl posture (GREEN skeleton):
    //    1. Person is upright (hip below shoulder on screen).
    //    2. Elbow is below shoulder (upper arm hangs down).
    //  That's it.  The starting position (arms straight holding weights),
    //  the mid‑curl, and the fully‑curled top are ALL valid positions.
    //
    //  Rep cycle:
    //    • "Extended" when angle > 150° (arm nearly straight – start).
    //    • "Curled"   when angle < 50°  (arm fully bent – top).
    //    • One rep = extended → curled.
    // =====================================================================
    private fun analyzeBicepCurl(landmarks: List<NormalizedLandmark>): PoseAnalysisResult {
        // Try right side first; fall back to left if missing.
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

        // ── Form checks ──────────────────────────────────────────────────
        // 1) Person is upright (hip‑Y > shoulder‑Y on screen).
        val isUpright = hip.y() > shoulder.y()

        // 2) Upper arm hanging: elbow is below shoulder.
        val elbowBelowShoulder = elbow.y() > shoulder.y()

        val formOk = isUpright && elbowBelowShoulder

        // ── Green / red decision ─────────────────────────────────────────
        // Green for the ENTIRE curl range (arms straight down through fully
        // curled) as long as form checks pass.  The user selected bicep‑curl
        // mode, so standing with arms at sides holding weights IS the
        // correct starting position.
        val isGoodNow = formOk

        // ── Rep counting ─────────────────────────────────────────────────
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

        // ── Detect good→bad transition for voice alert ──────────────────
        val postureWentBad = wasGoodForm && !isGoodNow
        wasGoodForm = isGoodNow

        // ── Feedback text ────────────────────────────────────────────────
        val feedback = when {
            !isGoodNow && !isUpright ->
                "Wrong posture! Stand upright."
            !isGoodNow && !elbowBelowShoulder ->
                "Wrong posture! Keep upper arm down."
            justCompleted ->
                "Bicep curl $curlReps done!"
            else ->
                "Correct pose  |  Reps: $curlReps"
        }

        return PoseAnalysisResult(
            isGoodForm = isGoodNow,
            feedbackMessage = feedback,
            repCount = curlReps,
            repJustCompleted = justCompleted,
            postureAlert = postureWentBad
        )
    }

    // =====================================================================
    //  PUSHUP
    // =====================================================================
    //
    //  Correct pushup posture (GREEN skeleton):
    //    Person must be in a horizontal plank position, NOT standing.
    //    Three checks confirm this:
    //      1. Shoulder and hip are at a similar Y height.
    //      2. Hip is NOT far below shoulder (rejects frontal standing).
    //      3. Ankle is NOT far below shoulder (rejects any upright pose).
    //    All three must pass.  Then any part of the pushup motion (top,
    //    mid, bottom) is GREEN.
    //
    //  Standing upright = RED ("Get into pushup position").
    //
    //  Rep cycle:
    //    • "Top"    when elbow angle > 150° (arms locked out).
    //    • "Bottom" when elbow angle < 90°  (chest down).
    //    • One rep = top → bottom.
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

        // ── Form check ───────────────────────────────────────────────────
        // The person must be in a horizontal pushup / plank position,
        // NOT standing upright.  Three independent checks:
        //
        //   1) Shoulder–hip Y‑gap is small  (torso is level).
        //   2) Hip is NOT far below shoulder (rules out upright standing
        //      viewed from the front, where hip.y >> shoulder.y).
        //   3) Ankle is NOT far below shoulder (when standing the ankle
        //      is way below; in a plank it's at a similar height).
        //
        // All three must pass for the position to count as "horizontal."
        val shoulderHipYDiff = abs(shoulder.y() - hip.y())
        val hipFarBelowShoulder   = (hip.y() - shoulder.y()) > 0.13f
        val ankleFarBelowShoulder = (ankle.y() - shoulder.y()) > 0.35f
        val isHorizontal = shoulderHipYDiff < 0.20f
                && !hipFarBelowShoulder
                && !ankleFarBelowShoulder

        // Body alignment is a softer feedback cue, not a gate for green.
        val bodyStraight = bodyAngle > 150.0

        // ── Green / red decision ─────────────────────────────────────────
        // GREEN for the entire pushup motion as long as the person is in a
        // horizontal position (plank / pushup stance).
        val isGoodNow = isHorizontal

        // ── Rep counting ─────────────────────────────────────────────────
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

        // ── Detect good→bad transition for voice alert ──────────────────
        val postureWentBad = wasGoodForm && !isGoodNow
        wasGoodForm = isGoodNow

        // ── Feedback text ────────────────────────────────────────────────
        val feedback = when {
            !isGoodNow && !isHorizontal ->
                "Wrong posture! Get into pushup position."
            justCompleted ->
                "Pushup $pushReps done!"
            isGoodNow && !bodyStraight ->
                "Correct pose  |  Reps: $pushReps  (straighten back)"
            else ->
                "Correct pose  |  Reps: $pushReps"
        }

        return PoseAnalysisResult(
            isGoodForm = isGoodNow,
            feedbackMessage = feedback,
            repCount = pushReps,
            repJustCompleted = justCompleted,
            postureAlert = postureWentBad
        )
    }

    // =====================================================================
    //  STANDING POSTURE
    // =====================================================================
    //
    //  Good posture:
    //    1. Person is upright (hip below shoulder on screen).
    //    2. Ear‑Shoulder‑Hip angle ≥ 160° (head not forward).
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
            !goodPosture && !isUpright ->
                "Wrong posture! Stand upright."
            !goodPosture ->
                "Wrong posture! Pull head back over shoulders."
            else ->
                "Correct pose"
        }

        return PoseAnalysisResult(
            isGoodForm = goodPosture,
            feedbackMessage = feedback,
            repCount = 0,
            repJustCompleted = false,
            postureAlert = postureWentBad
        )
    }
}
