package com.example.vdl

import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.vdl.databinding.ItemDownloadHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private val items: MutableList<DownloadHistoryItem>,
    private val onOpen: (DownloadHistoryItem) -> Unit,
    private val onShare: (DownloadHistoryItem) -> Unit,
    private val onRemove: (DownloadHistoryItem) -> Unit
) : RecyclerView.Adapter<HistoryAdapter.Holder>() {

    private val dateFormat = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

    inner class Holder(val binding: ItemDownloadHistoryBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDownloadHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context

        holder.binding.tvItemTitle.text = item.title
        val sizeStr = if (item.sizeBytes > 0) {
            Formatter.formatShortFileSize(ctx, item.sizeBytes)
        } else {
            ""
        }
        val dateStr = dateFormat.format(Date(item.timestamp))
        holder.binding.tvItemMeta.text = listOf(item.formatLabel, sizeStr, dateStr)
            .filter { it.isNotEmpty() }
            .joinToString(" • ")

        if (item.isAudio) {
            holder.binding.ivItemType.setImageResource(R.drawable.ic_audio)
            holder.binding.badgeType.setCardBackgroundColor(
                ContextCompat.getColor(ctx, R.color.vdl_secondary_container)
            )
            holder.binding.ivItemType.setColorFilter(
                ContextCompat.getColor(ctx, R.color.vdl_secondary)
            )
        } else {
            holder.binding.ivItemType.setImageResource(R.drawable.ic_video)
            holder.binding.badgeType.setCardBackgroundColor(
                ContextCompat.getColor(ctx, R.color.vdl_primary_container)
            )
            holder.binding.ivItemType.setColorFilter(
                ContextCompat.getColor(ctx, R.color.vdl_primary)
            )
        }

        holder.itemView.setOnClickListener { onOpen(item) }
        holder.binding.btnItemOpen.setOnClickListener { onOpen(item) }
        holder.binding.btnItemShare.setOnClickListener { onShare(item) }
        holder.binding.btnItemDelete.setOnClickListener { onRemove(item) }
    }

    override fun getItemCount(): Int = items.size
}
