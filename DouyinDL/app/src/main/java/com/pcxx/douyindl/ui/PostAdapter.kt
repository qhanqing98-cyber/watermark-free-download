package com.pcxx.douyindl.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.pcxx.douyindl.R
import com.pcxx.douyindl.databinding.ItemPostBinding
import com.pcxx.douyindl.model.MediaPost

/**
 * 解析结果列表：一条作品一张卡片（可一次粘贴多条链接）。
 *
 * 每个作品的九宫格状态存在 [mediaAdapters] 里，按作品 id 复用，滚动不丢。
 */
class PostAdapter(
    private val onSaveAll: (MediaPost) -> Unit,
    private val onSaveOne: (MediaPost, Int) -> Unit,
    private val onCopyLinks: (MediaPost) -> Unit,
) : RecyclerView.Adapter<PostAdapter.VH>() {

    private val posts = mutableListOf<MediaPost>()
    private val mediaAdapters = HashMap<String, MediaAdapter>()

    fun submit(list: List<MediaPost>) {
        posts.clear()
        posts.addAll(list)
        val alive = posts.map { it.id }.toSet()
        mediaAdapters.keys.retainAll(alive)
        notifyDataSetChanged()
    }

    fun append(post: MediaPost) {
        posts.add(post)
        notifyItemInserted(posts.size - 1)
    }

    fun setItemSaving(post: MediaPost, index: Int, saving: Boolean) {
        mediaAdapters[post.id]?.setSaving(index, saving)
    }

    fun setItemSaved(post: MediaPost, index: Int) {
        mediaAdapters[post.id]?.setSaved(index)
    }

    fun indexOf(post: MediaPost): Int = posts.indexOfFirst { it.id == post.id }

    fun all(): List<MediaPost> = posts.toList()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemPostBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(posts[position])

    override fun getItemCount(): Int = posts.size

    private fun mediaAdapterFor(post: MediaPost): MediaAdapter =
        mediaAdapters.getOrPut(post.id) {
            MediaAdapter { itemIndex -> onSaveOne(post, itemIndex) }
        }

    inner class VH(private val b: ItemPostBinding) : RecyclerView.ViewHolder(b.root) {
        init {
            b.rvMedia.layoutManager = GridLayoutManager(b.root.context, 3)
            b.rvMedia.isNestedScrollingEnabled = false
            b.btnSaveAll.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onSaveAll(posts[pos])
            }
            b.btnCopyLinks.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onCopyLinks(posts[pos])
            }
        }

        fun bind(post: MediaPost) {
            val ctx = b.root.context
            b.tvAuthor.text = post.authorLabel
            b.tvMeta.text = if (post.isImage) {
                ctx.getString(R.string.label_meta_images, post.platform.label, post.images.size)
            } else {
                ctx.getString(R.string.label_meta_video, post.platform.label)
            }
            b.tvTitle.text = post.headline
            b.btnSaveAll.text = if (post.isImage) {
                ctx.getString(R.string.btn_save_all)
            } else {
                ctx.getString(R.string.btn_download_video)
            }

            b.ivAvatar.load(post.authorAvatar) { crossfade(true) }

            val adapter = mediaAdapterFor(post)
            if (b.rvMedia.adapter !== adapter) b.rvMedia.adapter = adapter
            adapter.submit(post.items, post.cover)
        }
    }
}
