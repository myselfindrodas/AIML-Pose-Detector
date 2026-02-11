package com.example.aimlposedetector.ui.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import kotlin.math.max
import kotlin.math.min

/**
 * Simple overlay for drawing pose landmarks and skeleton lines on top of the camera preview.
 *
 * - White lines connect body joints.
 * - Red dots mark joint positions.
 * - Lines turn green when PoseAnalyzer reports \"good form\".
 */
class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var results: PoseLandmarkerResult? = null
    private var scaleFactor: Float = 1f
    private var imageWidth: Int = 1
    private var imageHeight: Int = 1
    private var isGoodForm: Boolean = false
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f

    private val pointPaint = Paint().apply {
        color = Color.RED
        strokeWidth = LANDMARK_STROKE_WIDTH
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val linePaint = Paint().apply {
        color = Color.WHITE
        strokeWidth = LANDMARK_STROKE_WIDTH
        style = Paint.Style.STROKE
        isAntiAlias = true
    }

    fun clear() {
        results = null
        invalidate()
    }

    fun setPoseResult(
        poseResult: PoseLandmarkerResult?,
        imageHeight: Int,
        imageWidth: Int,
        runningMode: RunningMode = RunningMode.LIVE_STREAM,
        goodForm: Boolean = false
    ) {
        results = poseResult
        this.imageHeight = imageHeight
        this.imageWidth = imageWidth
        this.isGoodForm = goodForm

        // Use FILL-style scaling and center the landmarks inside this view so
        // the skeleton aligns with the PreviewView content (which uses fillCenter).
        if (width != 0 && height != 0 && imageWidth > 0 && imageHeight > 0) {
            // max() so we cover the full view and crop equally on the short side.
            scaleFactor = max(width * 1f / imageWidth, height * 1f / imageHeight)
            val drawnWidth = imageWidth * scaleFactor
            val drawnHeight = imageHeight * scaleFactor
            offsetX = (width - drawnWidth) / 2f
            offsetY = (height - drawnHeight) / 2f
        }

        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val poseLandmarkerResult = results ?: return

        // Change skeleton color based on form quality.
        val color = if (isGoodForm) Color.GREEN else Color.RED
        linePaint.color = color
        pointPaint.color = color

        for (landmarkList in poseLandmarkerResult.landmarks()) {
            // Draw joints.
            for (landmark in landmarkList) {
                val x = offsetX + landmark.x() * imageWidth * scaleFactor
                val y = offsetY + landmark.y() * imageHeight * scaleFactor
                canvas.drawCircle(x, y, JOINT_RADIUS, pointPaint)
            }

            // Draw skeleton connections using MediaPipe's predefined topology.
            PoseLandmarker.POSE_LANDMARKS.forEach { connection ->
                connection?.let {
                    val start = landmarkList[it.start()]
                    val end = landmarkList[it.end()]

                    canvas.drawLine(
                        offsetX + start.x() * imageWidth * scaleFactor,
                        offsetY + start.y() * imageHeight * scaleFactor,
                        offsetX + end.x() * imageWidth * scaleFactor,
                        offsetY + end.y() * imageHeight * scaleFactor,
                        linePaint
                    )
                }
            }
        }
    }

    companion object {
        private const val LANDMARK_STROKE_WIDTH = 6f
        private const val JOINT_RADIUS = 8f
    }
}

