# AIML Pose Detector

**An AI-powered Android fitness coach that watches your exercise form in real time using your phone's camera.**

The app uses your camera to detect your body position, draws a skeleton overlay on top of you, and tells you -- both on screen and with voice -- whether your form is correct or needs fixing. It also counts your reps automatically, but only when you do them with proper form.

---

## What Does This App Do?

Imagine having a personal trainer looking over your shoulder while you work out. That's what this app does, using AI:

1. **You pick an exercise** from the home screen (Standing Posture, Bicep Curls, or Pushups).
2. **Your phone camera turns on** and you see yourself on screen.
3. **A colored skeleton appears** on top of your body:
   - **Green skeleton** = your form is correct. Keep going!
   - **Red skeleton** = something is wrong. The app tells you what to fix.
4. **Reps are counted automatically** -- but only when done with good form.
5. **Voice feedback** speaks up when you complete a rep or when your posture goes wrong.

---

## Supported Exercises

### 1. Standing Posture
Checks whether you're standing up straight with good alignment.

- **What it looks at:** The angle between your ear, shoulder, and hip.
- **Good posture (green):** You're upright and your head is directly over your shoulders (angle >= 160 degrees).
- **Bad posture (red):** Your head is leaning forward or you're slouching.
- **No rep counting** -- this is a continuous posture check.

### 2. Bicep Curls
Tracks your arm movement and counts reps when you curl correctly.

- **What it looks at:** The angle at your elbow (shoulder-elbow-wrist).
- **Good form (green):** You're standing upright and your upper arm is hanging down naturally. The entire curl range -- arms straight, mid-curl, and fully curled -- all show green.
- **Bad form (red):** You're not upright, or your elbow is raised above your shoulder.
- **Rep counting:** One rep = arm starts straight (>150 degrees) and curls all the way up (<50 degrees). Only counts if your form is correct throughout.

### 3. Pushups
Monitors your body position and counts reps when you do full pushups.

- **What it looks at:** Your elbow angle (for the up/down motion) and whether your body is horizontal (not standing upright).
- **Good form (green):** You're in a horizontal plank-like position. The app checks three things to make sure you're not just standing:
  1. Shoulder and hip are at a similar height.
  2. Hip is not far below shoulder (rules out standing viewed from the front).
  3. Ankle is not far below shoulder (rules out any upright pose).
- **Bad form (red):** You're standing up or not in a pushup position.
- **Rep counting:** One rep = arms locked out at the top (>150 degrees) then chest lowered (<90 degrees). Only counts in a proper horizontal position.

---

## How It Works (The Simple Version)

```
Phone Camera
    |
    v
CameraX captures video frames (30 fps)
    |
    v
MediaPipe AI Model analyzes each frame
and finds 33 body landmark points
(shoulders, elbows, wrists, hips, knees, ankles, etc.)
    |
    v
PoseAnalyzer checks the angles between
joints and decides:
  - Is the form correct? (green or red)
  - Was a rep just completed? (count it)
  - What feedback to show?
    |
    v
Results shown on screen:
  - Skeleton overlay (green/red)
  - Text feedback
  - Voice announcement (on important events only)
```

---

## App Screens

### Splash Screen
A branded blue screen with the app name and tagline "AI-Powered Fitness Coach." Appears for 2 seconds when you open the app, then transitions to the exercise selection.

### Exercise Selection (Home Screen)
A clean list of three exercise cards. Each card has:
- A colored accent indicator (purple for standing, orange for curls, teal for pushups)
- An emoji icon
- A title and short description
- Tap to start that exercise

### Camera Screen
A full-screen immersive camera view with:
- **Skeleton overlay** drawn directly on top of your body
- **Exercise name pill** at the top center
- **Back button** (top left) to return to exercise selection
- **Switch camera button** (top right) to toggle front/rear camera
- **Reset button** (below switch camera) to reset rep counts to zero
- **Feedback bar** at the bottom showing current status and rep count

---

## Project Structure

```
app/src/main/
├── assets/
│   └── pose_landmarker_lite.task    -- MediaPipe AI model file
│
├── java/com/example/aimlposedetector/
│   ├── domain/                      -- Business logic
│   │   ├── ExerciseType.kt          -- Enum: STANDING, BICEP_CURL, PUSHUP
│   │   └── PoseAnalyzer.kt          -- The "brain" that checks form & counts reps
│   │
│   ├── ui/                          -- User interface
│   │   ├── splash/
│   │   │   └── SplashActivity.kt    -- Animated splash screen
│   │   ├── main/
│   │   │   ├── MainActivity.kt      -- Exercise selection screen
│   │   │   ├── MainViewModel.kt     -- Data for the exercise list
│   │   │   └── ExerciseAdapter.kt   -- RecyclerView adapter for exercise cards
│   │   └── camera/
│   │       ├── CameraActivity.kt    -- Camera preview, permissions, TTS voice
│   │       ├── CameraViewModel.kt   -- Bridges camera results to the analyzer
│   │       └── OverlayView.kt       -- Custom view that draws the skeleton
│   │
│   └── utils/
│       └── PoseLandmarkerHelper.kt  -- MediaPipe setup and frame processing
│
└── res/
    ├── layout/                      -- XML screen layouts
    │   ├── activity_splash.xml
    │   ├── activity_main.xml
    │   ├── activity_camera.xml
    │   └── item_exercise.xml
    ├── drawable/                     -- Shape backgrounds (pills, circles, etc.)
    └── values/                       -- Colors, themes, strings
```

