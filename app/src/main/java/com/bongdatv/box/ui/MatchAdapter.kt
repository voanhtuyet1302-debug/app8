package com.bongdatv.box.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.bongdatv.box.R
import com.bongdatv.box.databinding.ItemMatchCardBinding
import com.bongdatv.box.model.MatchCategory
import com.bongdatv.box.model.MatchItem

class MatchAdapter(
    private val onMatchClicked: (MatchItem) -> Unit
) : RecyclerView.Adapter<MatchAdapter.MatchViewHolder>() {

    private val items = mutableListOf<MatchItem>()

    fun submitList(newItems: List<MatchItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MatchViewHolder {
        val binding = ItemMatchCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MatchViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MatchViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class MatchViewHolder(
        private val binding: ItemMatchCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MatchItem) {
            binding.tvLeagueName.text = item.leagueName
            binding.tvHomeTeam.text = item.homeTeam
            binding.tvAwayTeam.text = item.awayTeam
            binding.tvScoreOrVs.text = item.scoreOrVs
            binding.tvMatchTime.text = item.timeOrStatus
            binding.tvMatchTitle.text = item.matchTitle

            when (item.category) {
                MatchCategory.LIVE -> {
                    binding.tvStatusBadge.text = "● TRỰC TIẾP"
                    binding.tvStatusBadge.setBackgroundResource(R.drawable.bg_badge_live)
                }
                MatchCategory.UPCOMING -> {
                    binding.tvStatusBadge.text = "SẮP ĐÁ"
                    binding.tvStatusBadge.setBackgroundResource(R.drawable.bg_badge_upcoming)
                }
                MatchCategory.SCHEDULE -> {
                    binding.tvStatusBadge.text = "LỊCH TRÌNH"
                    binding.tvStatusBadge.setBackgroundResource(R.drawable.bg_badge_schedule)
                }
            }

            if (item.homeLogo.isNotBlank()) {
                binding.ivHomeLogo.load(item.homeLogo) {
                    crossfade(true)
                    placeholder(R.drawable.ic_ball_placeholder)
                    error(R.drawable.ic_ball_placeholder)
                }
            } else {
                binding.ivHomeLogo.setImageResource(R.drawable.ic_ball_placeholder)
            }

            if (item.awayLogo.isNotBlank()) {
                binding.ivAwayLogo.load(item.awayLogo) {
                    crossfade(true)
                    placeholder(R.drawable.ic_ball_placeholder)
                    error(R.drawable.ic_ball_placeholder)
                }
            } else {
                binding.ivAwayLogo.setImageResource(R.drawable.ic_ball_placeholder)
            }

            binding.cardRoot.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.04f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(140).start()
            }

            binding.cardRoot.setOnClickListener {
                onMatchClicked(item)
            }
        }
    }
}
