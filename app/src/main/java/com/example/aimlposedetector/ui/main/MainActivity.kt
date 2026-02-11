package com.example.aimlposedetector.ui.main

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.aimlposedetector.databinding.ActivityMainBinding
import com.example.aimlposedetector.ui.camera.CameraActivity

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-edge with light status bar (handled by theme, ensure decor fits).
        WindowCompat.setDecorFitsSystemWindows(window, true)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupExerciseList()
    }

    private fun setupExerciseList() {
        val adapter = ExerciseAdapter { exercise ->
            val intent = CameraActivity.createIntent(this, exercise.type)
            startActivity(intent)
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }

        binding.recyclerExercises.layoutManager = LinearLayoutManager(this)
        binding.recyclerExercises.adapter = adapter

        // Spacing between cards
        binding.recyclerExercises.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(
                outRect: Rect,
                view: View,
                parent: RecyclerView,
                state: RecyclerView.State
            ) {
                outRect.top = 8
                outRect.bottom = 8
            }
        })

        adapter.submitList(viewModel.getExercises())
    }
}
