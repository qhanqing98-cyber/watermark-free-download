package com.pcxx.douyindl.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.AppInfo
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.databinding.FragmentHomeBinding
import com.pcxx.douyindl.download.DownloadNaming
import com.pcxx.douyindl.download.DownloadQueue
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.platform.Platforms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「解析」页签：粘贴/分享文本 → Platforms 解析 → 结果列表 → 保存到相册。
 *
 * 平台细节都在 platform/，这里只负责输入、状态、结果展示与把任务交给 [DownloadQueue]。
 */
class HomeFragment : Fragment() {

    companion object {
        private const val ARG_AUTO_CLIPBOARD = "auto_clipboard"

        fun newInstance(autoClipboard: Boolean): HomeFragment = HomeFragment().apply {
            arguments = Bundle().apply { putBoolean(ARG_AUTO_CLIPBOARD, autoClipboard) }
        }
    }

    private var _b: FragmentHomeBinding? = null
    private val b get() = _b!!

    private lateinit var adapter: PostAdapter
    private lateinit var permissions: DownloadPermissions
    private var lastPost: MediaPost? = null

    private val queueListener = object : DownloadQueue.Listener {
        override fun onTaskChanged(task: DownloadQueue.Task) {
            if (_b == null) return
            when (task.state) {
                DownloadQueue.State.RUNNING -> adapter.setItemSaving(task.post, task.index, true)
                DownloadQueue.State.DONE -> {
                    adapter.setItemSaving(task.post, task.index, false)
                    adapter.setItemSaved(task.post, task.index)
                }
                else -> adapter.setItemSaving(task.post, task.index, false)
            }
        }

        override fun onQueueChanged(queued: Int, running: Boolean) {
            val binding = _b ?: return
            val ctx = context ?: return
            val active = queued > 0 || running
            binding.btnCancelDownload.visibility = if (active) View.VISIBLE else View.GONE
            if (active) {
                setStatus(DownloadQueue.statusText(ctx), busy = true)
            } else {
                setStatus(DownloadQueue.summaryText(ctx), busy = false)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _b = FragmentHomeBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        permissions = DownloadPermissions(requireActivity() as AppCompatActivity) {
            toast(getString(R.string.toast_permission))
        }

        adapter = PostAdapter(
            onSaveAll = { post -> savePost(post) },
            onSaveOne = { post, index -> saveOne(post, index) },
            onCopyLinks = { post -> copyLinks(post) },
            onCopyText = { post -> copyPostText(post) },
        )
        b.rvPosts.layoutManager = LinearLayoutManager(requireContext())
        b.rvPosts.adapter = adapter

        b.btnPaste.setOnClickListener { readClipboard(auto = false) }
        b.btnParse.setOnClickListener { startParse() }
        b.btnBrowser.setOnClickListener {
            val start = BrowserFragment.startUrlFrom(b.etInput.text?.toString())
            (activity as? MainActivity)?.openBrowser(start)
        }
        b.btnCopyLinksTop.setOnClickListener { copyAllParsedLinks() }
        b.btnCopyRaw.setOnClickListener { copyRawJson() }
        b.btnCancelDownload.setOnClickListener { cancelDownloads() }
        b.tvSubtitle.text = getString(R.string.app_subtitle) + " · v" + AppInfo.versionName(requireContext())

        applyDebugMode()
        if (arguments?.getBoolean(ARG_AUTO_CLIPBOARD) == true) readClipboard(auto = true)
    }

    override fun onStart() {
        super.onStart()
        DownloadQueue.addListener(queueListener)
    }

    override fun onStop() {
        DownloadQueue.removeListener(queueListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        applyDebugMode()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) applyDebugMode()
    }

    override fun onDestroyView() {
        DownloadQueue.removeListener(queueListener)
        _b = null
        super.onDestroyView()
    }

    /** 主界面收到分享 / 点击链接时调用 */
    fun fillAndParse(text: String) {
        if (_b == null) return
        b.etInput.setText(text)
        startParse()
    }

    private fun applyDebugMode() {
        val binding = _b ?: return
        val ctx = context ?: return
        if (!SettingsStore.debugMode(ctx) && binding.tvVerifyTip.visibility != View.VISIBLE) {
            binding.webHost.visibility = View.GONE
        }
    }

    // ---------------- 解析 ----------------

    private fun startParse() {
        val text = b.etInput.text?.toString().orEmpty().trim()
        if (text.isBlank()) {
            toast(getString(R.string.toast_no_link))
            return
        }
        b.btnParse.isEnabled = false
        adapter.submit(emptyList())
        lastPost = null
        Diag.clear()
        Diag.log("USER", "输入长度 ${text.length}")

        viewLifecycleOwner.lifecycleScope.launch {
            setStatus(getString(R.string.status_resolving_link), busy = true)

            val links = Platforms.resolveAll(text)
            if (links.isEmpty()) {
                Diag.log("LINK", "没有识别出可解析的作品")
                setStatus(getString(R.string.toast_no_link), busy = false)
                b.btnParse.isEnabled = true
                return@launch
            }
            setStatus(getString(R.string.status_found, links.size), busy = true)
            if (SettingsStore.debugMode(requireContext())) b.webHost.visibility = View.VISIBLE

            val ok = Platforms.parseAll(
                links = links,
                container = b.webHost,
                onProgress = { index, total, link ->
                    setStatus(
                        getString(R.string.status_parsing_multi, index + 1, total, link.platform.label),
                        busy = true
                    )
                },
                onNeedVerify = { reason ->
                    activity?.runOnUiThread {
                        val binding = _b ?: return@runOnUiThread
                        binding.webHost.visibility = View.VISIBLE
                        binding.tvVerifyTip.visibility = View.VISIBLE
                        setStatus(getString(R.string.status_need_verify), busy = true)
                        Diag.log("VERIFY", reason)
                    }
                },
                onPost = { post ->
                    withContext(Dispatchers.Main) {
                        val binding = _b ?: return@withContext
                        adapter.append(post)
                        lastPost = post
                        binding.rvPosts.scrollToPosition(adapter.itemCount - 1)
                    }
                }
            )

            val binding = _b ?: return@launch
            binding.webHost.visibility = View.GONE
            binding.tvVerifyTip.visibility = View.GONE
            binding.btnParse.isEnabled = true
            if (ok > 0) {
                setStatus(getString(R.string.toast_parse_ok_multi, ok), busy = false)
            } else {
                setStatus(getString(R.string.toast_parse_fail), busy = false)
            }
        }
    }

    private fun readClipboard(auto: Boolean) {
        val ctx = context ?: return
        val text = ClipboardHelper.readText(ctx)
        if (text.isBlank()) {
            if (!auto) toast(getString(R.string.toast_clipboard_empty))
            return
        }
        if (auto && !Platforms.looksLikeSupported(text)) return

        val binding = _b ?: return
        binding.etInput.setText(text)
        binding.etInput.setSelection(text.length)
        if (!auto) toast(getString(R.string.toast_clipboard_ok))
    }

    // ---------------- 下载 ----------------

    private fun cancelDownloads() {
        if (!DownloadQueue.isActive) return
        Diag.log("DL", "用户点「取消下载」")
        DownloadQueue.cancelAll()
    }

    private fun startDownload(post: MediaPost, indexes: List<Int>) {
        val ctx = context ?: return
        val n = DownloadQueue.enqueue(ctx, post, indexes, DownloadNaming::baseName)
        if (n == 0) {
            toast(getString(R.string.toast_download_busy))
            return
        }
        permissions.ensureNotification()
    }

    private fun savePost(post: MediaPost) {
        permissions.ensureStorage { startDownload(post, post.items.indices.toList()) }
    }

    private fun saveOne(post: MediaPost, index: Int) {
        if (index !in post.items.indices) return
        permissions.ensureStorage { startDownload(post, listOf(index)) }
    }

    // ---------------- 复制 ----------------

    private fun copyLinks(post: MediaPost) {
        val ctx = context ?: return
        val links = post.items.joinToString("\n") { it.url }
        if (links.isBlank()) return
        ClipboardHelper.writeText(ctx, "post", links)
        toast(getString(R.string.toast_copied))
    }

    private fun copyAllParsedLinks() {
        val ctx = context ?: return
        val posts = adapter.all()
        if (posts.isEmpty()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        val text = posts.joinToString("\n") { post ->
            post.items.joinToString("\n") { it.url }
        }
        if (text.isBlank()) return
        ClipboardHelper.writeText(ctx, "links", text)
        toast(getString(R.string.toast_copied))
    }

    private fun copyPostText(post: MediaPost) {
        val ctx = context ?: return
        val text = buildString {
            if (post.title.isNotBlank()) append(post.title).append("\n\n")
            append(post.desc)
        }.trim()
        if (text.isBlank()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        ClipboardHelper.writeText(ctx, "text", text)
        toast(getString(R.string.toast_text_copied, text.length))
    }

    private fun copyRawJson() {
        val ctx = context ?: return
        val raw = lastPost?.rawJson.orEmpty()
        if (raw.isBlank()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        ClipboardHelper.writeText(ctx, "raw", raw)
        toast(getString(R.string.toast_raw_copied, raw.length))
    }

    // ---------------- 杂项 ----------------

    private fun setStatus(text: String, busy: Boolean) {
        val binding = _b ?: return
        binding.tvStatus.text = text
        binding.progress.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun toast(msg: String) {
        context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() }
    }
}
