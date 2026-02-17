"""
PoseAnalyzer -- Python port of the Android Kotlin PoseAnalyzer.

This module analyses body landmark coordinates produced by MediaPipe's
Pose Landmarker and determines:
    1. Whether the person's exercise form is correct (good_form flag).
    2. A human-readable feedback message.
    3. A running rep count (for bicep curls and pushups).
    4. One-shot event flags for rep completion and posture alerts.

It is a standalone, framework-agnostic class.  Feed it a list of
normalised (x, y) landmark tuples from ANY pose detection source
(MediaPipe Python, OpenPose, MoveNet, etc.) and it returns a result.

Usage
-----
    from pose_analyzer import PoseAnalyzer, ExerciseType

    analyzer = PoseAnalyzer()
    result   = analyzer.analyze(ExerciseType.BICEP_CURL, landmarks)

    print(result.is_good_form)      # True / False
    print(result.feedback_message)  # "Correct pose  |  Reps: 3"
    print(result.rep_count)         # 3
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from enum import Enum, auto
from typing import List, Optional, Tuple


# ═══════════════════════════════════════════════════════════════════════
#  DATA TYPES
# ═══════════════════════════════════════════════════════════════════════

class ExerciseType(Enum):
    """Supported exercises."""
    STANDING   = auto()
    BICEP_CURL = auto()
    PUSHUP     = auto()


@dataclass
class PoseAnalysisResult:
    """
    The output of a single analysis frame.

    Attributes
    ----------
    is_good_form : bool
        True when the person's current posture is correct for the
        selected exercise.  Used to colour the skeleton green (True)
        or red (False) in the UI.

    feedback_message : str
        A short sentence to display on screen.  Examples:
        "Correct pose  |  Reps: 2", "Wrong posture! Stand upright."

    rep_count : int
        Cumulative number of properly completed reps so far.

    rep_just_completed : bool
        True ONLY on the single frame where a new rep was just
        finished.  Useful for triggering a sound or voice cue
        exactly once per rep.

    posture_alert : bool
        True ONLY on the single frame where the person's form
        transitioned from good to bad.  Useful for a one-shot
        "Wrong posture" voice warning without repeating every frame.
    """
    is_good_form: bool = False
    feedback_message: str = ""
    rep_count: int = 0
    rep_just_completed: bool = False
    posture_alert: bool = False


# A landmark is simply an (x, y) tuple where both values are normalised
# to the range [0.0, 1.0] relative to the image dimensions.
# x = 0 is the left edge, x = 1 is the right edge.
# y = 0 is the top edge,  y = 1 is the bottom edge.
Landmark = Tuple[float, float]


# ═══════════════════════════════════════════════════════════════════════
#  LANDMARK INDICES  (MediaPipe BlazePose 33-point model)
# ═══════════════════════════════════════════════════════════════════════
#
#  MediaPipe detects 33 landmarks on the human body.  Each landmark has
#  an index number.  We only use a subset -- the ones relevant to the
#  three exercises we support.
#
#  Full map: https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker
#
#  Index   Body part              Index   Body part
#  -----   ---------              -----   ---------
#    7     Left ear                 8     Right ear
#   11     Left shoulder           12     Right shoulder
#   13     Left elbow              14     Right elbow
#   15     Left wrist              16     Right wrist
#   23     Left hip                24     Right hip
#   25     Left knee               26     Right knee
#   27     Left ankle              28     Right ankle

class _J:
    """Landmark index constants (mirrors the Kotlin `J` object)."""
    EAR_R = 8;        EAR_L = 7
    SHOULDER_R = 12;  SHOULDER_L = 11
    ELBOW_R = 14;     ELBOW_L = 13
    WRIST_R = 16;     WRIST_L = 15
    HIP_R = 24;       HIP_L = 23
    KNEE_R = 26;      KNEE_L = 25
    ANKLE_R = 28;     ANKLE_L = 27


# ═══════════════════════════════════════════════════════════════════════
#  POSE ANALYZER
# ═══════════════════════════════════════════════════════════════════════

class PoseAnalyzer:
    """
    Stateful exercise analyser.

    Maintains internal rep-counting state across frames.  Create ONE
    instance per workout session and call ``analyze()`` on every frame.

    The class is intentionally free of any Android, UI, or MediaPipe
    imports so it can be tested in plain Python with mock data.
    """

    def __init__(self) -> None:
        # ── Bicep-curl state ────────────────────────────────────────
        self._curl_was_extended: bool = False   # saw arm-straight frame
        self._curl_reps: int = 0

        # ── Pushup state ────────────────────────────────────────────
        self._push_was_top: bool = False        # saw arms-locked frame
        self._push_reps: int = 0

        # ── Shared: previous frame's good/bad for transition detect ─
        self._was_good_form: bool = False

    # ─────────────────────────────────────────────────────────────────
    #  PUBLIC API
    # ─────────────────────────────────────────────────────────────────

    def reset_counts(self) -> None:
        """Reset all rep counters and internal cycle state to zero."""
        self._curl_was_extended = False
        self._curl_reps = 0
        self._push_was_top = False
        self._push_reps = 0
        self._was_good_form = False

    def analyze(
        self,
        exercise_type: ExerciseType,
        landmarks: Optional[List[Landmark]],
    ) -> PoseAnalysisResult:
        """
        Analyse one frame of pose landmarks.

        Parameters
        ----------
        exercise_type : ExerciseType
            Which exercise the user selected.

        landmarks : list of (x, y) tuples, or None
            The 33 normalised body landmarks from MediaPipe.
            Pass ``None`` or an empty list if no person was detected.

        Returns
        -------
        PoseAnalysisResult
            Contains form quality, feedback text, rep count, and
            one-shot event flags.
        """
        if landmarks is None or len(landmarks) == 0:
            return PoseAnalysisResult(
                is_good_form=False,
                feedback_message="No pose detected -- step into frame.",
                rep_count=self._rep_count_for(exercise_type),
            )

        if exercise_type == ExerciseType.BICEP_CURL:
            return self._analyze_bicep_curl(landmarks)
        elif exercise_type == ExerciseType.PUSHUP:
            return self._analyze_pushup(landmarks)
        else:
            return self._analyze_standing(landmarks)

    # ─────────────────────────────────────────────────────────────────
    #  HELPERS
    # ─────────────────────────────────────────────────────────────────

    def _rep_count_for(self, exercise_type: ExerciseType) -> int:
        """Return the current rep count for the given exercise."""
        if exercise_type == ExerciseType.BICEP_CURL:
            return self._curl_reps
        elif exercise_type == ExerciseType.PUSHUP:
            return self._push_reps
        return 0

    @staticmethod
    def _pt(
        landmarks: List[Landmark], idx: int
    ) -> Optional[Landmark]:
        """
        Safely retrieve a landmark by index.

        Returns None if the index is out of range, which happens when
        the pose model couldn't detect that particular body part.
        """
        if 0 <= idx < len(landmarks):
            return landmarks[idx]
        return None

    @staticmethod
    def calculate_angle(
        a: Landmark, b: Landmark, c: Landmark
    ) -> float:
        """
        Calculate the angle at point ``b`` formed by the line segments
        ``a--b`` and ``c--b``.

        How it works
        ------------
        1. Compute the vector from b to a  (ba_x, ba_y).
        2. Compute the vector from b to c  (bc_x, bc_y).
        3. Use ``atan2`` to find the angle of each vector relative to
           the positive X axis.
        4. Subtract the two angles to get the angle between the vectors.
        5. Convert from radians to degrees.
        6. Normalise into the range [0, 180] so the result is always
           the *interior* angle regardless of direction.

        Example
        -------
        For a bicep curl, a = shoulder, b = elbow, c = wrist.
        - Arm straight: angle ~ 170-180 degrees.
        - Arm fully bent: angle ~ 30-50 degrees.

        Parameters
        ----------
        a, b, c : Landmark
            Three (x, y) coordinate tuples.

        Returns
        -------
        float
            Angle in degrees, always in [0, 180].
        """
        # Vectors from the middle point (b) to each outer point
        ba_x = a[0] - b[0]
        ba_y = a[1] - b[1]
        bc_x = c[0] - b[0]
        bc_y = c[1] - b[1]

        # atan2 gives the angle of each vector from the +X axis
        radians = math.atan2(bc_y, bc_x) - math.atan2(ba_y, ba_x)

        # Convert to degrees and normalise to [0, 360)
        degrees = math.degrees(radians)
        degrees = (degrees + 360) % 360

        # Take the interior angle (always <= 180)
        degrees = min(degrees, 360 - degrees)

        return degrees

    # =================================================================
    #  BICEP CURL
    # =================================================================
    #
    #  Form checks (must ALL pass for GREEN skeleton):
    #    1. Person is upright  -- hip is below shoulder on screen
    #       (hip_y > shoulder_y, since y=0 is the TOP of the image).
    #    2. Elbow is below shoulder -- upper arm hangs down naturally.
    #
    #  The starting position (arms straight at sides), the mid-curl,
    #  and the fully-curled top are ALL valid green positions as long
    #  as the two checks above pass.
    #
    #  Rep cycle (state machine):
    #    EXTENDED  (elbow angle > 150 deg)  -- arm nearly straight
    #         |
    #         v
    #    CURLED    (elbow angle < 50 deg)   -- arm fully bent
    #         =  one rep completed
    #
    #  The cycle then resets -- the person must extend again before
    #  the next curl counts.
    # =================================================================

    def _analyze_bicep_curl(
        self, landmarks: List[Landmark]
    ) -> PoseAnalysisResult:

        # --- Retrieve landmarks (right side, fall back to left) ------
        shoulder = self._pt(landmarks, _J.SHOULDER_R)
        elbow    = self._pt(landmarks, _J.ELBOW_R)
        wrist    = self._pt(landmarks, _J.WRIST_R)
        hip      = self._pt(landmarks, _J.HIP_R)

        if any(p is None for p in (shoulder, elbow, wrist, hip)):
            shoulder = self._pt(landmarks, _J.SHOULDER_L)
            elbow    = self._pt(landmarks, _J.ELBOW_L)
            wrist    = self._pt(landmarks, _J.WRIST_L)
            hip      = self._pt(landmarks, _J.HIP_L)

        if any(p is None for p in (shoulder, elbow, wrist, hip)):
            return PoseAnalysisResult(
                is_good_form=False,
                feedback_message="Show your arm and torso.",
                rep_count=self._curl_reps,
            )

        # --- Measure the elbow angle ---------------------------------
        elbow_angle = self.calculate_angle(shoulder, elbow, wrist)

        # --- Form checks ---------------------------------------------
        #  is_upright: the hip must be BELOW the shoulder on screen.
        #  In normalised coords y increases downward, so hip_y > shoulder_y
        #  means "hip is lower on screen" = person is standing up.
        is_upright = hip[1] > shoulder[1]

        #  elbow_below_shoulder: the upper arm should hang down, so
        #  elbow_y > shoulder_y.
        elbow_below_shoulder = elbow[1] > shoulder[1]

        form_ok = is_upright and elbow_below_shoulder

        # --- Green / red decision ------------------------------------
        is_good_now = form_ok

        # --- Rep counting (state machine) ----------------------------
        is_extended = elbow_angle > 150.0   # arm nearly straight
        is_curled   = elbow_angle < 50.0    # arm fully bent

        just_completed = False

        # Phase 1: record that the arm was fully extended
        if is_extended and form_ok:
            self._curl_was_extended = True

        # Phase 2: if arm is now curled AND we previously saw extension
        #          → one rep is complete
        if is_curled and form_ok and self._curl_was_extended:
            self._curl_reps += 1
            self._curl_was_extended = False
            just_completed = True

        # --- Detect good→bad transition for one-shot voice alert -----
        posture_went_bad = self._was_good_form and not is_good_now
        self._was_good_form = is_good_now

        # --- Build feedback text -------------------------------------
        if not is_good_now and not is_upright:
            feedback = "Wrong posture! Stand upright."
        elif not is_good_now and not elbow_below_shoulder:
            feedback = "Wrong posture! Keep upper arm down."
        elif just_completed:
            feedback = f"Bicep curl {self._curl_reps} done!"
        else:
            feedback = f"Correct pose  |  Reps: {self._curl_reps}"

        return PoseAnalysisResult(
            is_good_form=is_good_now,
            feedback_message=feedback,
            rep_count=self._curl_reps,
            rep_just_completed=just_completed,
            posture_alert=posture_went_bad,
        )

    # =================================================================
    #  PUSHUP
    # =================================================================
    #
    #  Form checks (must ALL pass for GREEN skeleton):
    #    1. Shoulder-hip Y gap is small  (torso is level, not upright).
    #    2. Hip is NOT far below shoulder (rejects frontal standing
    #       where hip_y >> shoulder_y).
    #    3. Ankle is NOT far below shoulder (rejects any standing pose
    #       because when standing, ankle_y is much larger than
    #       shoulder_y).
    #
    #  All three must pass.  Then any phase of the pushup motion
    #  (plank top, mid-way, chest-down) is GREEN.
    #
    #  Rep cycle (state machine):
    #    TOP     (elbow angle > 150 deg)  -- arms locked out
    #         |
    #         v
    #    BOTTOM  (elbow angle < 90 deg)   -- chest near ground
    #         =  one rep completed
    # =================================================================

    def _analyze_pushup(
        self, landmarks: List[Landmark]
    ) -> PoseAnalysisResult:

        # --- Retrieve landmarks (right side, fall back to left) ------
        shoulder = self._pt(landmarks, _J.SHOULDER_R)
        elbow    = self._pt(landmarks, _J.ELBOW_R)
        wrist    = self._pt(landmarks, _J.WRIST_R)
        hip      = self._pt(landmarks, _J.HIP_R)
        ankle    = self._pt(landmarks, _J.ANKLE_R)

        if any(p is None for p in (shoulder, elbow, wrist, hip, ankle)):
            shoulder = self._pt(landmarks, _J.SHOULDER_L)
            elbow    = self._pt(landmarks, _J.ELBOW_L)
            wrist    = self._pt(landmarks, _J.WRIST_L)
            hip      = self._pt(landmarks, _J.HIP_L)
            ankle    = self._pt(landmarks, _J.ANKLE_L)

        if any(p is None for p in (shoulder, elbow, wrist, hip, ankle)):
            return PoseAnalysisResult(
                is_good_form=False,
                feedback_message="Show your full side for pushups.",
                rep_count=self._push_reps,
            )

        # --- Measure angles ------------------------------------------
        elbow_angle = self.calculate_angle(shoulder, elbow, wrist)
        body_angle  = self.calculate_angle(shoulder, hip, ankle)

        # --- Form check: is the person horizontal? -------------------
        #  Three independent tests eliminate false positives from
        #  people who are standing upright.

        # Test 1: shoulder and hip are at a similar screen height
        shoulder_hip_y_diff = abs(shoulder[1] - hip[1])

        # Test 2: hip is NOT much lower than shoulder
        #  (when standing frontally, hip_y - shoulder_y is large)
        hip_far_below_shoulder = (hip[1] - shoulder[1]) > 0.13

        # Test 3: ankle is NOT much lower than shoulder
        #  (when standing, ankle_y - shoulder_y is very large)
        ankle_far_below_shoulder = (ankle[1] - shoulder[1]) > 0.35

        is_horizontal = (
            shoulder_hip_y_diff < 0.20
            and not hip_far_below_shoulder
            and not ankle_far_below_shoulder
        )

        # Body alignment is soft feedback, not a gate for green
        body_straight = body_angle > 150.0

        # --- Green / red decision ------------------------------------
        is_good_now = is_horizontal

        # --- Rep counting (state machine) ----------------------------
        is_top    = elbow_angle > 150.0   # arms locked out
        is_bottom = elbow_angle < 90.0    # chest down

        just_completed = False

        if is_top and is_horizontal:
            self._push_was_top = True

        if is_bottom and is_horizontal and self._push_was_top:
            self._push_reps += 1
            self._push_was_top = False
            just_completed = True

        # --- Detect good→bad transition ------------------------------
        posture_went_bad = self._was_good_form and not is_good_now
        self._was_good_form = is_good_now

        # --- Build feedback text -------------------------------------
        if not is_good_now:
            feedback = "Wrong posture! Get into pushup position."
        elif just_completed:
            feedback = f"Pushup {self._push_reps} done!"
        elif is_good_now and not body_straight:
            feedback = (
                f"Correct pose  |  Reps: {self._push_reps}"
                "  (straighten back)"
            )
        else:
            feedback = f"Correct pose  |  Reps: {self._push_reps}"

        return PoseAnalysisResult(
            is_good_form=is_good_now,
            feedback_message=feedback,
            rep_count=self._push_reps,
            rep_just_completed=just_completed,
            posture_alert=posture_went_bad,
        )

    # =================================================================
    #  STANDING POSTURE
    # =================================================================
    #
    #  Form checks:
    #    1. Person is upright (hip_y > shoulder_y).
    #    2. Ear-Shoulder-Hip angle >= 160 degrees.
    #       If the head juts forward the angle drops, indicating
    #       "forward head posture."
    #
    #  No rep counting -- this is a continuous posture monitor.
    # =================================================================

    def _analyze_standing(
        self, landmarks: List[Landmark]
    ) -> PoseAnalysisResult:

        # --- Retrieve landmarks (right side, fall back to left) ------
        ear      = self._pt(landmarks, _J.EAR_R)
        shoulder = self._pt(landmarks, _J.SHOULDER_R)
        hip      = self._pt(landmarks, _J.HIP_R)

        if any(p is None for p in (ear, shoulder, hip)):
            ear      = self._pt(landmarks, _J.EAR_L)
            shoulder = self._pt(landmarks, _J.SHOULDER_L)
            hip      = self._pt(landmarks, _J.HIP_L)

        if any(p is None for p in (ear, shoulder, hip)):
            return PoseAnalysisResult(
                is_good_form=False,
                feedback_message=(
                    "Stand so your ear, shoulder and hip are visible."
                ),
                rep_count=0,
            )

        # --- Measure angle -------------------------------------------
        angle = self.calculate_angle(ear, shoulder, hip)

        is_upright   = hip[1] > shoulder[1]
        good_posture = is_upright and angle >= 160.0

        # --- Detect good→bad transition ------------------------------
        posture_went_bad = self._was_good_form and not good_posture
        self._was_good_form = good_posture

        # --- Build feedback text -------------------------------------
        if not good_posture and not is_upright:
            feedback = "Wrong posture! Stand upright."
        elif not good_posture:
            feedback = "Wrong posture! Pull head back over shoulders."
        else:
            feedback = "Correct pose"

        return PoseAnalysisResult(
            is_good_form=good_posture,
            feedback_message=feedback,
            rep_count=0,
            rep_just_completed=False,
            posture_alert=posture_went_bad,
        )


# ═══════════════════════════════════════════════════════════════════════
#  QUICK DEMO (runs when you execute this file directly)
# ═══════════════════════════════════════════════════════════════════════

if __name__ == "__main__":
    # Simulate a person doing two bicep curls with correct form.
    # We create fake landmarks -- only the indices we care about need
    # sensible values; the rest can be (0, 0) placeholders.

    def make_landmarks(shoulder, elbow, wrist, hip):
        """Build a 33-element landmark list with only the 4 joints set."""
        lm = [(0.0, 0.0)] * 33
        lm[_J.SHOULDER_R] = shoulder
        lm[_J.ELBOW_R]    = elbow
        lm[_J.WRIST_R]    = wrist
        lm[_J.HIP_R]      = hip
        return lm

    analyzer = PoseAnalyzer()

    # ── Simulate two full curl reps ─────────────────────────────────
    frames = [
        # Frame 1: arm extended (start position)
        make_landmarks(
            shoulder=(0.5, 0.3), elbow=(0.5, 0.5),
            wrist=(0.5, 0.7),   hip=(0.5, 0.6)
        ),
        # Frame 2: arm mid-curl
        make_landmarks(
            shoulder=(0.5, 0.3), elbow=(0.5, 0.5),
            wrist=(0.5, 0.5),   hip=(0.5, 0.6)
        ),
        # Frame 3: arm fully curled → rep 1!
        make_landmarks(
            shoulder=(0.5, 0.3), elbow=(0.5, 0.5),
            wrist=(0.5, 0.35),  hip=(0.5, 0.6)
        ),
        # Frame 4: arm extended again
        make_landmarks(
            shoulder=(0.5, 0.3), elbow=(0.5, 0.5),
            wrist=(0.5, 0.7),   hip=(0.5, 0.6)
        ),
        # Frame 5: arm fully curled → rep 2!
        make_landmarks(
            shoulder=(0.5, 0.3), elbow=(0.5, 0.5),
            wrist=(0.5, 0.35),  hip=(0.5, 0.6)
        ),
    ]

    print("=== Bicep Curl Simulation ===\n")
    for i, frame in enumerate(frames, 1):
        result = analyzer.analyze(ExerciseType.BICEP_CURL, frame)
        print(f"  Frame {i}: good_form={result.is_good_form}, "
              f"reps={result.rep_count}, "
              f"rep_done={result.rep_just_completed}, "
              f"msg=\"{result.feedback_message}\"")

    print(f"\n  Total reps: {result.rep_count}")
    print("\n  Resetting counts...")
    analyzer.reset_counts()
    print(f"  Reps after reset: "
          f"{analyzer.analyze(ExerciseType.BICEP_CURL, frames[0]).rep_count}")
