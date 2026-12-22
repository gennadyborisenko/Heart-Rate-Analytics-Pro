package com.heartrateanalytics.pro.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.databinding.ItemDeviceBinding
import com.heartrateanalytics.pro.service.BleDeviceItem

class DeviceAdapter(
    private val onClick: (BleDeviceItem) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    private var items: List<BleDeviceItem> = emptyList()

    fun submitList(newItems: List<BleDeviceItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val binding = ItemDeviceBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DeviceViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class DeviceViewHolder(private val binding: ItemDeviceBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: BleDeviceItem) {
            binding.tvDeviceNameItem.text = item.name
            binding.tvDeviceAddressItem.text = item.address
            binding.tvDeviceRssi.text = binding.root.context.getString(R.string.device_rssi, item.rssi)
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}
