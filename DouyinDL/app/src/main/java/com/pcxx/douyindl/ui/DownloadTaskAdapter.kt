package com.pcxx.douyindl.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.pcxx.douyindl.R
import com.pcxx.douyindl.databinding.ItemDownloadTaskBinding
import com.pcxx.douyindl.download.DownloadQueue

/** 下载页的任务 / 记录列表适配器 */
class DownloadTaskAdapter(
    private val onCopyLink: (DownloadQueue.Task) -> Unit,
) : RecyclerView.Adapter<DownloadTaskAdapter.VH>() {

    private val items = mutableListOf<DownloadQueue.Task>()

    fun submit(list: List<DownloadQueue.Task>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemDownloadTaskBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

    inner class VH(private val b: ItemDownloadTaskBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(task: DownloadQueue.Task) {
            val ctx = b.root.context
            b.tvTaskTitle.text = task.post.headline
            b.tvTaskMeta.text = ctx.getString(
                R.string.downloads_meta,
                task.platform.label,
                task.index + 1
            )
            b.tvTaskName.text = task.baseName

            val (stateText, colorRes) = when (task.state) {
                DownloadQueue.State.QUEUED -> R.string.downloads_state_queued to R.color.ink_soft
                DownloadQueue.State.RUNNING -> R.string.downloads_state_running to R.color.brand
                DownloadQueue.State.DONE -> R.string.downloads_state_done to R.color.brand
                DownloadQueue.State.FAILED -> R.string.downloads_state_failed to R.color.error
                DownloadQueue.State.CANCELLED -> R.string.downloads_state_cancelled to R.color.ink_soft
            }
            b.tvTaskState.setText(stateText)
            b.tvTaskState.setTextColor(ContextCompat.getColor(ctx, colorRes))

            b.btnCopyTaskLink.setOnClickListener { onCopyLink(task) }
        }
    }
}
