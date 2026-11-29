package com.pcxx.douyindl

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.pcxx.douyindl.databinding.ItemImageBinding

/** 图文作品的九宫格适配器 */
class ImageAdapter(
    private val onClick: (index: Int) -> Unit,
) : RecyclerView.Adapter<ImageAdapter.VH>() {

    private val items = mutableListOf<String>()
    private val savedIdx = mutableSetOf<Int>()
    private val savingIdx = mutableSetOf<Int>()

    fun submit(list: List<String>) {
        items.clear()
        items.addAll(list)
        savedIdx.clear()
        savingIdx.clear()
        notifyDataSetChanged()
    }

    fun setSaving(index: Int, saving: Boolean) {
        if (saving) savingIdx.add(index) else savingIdx.remove(index)
        if (index in items.indices) notifyItemChanged(index)
    }

    fun setSaved(index: Int) {
        savingIdx.remove(index)
        savedIdx.add(index)
        if (index in items.indices) notifyItemChanged(index)
    }

    fun itemCountValue(): Int = items.size

    val urls: List<String> get() = items

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemImageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(position)

    override fun getItemCount(): Int = items.size

    inner class VH(private val b: ItemImageBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(pos: Int) {
            b.tvIndex.text = (pos + 1).toString()
            b.ivThumb.load(items[pos]) {
                crossfade(true)
                placeholder(null)
            }
            b.pbItem.visibility = if (pos in savingIdx) View.VISIBLE else View.GONE
            b.tvSaved.visibility = if (pos in savedIdx) View.VISIBLE else View.GONE
            if (pos in savedIdx) b.tvSaved.text = "已存"
            b.root.setOnClickListener { onClick(pos) }
        }
    }
}
