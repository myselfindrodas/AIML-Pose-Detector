package com.example.aimlposedetector.ui.main

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.aimlposedetector.databinding.ItemExerciseBinding

class ExerciseAdapter(
    private val onItemClick: (ExerciseItem) -> Unit
) : ListAdapter<ExerciseItem, ExerciseAdapter.ExerciseViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ExerciseViewHolder {
        val binding = ItemExerciseBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ExerciseViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ExerciseViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ExerciseViewHolder(
        private val binding: ItemExerciseBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ExerciseItem) {
            val context = binding.root.context
            val accentColor = ContextCompat.getColor(context, item.accentColorRes)

            // Title & description
            binding.textTitle.text = item.title
            binding.textDescription.text = item.description

            // Icon emoji
            binding.textIcon.text = item.iconEmoji

            // Accent strip color
            binding.accentStrip.setBackgroundColor(accentColor)

            // Tint the icon background circle to match accent (light tint)
            val iconBgDrawable = binding.iconBg.background
            if (iconBgDrawable is GradientDrawable) {
                // 15% opacity of accent color
                val tintedColor = (0x26 shl 24) or (accentColor and 0x00FFFFFF)
                iconBgDrawable.setColor(tintedColor)
            }

            binding.root.setOnClickListener { onItemClick(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<ExerciseItem>() {
        override fun areItemsTheSame(oldItem: ExerciseItem, newItem: ExerciseItem): Boolean {
            return oldItem.type == newItem.type
        }

        override fun areContentsTheSame(oldItem: ExerciseItem, newItem: ExerciseItem): Boolean {
            return oldItem == newItem
        }
    }
}
