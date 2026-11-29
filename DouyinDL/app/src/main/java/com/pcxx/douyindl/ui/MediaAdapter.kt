package com.pcxx.douyindl.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.pcxx.douyindl.R
import com.pcxx.douyindl.databinding.ItemMediaBinding
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind

/**
 * 单个作品内的媒体九宫格。
 *
 * 状态（保存中 / 已保存）存在适配器里，随作品 id 复用，滚动不会丢。
 */
class MediaAdapter(
    private val onClick: (index: Int) -> Unit,
) : RecyclerView.Adapter<MediaAdapter.VH>() {

    private val items = mutableListOf<MediaItem>()
    private var coverFallback = ""
    private val savedIdx = mutableSetOf<Int>()
    private val savingIdx = mutableSetOf<Int>()

    fun submit(list: List<MediaItem>, cover: String = "") {
        items.clear()
        items.addAll(list)
        coverFallback = cover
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

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemMediaBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(position)

    override fun getItemCount(): Int = items.size

    inner class VH(private val b: ItemMediaBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(pos: Int) {
            val item = items[pos]
            val isVideo = item.kind == MediaKind.VIDEO
            b.tvIndex.text = if (isVideo) b.root.context.getString(R.string.badge_video)
            else (pos + 1).toString()

            // 图片直接显示原图（coil 会缓存）；视频没有缩略图，退回作品封面
            val thumb = if (isVideo && coverFallback.isNotBlank()) coverFallback else item.url
            b.ivThumb.load(thumb) {
                crossfade(true)
                placeholder(null)
            }

            b.pbItem.visibility = if (pos in savingIdx) View.VISIBLE else View.GONE
            b.tvSaved.visibility = if (pos in savedIdx) View.VISIBLE else View.GONE
            if (pos in savedIdx) b.tvSaved.text = b.root.context.getString(R.string.badge_saved)
            b.root.setOnClickListener { onClick(pos) }
        }
    }
}
