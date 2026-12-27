package com.pcxx.douyindl.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.pcxx.douyindl.R
import com.pcxx.douyindl.databinding.FragmentDownloadsBinding
import com.pcxx.douyindl.download.DownloadQueue

/**
 * 「下载」页签：当前队列进度 + 本轮下载记录。
 *
 * 队列数据来自全局 [DownloadQueue]（进程内，不持久化）；本页同时监听任务与历史变化。
 */
class DownloadsFragment : Fragment() {

    private var _b: FragmentDownloadsBinding? = null
    private val b get() = _b!!

    private lateinit var adapter: DownloadTaskAdapter

    private val listener = object : DownloadQueue.Listener {
        override fun onTaskChanged(task: DownloadQueue.Task) {
            refresh()
        }

        override fun onQueueChanged(queued: Int, running: Boolean) {
            refresh()
        }

        override fun onHistoryChanged() {
            refresh()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _b = FragmentDownloadsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter = DownloadTaskAdapter { task -> copyLink(task) }
        b.rvDownloads.layoutManager = LinearLayoutManager(requireContext())
        b.rvDownloads.adapter = adapter
        b.btnCancelAll.setOnClickListener { DownloadQueue.cancelAll() }
        b.btnClearHistory.setOnClickListener { DownloadQueue.clearHistory() }
        refresh()
    }

    override fun onStart() {
        super.onStart()
        DownloadQueue.addListener(listener)
        refresh()
    }

    override fun onStop() {
        DownloadQueue.removeListener(listener)
        super.onStop()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    override fun onDestroyView() {
        DownloadQueue.removeListener(listener)
        _b = null
        super.onDestroyView()
    }

    private fun refresh() {
        val binding = _b ?: return
        val ctx = context ?: return
        val active = DownloadQueue.activeTasks()
        val history = DownloadQueue.history()
        adapter.submit(active + history)

        val running = DownloadQueue.isActive
        binding.tvDownloadsEmpty.visibility =
            if (active.isEmpty() && history.isEmpty()) View.VISIBLE else View.GONE
        binding.btnCancelAll.visibility = if (running) View.VISIBLE else View.GONE
        binding.btnClearHistory.visibility = if (history.isNotEmpty()) View.VISIBLE else View.GONE
        binding.tvQueueSummary.text = if (running) {
            getString(R.string.downloads_active_title)
        } else {
            getString(R.string.downloads_idle_title)
        }
        binding.tvQueueSub.text = when {
            running -> DownloadQueue.statusText(ctx)
            history.isNotEmpty() -> getString(R.string.downloads_history_count, history.size)
            else -> getString(R.string.downloads_idle_sub)
        }
    }

    private fun copyLink(task: DownloadQueue.Task) {
        val ctx = context ?: return
        ClipboardHelper.writeText(ctx, "link", task.item.url)
        Toast.makeText(ctx, R.string.toast_copied, Toast.LENGTH_SHORT).show()
    }
}
