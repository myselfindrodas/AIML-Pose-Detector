package com.example.aimlposedetector.ui.camera

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.example.aimlposedetector.domain.ExerciseType
import com.example.aimlposedetector.domain.PoseAnalysisResult
import com.example.aimlposedetector.domain.PoseAnalyzer
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult

class CameraViewModel : ViewModel() {

    private val poseAnalyzer = PoseAnalyzer()

    private val _exerciseType = MutableLiveData<ExerciseType>()
    val exerciseType: LiveData<ExerciseType> = _exerciseType

    private val _analysisResult = MutableLiveData<PoseAnalysisResult>()
    val analysisResult: LiveData<PoseAnalysisResult> = _analysisResult

    fun setExerciseType(type: ExerciseType) {
        _exerciseType.value = type
    }

    fun onPoseResult(result: PoseLandmarkerResult?) {
        val type = _exerciseType.value ?: return
        val analysis = poseAnalyzer.analyze(type, result)
        _analysisResult.postValue(analysis)
    }

    fun resetCounts() {
        poseAnalyzer.resetCounts()
        // Push a zeroed-out result so the UI updates immediately.
        _analysisResult.postValue(
            PoseAnalysisResult(
                isGoodForm = false,
                feedbackMessage = "Counts reset. Go!",
                repCount = 0
            )
        )
    }
}

