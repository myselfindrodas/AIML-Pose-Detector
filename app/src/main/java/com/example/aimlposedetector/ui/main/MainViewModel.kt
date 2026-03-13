package com.example.aimlposedetector.ui.main

import androidx.lifecycle.ViewModel
import com.example.aimlposedetector.R
import com.example.aimlposedetector.domain.ExerciseType

data class ExerciseItem(
    val type: ExerciseType,
    val title: String,
    val description: String,
    val iconEmoji: String,
    val accentColorRes: Int
)

class MainViewModel : ViewModel() {

    fun getExercises(): List<ExerciseItem> {
        return listOf(
            ExerciseItem(
                type = ExerciseType.STANDING,
                title = "Standing Posture",
                description = "Analyze posture and forward head alignment.",
                iconEmoji = "\uD83E\uDDD1\u200D\uD83E\uDD1D\u200D\uD83E\uDDD1",  // people standing
                accentColorRes = R.color.accent_standing
            ),
            ExerciseItem(
                type = ExerciseType.BICEP_CURL,
                title = "Bicep Curls",
                description = "Track reps and range of motion.",
                iconEmoji = "\uD83D\uDCAA",  // flexed biceps
                accentColorRes = R.color.accent_curl
            ),
            ExerciseItem(
                type = ExerciseType.PUSHUP,
                title = "Pushups",
                description = "Monitor form and body alignment.",
                iconEmoji = "\uD83E\uDD38",  // person cartwheeling (closest to exercise)
                accentColorRes = R.color.accent_pushup
            ),
            ExerciseItem(
                type = ExerciseType.HAMSTRING_PULL,
                title = "Hamstring Pull",
                description = "Pilates move: pull heel toward glutes with control.",
                iconEmoji = "\uD83E\uDDB5",  // leg
                accentColorRes = R.color.accent_hamstring
            )
        )
    }
}