---

## Key Technical Decisions

| Decision | Choice | Why |
|----------|--------|-----|
| UI framework | XML Layouts + ViewBinding | Simpler for POC, no Compose overhead |
| ML engine | MediaPipe Pose Landmarker (Lite) | Runs on-device, no internet needed, fast |
| Camera | CameraX | Modern Android camera API, lifecycle-aware |
| Architecture | MVVM | Clean separation of camera/UI from analysis logic |
| Voice feedback | Android TextToSpeech | Built-in, no extra dependencies |
| Skeleton color | Green/Red via OverlayView | Immediate visual feedback without reading text |

---

## How the Pose Analysis Works (Technical Detail)

### Angle Calculation
The core math is measuring the angle between three body points. For example, for a bicep curl, we measure the angle at the elbow formed by the shoulder, elbow, and wrist:

```
Shoulder ---- Elbow
                \
                 \
                  Wrist

Angle at elbow = atan2(wrist - elbow) - atan2(shoulder - elbow)
```

A straight arm is ~180 degrees. A fully curled arm is ~30-50 degrees.

### Form Validation
Each exercise has specific checks:

- **Bicep Curl:** Is the person upright? Is the elbow below the shoulder? If both pass, the skeleton is green regardless of where the arm is in the curl.
- **Pushup:** Is the person horizontal (not standing)? Three checks ensure someone standing upright can't accidentally get a green skeleton or false rep count.
- **Standing:** Is the ear-shoulder-hip angle >= 160 degrees? This catches forward head posture.

### Rep Counting State Machine
Reps use a simple two-state cycle:

```
Bicep Curl:  EXTENDED (arm straight, >150 deg)  -->  CURLED (arm bent, <50 deg)  =  1 rep
Pushup:      TOP (arms locked, >150 deg)         -->  BOTTOM (chest down, <90 deg) =  1 rep
```

A rep only counts if the form checks pass at both states. This prevents counting sloppy reps.

### Voice Feedback Strategy
The app does NOT speak on every frame or every text change (that would sound terrible). Voice only triggers on two events:
1. **Rep completed** -- announces "Bicep curl 3 done!" etc.
2. **Posture breaks** -- says "Wrong posture" once when form goes from good to bad.

While form is correct, the screen silently shows "Correct pose | Reps: X" without voice spam.

---

## Setup & Build

### Prerequisites
- Android Studio (Arctic Fox or newer)
- Android device or emulator with camera (API 24+)
- JDK 17

### Steps

1. **Clone or download** this project.

2. **Download the MediaPipe model** (if not already included):
   - Get `pose_landmarker_lite.task` from [MediaPipe's model page](https://developers.google.com/mediapipe/solutions/vision/pose_landmarker#models)
   - Place it in `app/src/main/assets/`

3. **Open in Android Studio** and let Gradle sync.

4. **Run on a physical device** (recommended) or emulator with camera support.

5. **Grant camera permission** when prompted.

### Build from Command Line
```bash
# Set JAVA_HOME to Android Studio's bundled JDK
# Windows:
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr

# Build debug APK
./gradlew assembleDebug
```

The APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

---

## Dependencies

| Library | Version | Purpose |
|---------|---------|---------|
| AndroidX Core KTX | 1.13.1 | Kotlin extensions for Android APIs |
| AndroidX AppCompat | 1.7.0 | Backward-compatible Activity/Theme |
| Material Components | 1.12.0 | Material Design UI widgets |
| ConstraintLayout | 2.1.4 | Flexible XML layouts |
| RecyclerView | 1.3.2 | Scrollable exercise list |
| Lifecycle (ViewModel, LiveData) | 2.8.6 | MVVM architecture components |
| Kotlin Coroutines | 1.8.1 | Asynchronous programming |
| CameraX | 1.3.4 | Camera preview and frame analysis |
| MediaPipe Tasks Vision | 0.10.14 | On-device pose detection AI |

---

## What This Is (and Isn't)

**This IS:**
- A Proof of Concept (Phase 0 + Phase 1 UI polish) to validate that real-time pose detection and exercise feedback is technically feasible on Android using on-device AI.
- A foundation to build a full fitness coaching app on top of.

**This is NOT (yet):**
- A production app. There's no user accounts, workout history, or data persistence.
- Perfectly accurate. The angle thresholds work well for typical body types and camera angles, but edge cases exist.
- A replacement for a real personal trainer. Use it as a supplementary tool.

---

## Future Ideas (Phase 2+)

- More exercises (squats, lunges, planks, shoulder press)
- Workout sessions with timers and sets
- History and progress tracking with charts
- Custom rep goals
- Better pose model (full or heavy variant for higher accuracy)
- Dark mode support
- Tablet / landscape support

---

## License

This project is for educational and prototyping purposes.
