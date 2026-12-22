package com.heartrateanalytics.pro.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.databinding.ItemHrSessionBinding
import com.heartrateanalytics.pro.util.CsvExporter

class SessionAdapter(
    private val onClick: (SessionEntity) -> Unit
) : RecyclerView.Adapter<SessionAdapter.SessionViewHolder>() {

    private var items: List<SessionEntity> = emptyList()

    fun submitList(newItems: List<SessionEntity>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SessionViewHolder {
        val binding = ItemHrSessionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SessionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SessionViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class SessionViewHolder(private val binding: ItemHrSessionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(session: SessionEntity) {
            val ctx = binding.root.context
            binding.tvSessionDate.text = UiText.dateTime(binding.root.context, session.startedAt)
            val duration = if (session.endedAt > session.startedAt) {
                CsvExporter.formatDuration(session.endedAt - session.startedAt)
            } else {
                "00:00"
            }
            binding.tvSessionMeta.text = ctx.getString(
                R.string.session_meta,
                duration,
                session.avgHr.toString(),
                session.maxHr.toString()
            )
            binding.tvSessionRecords.text =
                ctx.getString(R.string.session_records, session.sampleCount)
            binding.root.setOnClickListener { onClick(session) }
        }
    }
}
