package com.example.aimlposedetector.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.aimlposedetector.R
import com.example.aimlposedetector.databinding.ActivityCameraBinding
import com.example.aimlposedetector.domain.ExerciseType
import com.example.aimlposedetector.utils.PoseLandmarkerHelper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCameraBinding
    private val viewModel: CameraViewModel by viewModels()

    private lateinit var cameraExecutor: ExecutorService
    private var poseLandmarkerHelper: PoseLandmarkerHelper? = null
    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var textToSpeech: TextToSpeech? = null

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                startCamera()
            } else {
                Toast.makeText(this, "Camera permission is required", Toast.LENGTH_SHORT).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableImmersiveFullscreen()

        binding = ActivityCameraBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()

        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                // Use device default locale; adjust if you want a specific language.
                textToSpeech?.language = java.util.Locale.getDefault()
            }
        }

        initExerciseTypeFromIntent()
        setupObservers()
        setupUiActions()
        checkCameraPermissionAndStart()
    }

    override fun onResume() {
        super.onResume()
        // Re-apply immersive mode when returning to activity.
        enableImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        poseLandmarkerHelper?.clear()
        cameraExecutor.shutdown()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
    }

    private fun enableImmersiveFullscreen() {
        // Let content draw edge-to-edge.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())

        // Optional: ensure the bars (if shown) don't dim the preview too much.
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
    }

    private fun initExerciseTypeFromIntent() {
        val typeName = intent.getStringExtra(EXTRA_EXERCISE_TYPE)
        val type = typeName?.let {
            runCatching { ExerciseType.valueOf(it) }.getOrNull()
        } ?: ExerciseType.STANDING

        viewModel.setExerciseType(type)
        binding.textExerciseName.text = when (type) {
            ExerciseType.STANDING -> "Standing Posture"
            ExerciseType.BICEP_CURL -> "Bicep Curls"
            ExerciseType.PUSHUP -> "Pushups"
            ExerciseType.HAMSTRING_PULL -> "Hamstring Pull"
        }
    }

    private fun setupObservers() {
        viewModel.analysisResult.observe(this) { result ->
            // Always update on-screen text.
            binding.textFeedback.text = result.feedbackMessage

            // Voice output ONLY for important events:
            // 1) A rep was just completed  → announce the count.
            // 2) Posture just went wrong   → alert once.
            val shouldSpeak = result.repJustCompleted || result.postureAlert

            if (shouldSpeak) {
                val speech = if (result.repJustCompleted) {
                    result.feedbackMessage           // e.g. "Bicep curl 3 done!"
                } else {
                    "Wrong posture"                  // short alert, not full text
                }
                textToSpeech?.speak(
                    speech,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "POSE_FEEDBACK"
                )
            }
            // Overlay is updated in the pose result callback using the goodForm flag.
        }
    }

    private fun setupUiActions() {
        // Back / close button
        binding.buttonBack.setOnClickListener {
            finish()
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }

        // Switch camera
        binding.buttonSwitchCamera.setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                CameraSelector.LENS_FACING_BACK
            } else {
                CameraSelector.LENS_FACING_FRONT
            }
            startCamera()
        }

        // Reset rep count
        binding.buttonResetCount.setOnClickListener {
            viewModel.resetCounts()
            Toast.makeText(this, R.string.counts_reset, Toast.LENGTH_SHORT).show()
        }
    }

    private fun checkCameraPermissionAndStart() {
        val permission = Manifest.permission.CAMERA
        when {
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED -> {
                startCamera()
            }

            shouldShowRequestPermissionRationale(permission) -> {
                requestPermissionLauncher.launch(permission)
            }

            else -> {
                requestPermissionLauncher.launch(permission)
            }
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_16_9)
                .build()
                .also {
                    it.setSurfaceProvider(binding.previewView.surfaceProvider)
                }

            val imageAnalysis = ImageAnalysis.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_16_9)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        val helper = poseLandmarkerHelper
                        if (helper == null) {
                            // Lazily initialize helper once we know camera is running.
                            poseLandmarkerHelper = PoseLandmarkerHelper(
                                context = this,
                                onResults = { result, inputImage, _ ->
                                    // Dispatch to ViewModel for analysis.
                                    viewModel.onPoseResult(result)

                                    // Read the latest analysis result synchronously for overlay coloring if available.
                                    val currentAnalysis = viewModel.analysisResult.value
                                    val isGoodForm = currentAnalysis?.isGoodForm ?: false

                                    runOnUiThread {
                                        binding.overlayView.setPoseResult(
                                            poseResult = result,
                                            imageHeight = inputImage.height,
                                            imageWidth = inputImage.width,
                                            goodForm = isGoodForm
                                        )
                                    }
                                },
                                onError = { error ->
                                    runOnUiThread {
                                        Toast.makeText(
                                            this,
                                            "Pose detector error: ${error.message}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            )
                            poseLandmarkerHelper?.detectLiveStream(
                                imageProxy = imageProxy,
                                isFrontCamera = lensFacing == CameraSelector.LENS_FACING_FRONT
                            )
                        } else {
                            helper.detectLiveStream(
                                imageProxy = imageProxy,
                                isFrontCamera = lensFacing == CameraSelector.LENS_FACING_FRONT
                            )
                        }
                    }
                }

            val cameraSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
            } catch (exc: Exception) {
                Toast.makeText(this, "Failed to bind camera: ${exc.message}", Toast.LENGTH_SHORT)
                    .show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    companion object {
        private const val EXTRA_EXERCISE_TYPE = "extra_exercise_type"

        fun createIntent(context: android.content.Context, type: ExerciseType): Intent {
            return Intent(context, CameraActivity::class.java).apply {
                putExtra(EXTRA_EXERCISE_TYPE, type.name)
            }
        }
    }
}

