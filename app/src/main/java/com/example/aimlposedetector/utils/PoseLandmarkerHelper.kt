package com.example.aimlposedetector.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult

/**
 * Thin wrapper around MediaPipe's PoseLandmarker in LIVE_STREAM mode.
 *
 * This is intentionally simplified for the POC:
 * - Only supports LIVE_STREAM.
 * - Uses CPU by default.
 * - Exposes a callback with raw PoseLandmarkerResult and input dimensions.
 *
 * Ensure that a pose landmarker .task model (e.g. pose_landmarker_lite.task)
 * is placed in the app's assets folder.
 */
class PoseLandmarkerHelper(
    private val context: Context,
    private val modelAssetName: String = "pose_landmarker_lite.task",
    private val minPoseDetectionConfidence: Float = DEFAULT_POSE_DETECTION_CONFIDENCE,
    private val minPoseTrackingConfidence: Float = DEFAULT_POSE_TRACKING_CONFIDENCE,
    private val minPosePresenceConfidence: Float = DEFAULT_POSE_PRESENCE_CONFIDENCE,
    private val onResults: (result: PoseLandmarkerResult, inputImage: MPImage, inferenceTimeMs: Long) -> Unit,
    private val onError: (Throwable) -> Unit = {}
) {

    private var poseLandmarker: PoseLandmarker? = null

    init {
        setupPoseLandmarker()
    }

    fun clear() {
        poseLandmarker?.close()
        poseLandmarker = null
    }

    private fun setupPoseLandmarker() {
        val baseOptionsBuilder = BaseOptions.builder()
            .setDelegate(Delegate.CPU)
            .setModelAssetPath(modelAssetName)

        val runningMode = RunningMode.LIVE_STREAM

        try {
            val baseOptions = baseOptionsBuilder.build()

            val optionsBuilder = PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setMinPoseDetectionConfidence(minPoseDetectionConfidence)
                .setMinTrackingConfidence(minPoseTrackingConfidence)
                .setMinPosePresenceConfidence(minPosePresenceConfidence)
                .setRunningMode(runningMode)
                .setResultListener { result, input ->
                    val finishTimeMs = SystemClock.uptimeMillis()
                    val inferenceTime = finishTimeMs - result.timestampMs()
                    onResults(result, input, inferenceTime)
                }
                .setErrorListener { error ->
                    onError(error)
                }

            val options = optionsBuilder.build()
            poseLandmarker = PoseLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            onError(e)
        }
    }

    /**
     * Convert the ImageProxy to an MPImage and feed it to the pose landmarker.
     * This expects to be called from the camera frame analyzer.
     */
    fun detectLiveStream(
        imageProxy: ImageProxy,
        isFrontCamera: Boolean
    ) {
        val landmarker = poseLandmarker ?: return

        val frameTime = SystemClock.uptimeMillis()

        // Safely convert ImageProxy to Bitmap.
        // ImageProxy.toBitmap() handles YUV_420_888 to RGB conversion correctly.
        val bitmapBuffer = try {
            imageProxy.toBitmap()
        } catch (e: Exception) {
            imageProxy.close()
            return
        }

        val matrix = Matrix().apply {
            // Rotate the frame received from the camera to the display orientation
            postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())

            // Flip if using the front camera
            if (isFrontCamera) {
                postScale(
                    -1f,
                    1f,
                    imageProxy.width.toFloat(),
                    imageProxy.height.toFloat()
                )
            }
        }

        val rotatedBitmap = Bitmap.createBitmap(
            bitmapBuffer,
            0,
            0,
            bitmapBuffer.width,
            bitmapBuffer.height,
            matrix,
            true
        )

        // Convert to MPImage
        val mpImage = BitmapImageBuilder(rotatedBitmap).build()

        // Close the proxy
        imageProxy.close()

        landmarker.detectAsync(mpImage, frameTime)
    }

    companion object {
        private const val DEFAULT_POSE_DETECTION_CONFIDENCE = 0.5F
        private const val DEFAULT_POSE_TRACKING_CONFIDENCE = 0.5F
        private const val DEFAULT_POSE_PRESENCE_CONFIDENCE = 0.5F
    }
}
