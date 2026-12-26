package com.netpulse.app.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.netpulse.app.R
import com.netpulse.app.data.EventLogEntry
import com.netpulse.app.data.LogSeverity
import com.netpulse.app.databinding.ItemLogEntryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EventLogAdapter : RecyclerView.Adapter<EventLogAdapter.LogVH>() {

    private val items = mutableListOf<EventLogEntry>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun submit(newItems: List<EventLogEntry>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LogVH {
        val binding = ItemLogEntryBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return LogVH(binding)
    }

    override fun onBindViewHolder(holder: LogVH, position: Int) {
        val entry = items[position]
        val ctx = holder.itemView.context
        val colorRes = when (entry.severity) {
            LogSeverity.SUCCESS -> R.color.accent_emerald
            LogSeverity.WARNING -> R.color.accent_amber
            LogSeverity.ERROR -> R.color.accent_red
            LogSeverity.INFO -> R.color.accent_cyan
        }
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(ctx, colorRes))
        }
        holder.binding.viewDot.background = dot
        holder.binding.tvLogMessage.text = entry.message
        holder.binding.tvLogTime.text = timeFmt.format(Date(entry.timestampMs))
    }

    override fun getItemCount(): Int = items.size

    class LogVH(val binding: ItemLogEntryBinding) : RecyclerView.ViewHolder(binding.root)
}
