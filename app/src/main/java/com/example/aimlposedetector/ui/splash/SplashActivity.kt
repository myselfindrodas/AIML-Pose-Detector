package com.example.aimlposedetector.ui.splash

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.animation.AlphaAnimation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.ScaleAnimation
import androidx.appcompat.app.AppCompatActivity
import com.example.aimlposedetector.databinding.ActivitySplashBinding
import com.example.aimlposedetector.ui.main.MainActivity

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        playEntryAnimation()

        Handler(Looper.getMainLooper()).postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }, 2000)
    }

    private fun playEntryAnimation() {
        // Scale-up + fade-in for the icon
        val scaleUp = ScaleAnimation(
            0.6f, 1f, 0.6f, 1f,
            ScaleAnimation.RELATIVE_TO_SELF, 0.5f,
            ScaleAnimation.RELATIVE_TO_SELF, 0.5f
        ).apply {
            duration = 600
            interpolator = DecelerateInterpolator()
        }

        val fadeIn = AlphaAnimation(0f, 1f).apply {
            duration = 600
            interpolator = DecelerateInterpolator()
        }

        val animSet = AnimationSet(true).apply {
            addAnimation(scaleUp)
            addAnimation(fadeIn)
        }

        binding.iconCircle.startAnimation(animSet)
        binding.iconEmoji.startAnimation(animSet)

        // Fade in text slightly later
        val textFade = AlphaAnimation(0f, 1f).apply {
            startOffset = 300
            duration = 500
            interpolator = DecelerateInterpolator()
        }
        binding.textAppName.startAnimation(textFade)
        binding.textTagline.startAnimation(textFade)
    }
}
