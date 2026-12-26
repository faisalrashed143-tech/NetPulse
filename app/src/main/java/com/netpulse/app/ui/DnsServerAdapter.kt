package com.netpulse.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.netpulse.app.R
import com.netpulse.app.data.DnsPreset
import com.netpulse.app.databinding.ItemDnsOptionBinding

class DnsServerAdapter(
    private var items: List<DnsPreset>,
    private val selectedId: String,
    private val onSelect: (DnsPreset) -> Unit
) : RecyclerView.Adapter<DnsServerAdapter.DnsVH>() {

    fun updateResults(newItems: List<DnsPreset>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DnsVH {
        val binding = ItemDnsOptionBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return DnsVH(binding)
    }

    override fun onBindViewHolder(holder: DnsVH, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        val isSelected = item.id == selectedId

        holder.binding.tvDnsName.text = if (isSelected) "${item.name}  •  Active" else item.name
        holder.binding.tvDnsName.setTextColor(
            ContextCompat.getColor(
                ctx,
                if (isSelected) R.color.accent_emerald else R.color.text_primary
            )
        )
        holder.binding.tvDnsIps.text = "${item.primaryIp} / ${item.secondaryIp}"
        holder.binding.tvDnsTagline.text = item.tagline

        val ms = item.latencyMs
        holder.binding.tvDnsLatency.text = when {
            ms == null -> "—"
            ms < 0 -> "Timeout"
            else -> "$ms ms"
        }
        val latColor = when {
            ms == null -> R.color.text_muted
            ms < 0 -> R.color.accent_red
            ms <= 60 -> R.color.accent_emerald
            ms <= 140 -> R.color.accent_cyan
            else -> R.color.accent_amber
        }
        holder.binding.tvDnsLatency.setTextColor(ContextCompat.getColor(ctx, latColor))

        holder.itemView.setOnClickListener { onSelect(item) }
    }

    override fun getItemCount(): Int = items.size

    class DnsVH(val binding: ItemDnsOptionBinding) : RecyclerView.ViewHolder(binding.root)
}
