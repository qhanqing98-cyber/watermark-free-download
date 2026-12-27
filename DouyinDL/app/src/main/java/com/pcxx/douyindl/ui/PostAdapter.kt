package com.pcxx.douyindl.ui

import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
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
 *
 * 两种卡片形态：
 *   - 媒体作品（抖音 / 小红书 / 公众号 / 微博）：九宫格 + 「全部保存到相册」/「复制直链」
 *   - 纯文本作品（知乎文章，[MediaPost.isText]）：正文（默认收起 4 行，可展开）+「复制全文」
 */
class PostAdapter(
    private val onSaveAll: (MediaPost) -> Unit,
    private val onSaveOne: (MediaPost, Int) -> Unit,
    private val onCopyLinks: (MediaPost) -> Unit,
    private val onCopyText: (MediaPost) -> Unit,
) : RecyclerView.Adapter<PostAdapter.VH>() {

    private val posts = mutableListOf<MediaPost>()
    private val mediaAdapters = HashMap<String, MediaAdapter>()

    /** 已展开正文的纯文本作品 key */
    private val expandedIds = mutableSetOf<String>()

    /** 卡片状态 key 带平台前缀：不同平台可能出现相同的作品 id */
    private fun keyOf(post: MediaPost): String = "${post.platform.id}:${post.id}"

    fun submit(list: List<MediaPost>) {
        posts.clear()
        posts.addAll(list)
        val alive = posts.map { keyOf(it) }.toSet()
        mediaAdapters.keys.retainAll(alive)
        expandedIds.retainAll(alive)
        notifyDataSetChanged()
    }

    fun append(post: MediaPost) {
        posts.add(post)
        notifyItemInserted(posts.size - 1)
    }

    fun setItemSaving(post: MediaPost, index: Int, saving: Boolean) {
        mediaAdapters[keyOf(post)]?.setSaving(index, saving)
    }

    fun setItemSaved(post: MediaPost, index: Int) {
        mediaAdapters[keyOf(post)]?.setSaved(index)
    }

    fun all(): List<MediaPost> = posts.toList()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemPostBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(posts[position])

    override fun getItemCount(): Int = posts.size

    private fun mediaAdapterFor(post: MediaPost): MediaAdapter =
        mediaAdapters.getOrPut(keyOf(post)) {
            MediaAdapter { itemIndex -> onSaveOne(post, itemIndex) }
        }

    inner class VH(private val b: ItemPostBinding) : RecyclerView.ViewHolder(b.root) {
        init {
            b.rvMedia.layoutManager = GridLayoutManager(b.root.context, 3)
            b.rvMedia.isNestedScrollingEnabled = false
        }

        fun bind(post: MediaPost) {
            b.tvAuthor.text = post.authorLabel
            b.tvTitle.text = post.headline
            b.ivAvatar.load(post.authorAvatar) { crossfade(true) }

            if (post.isText) bindText(post) else bindMedia(post)
        }

        /** 纯文本作品（知乎文章）：正文 + 「复制全文」，没有九宫格 / 直链 */
        private fun bindText(post: MediaPost) {
            val ctx = b.root.context
            b.tvMeta.text = ctx.getString(R.string.label_meta_text, post.platform.label)

            val expanded = keyOf(post) in expandedIds
            b.tvBody.visibility = View.VISIBLE
            b.tvBody.text = post.desc
            b.tvBody.maxLines = if (expanded) Int.MAX_VALUE else BODY_COLLAPSED_LINES
            b.tvBody.ellipsize = if (expanded) null else TextUtils.TruncateAt.END
            b.tvToggle.visibility = View.VISIBLE
            b.tvToggle.text = ctx.getString(if (expanded) R.string.action_collapse else R.string.action_expand)
            b.tvToggle.setOnClickListener {
                val key = keyOf(post)
                if (!expandedIds.add(key)) expandedIds.remove(key)
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos)
            }

            b.rvMedia.visibility = View.GONE
            b.btnCopyLinks.visibility = View.GONE
            b.btnSaveAll.text = ctx.getString(R.string.btn_copy_text)
            b.btnSaveAll.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onCopyText(posts[pos])
            }
        }

        /** 媒体作品（抖音 / 小红书 / 公众号 / 微博）：原来的九宫格卡片 */
        private fun bindMedia(post: MediaPost) {
            val ctx = b.root.context
            b.tvBody.visibility = View.GONE
            b.tvToggle.visibility = View.GONE
            b.rvMedia.visibility = View.VISIBLE
            b.btnCopyLinks.visibility = View.VISIBLE

            b.tvMeta.text = if (post.isImage) {
                ctx.getString(R.string.label_meta_images, post.platform.label, post.images.size)
            } else {
                ctx.getString(R.string.label_meta_video, post.platform.label)
            }
            b.btnSaveAll.text = if (post.isImage) {
                ctx.getString(R.string.btn_save_all)
            } else {
                ctx.getString(R.string.btn_download_video)
            }
            b.btnSaveAll.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onSaveAll(posts[pos])
            }
            b.btnCopyLinks.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onCopyLinks(posts[pos])
            }

            val adapter = mediaAdapterFor(post)
            if (b.rvMedia.adapter !== adapter) b.rvMedia.adapter = adapter
            adapter.submit(post.items, post.cover)
        }
    }

    companion object {
        /** 纯文本卡片收起时显示的行数 */
        private const val BODY_COLLAPSED_LINES = 4
    }
}
