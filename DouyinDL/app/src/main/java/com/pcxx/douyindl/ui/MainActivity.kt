package com.pcxx.douyindl.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.AppInfo
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.databinding.ActivityMainBinding
import com.pcxx.douyindl.download.DownloadNaming
import com.pcxx.douyindl.download.DownloadQueue
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.platform.Platforms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 界面与流程编排。
 *
 * 这里**不关心平台细节**：文本进 → [Platforms] 找出所有作品 → 逐条解析 → 列表展示 → 下载。
 * 新增平台时这个文件基本不用改；更新流程在 [UpdateController]，剪贴板在 [ClipboardHelper]。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var adapter: PostAdapter
    private lateinit var updateController: UpdateController

    private var pendingAction: (() -> Unit)? = null

    /** 诊断面板最多显示的行数 */
    private val debugTailLines = 12

    /** 最近一次解析成功的作品，供「复制原始数据」使用 */
    private var lastPost: MediaPost? = null

    /** Android 13+ 通知权限：拒绝也不影响下载（只是看不到通知栏进度），不拦流程 */
    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 允许与否都继续 */ }

    /** 下载队列的界面回调：把任务状态同步到九宫格 + 状态行（主线程） */
    private val queueListener = object : DownloadQueue.Listener {
        override fun onTaskChanged(task: DownloadQueue.Task) {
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
            val active = queued > 0 || running
            b.btnCancelDownload.visibility = if (active) View.VISIBLE else View.GONE
            if (active) {
                setStatus(DownloadQueue.statusText(this@MainActivity), busy = true)
            } else {
                setStatus(DownloadQueue.summaryText(this@MainActivity), busy = false)
            }
        }
    }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val act = pendingAction
            pendingAction = null
            if (granted && act != null) act()
            else if (!granted) toast(getString(R.string.toast_permission))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = PostAdapter(
            onSaveAll = { post -> savePost(post) },
            onSaveOne = { post, index -> saveOne(post, index) },
            onCopyLinks = { post -> copyLinks(post) },
            onCopyText = { post -> copyPostText(post) },
        )
        b.rvPosts.layoutManager = LinearLayoutManager(this)
        b.rvPosts.adapter = adapter

        b.btnPaste.setOnClickListener { readClipboard(auto = false) }
        b.btnParse.setOnClickListener { startParse() }
        b.btnCopyLinksTop.setOnClickListener { copyAllParsedLinks() }
        b.btnClearLog.setOnClickListener { Diag.clear(); renderDebug() }
        b.btnCopyRaw.setOnClickListener { copyRawJson() }
        b.cbDebug.setOnCheckedChangeListener { _, checked -> applyDebugMode(checked) }
        b.btnCancelDownload.setOnClickListener { cancelDownloads() }
        updateController = UpdateController(this, b, ::setStatus, ::toast)
        updateController.bind()
        DownloadQueue.listener = queueListener
        b.tvSubtitle.text = getString(R.string.app_subtitle) + " · v" + AppInfo.versionName(this)

        Diag.sink = { runOnUiThread { renderDebug() } }
        applyDebugMode(b.cbDebug.isChecked)

        // 冷启动：优先用外部传入的分享内容，其次读剪贴板
        if (!handleIntent(intent)) readClipboard(auto = true)
    }

    override fun onDestroy() {
        if (DownloadQueue.listener === queueListener) DownloadQueue.listener = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        updateController.onResume()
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
        renderDebug()
        Diag.log("USER", "输入长度 ${text.length}")

        lifecycleScope.launch {
            setStatus(getString(R.string.status_resolving_link), busy = true)

            val links = Platforms.resolveAll(text)
            if (links.isEmpty()) {
                Diag.log("LINK", "没有识别出可解析的作品")
                setStatus(getString(R.string.toast_no_link), busy = false)
                b.btnParse.isEnabled = true
                return@launch
            }
            setStatus(getString(R.string.status_found, links.size), busy = true)
            if (b.cbDebug.isChecked) b.webHost.visibility = View.VISIBLE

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
                    runOnUiThread {
                        b.webHost.visibility = View.VISIBLE
                        b.tvVerifyTip.visibility = View.VISIBLE
                        setStatus(getString(R.string.status_need_verify), busy = true)
                        Diag.log("VERIFY", reason)
                    }
                },
                onPost = { post ->
                    withContext(Dispatchers.Main) {
                        adapter.append(post)
                        lastPost = post
                        b.rvPosts.scrollToPosition(adapter.itemCount - 1)
                    }
                }
            )

            b.webHost.visibility = View.GONE
            b.tvVerifyTip.visibility = View.GONE
            b.btnParse.isEnabled = true
            if (ok > 0) {
                setStatus(getString(R.string.toast_parse_ok_multi, ok), busy = false)
            } else {
                setStatus(getString(R.string.toast_parse_fail), busy = false)
            }
        }
    }

    /** 处理从抖音/小红书「分享」或点击链接进来的内容 */
    private fun handleIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (text.isNullOrBlank()) return false
        b.etInput.setText(text)
        startParse()
        return true
    }

    private fun readClipboard(auto: Boolean) {
        val text = ClipboardHelper.readText(this)
        if (text.isBlank()) {
            if (!auto) toast(getString(R.string.toast_clipboard_empty))
            return
        }
        // 自动模式下只认已知平台的链接，避免无意义的剪贴板读取提示
        if (auto && !Platforms.looksLikeSupported(text)) return

        b.etInput.setText(text)
        b.etInput.setSelection(text.length)
        if (!auto) toast(getString(R.string.toast_clipboard_ok))
    }

    // ---------------- 下载 ----------------

    /** 「取消下载」：清掉排队 + 打断进行中的请求（见 [DownloadQueue.cancelAll]） */
    private fun cancelDownloads() {
        if (!DownloadQueue.isActive) return
        Diag.log("DL", "用户点「取消下载」")
        DownloadQueue.cancelAll()
    }

    /**
     * 下载若干条（「全部保存」= 该作品所有条目；点单个 = 只下那一条）→ 统一进 [DownloadQueue] 排队。
     *
     * 去重：已在队列 / 正在下载的条目 [DownloadQueue.enqueue] 会跳过；返回 0 = 全在下载中 → toast。
     */
    private fun startDownload(post: MediaPost, indexes: List<Int>) {
        val n = DownloadQueue.enqueue(this, post, indexes, DownloadNaming::baseName)
        if (n == 0) {
            toast(getString(R.string.toast_download_busy))
            return
        }
        ensureNotificationPermission()
    }

    /** Android 13+ 首次下载时请求通知权限（前台服务的进度通知）；拒绝也不影响下载 */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    private fun savePost(post: MediaPost) {
        ensureStorage { startDownload(post, post.items.indices.toList()) }
    }

    private fun saveOne(post: MediaPost, index: Int) {
        if (index !in post.items.indices) return
        ensureStorage { startDownload(post, listOf(index)) }
    }

    // ---------------- 复制 ----------------

    private fun copyLinks(post: MediaPost) {
        val links = post.items.joinToString("\n") { it.url }
        if (links.isBlank()) return
        ClipboardHelper.writeText(this, "post", links)
        toast(getString(R.string.toast_copied))
    }

    /** 把所有已解析作品的直链一次性复制出去 */
    private fun copyAllParsedLinks() {
        val posts = adapter.all()
        if (posts.isEmpty()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        val text = posts.joinToString("\n") { post ->
            post.items.joinToString("\n") { it.url }
        }
        if (text.isBlank()) return
        ClipboardHelper.writeText(this, "links", text)
        toast(getString(R.string.toast_copied))
    }

    /** 纯文本作品（知乎文章）：把「标题 + 正文」复制到剪贴板 */
    private fun copyPostText(post: MediaPost) {
        val text = buildString {
            if (post.title.isNotBlank()) append(post.title).append("\n\n")
            append(post.desc)
        }.trim()
        if (text.isBlank()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        ClipboardHelper.writeText(this, "text", text)
        toast(getString(R.string.toast_text_copied, text.length))
    }

    /** 把最近一次捕获到的原始数据复制到剪贴板，便于反馈字段结构 */
    private fun copyRawJson() {
        val raw = lastPost?.rawJson.orEmpty()
        if (raw.isBlank()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        ClipboardHelper.writeText(this, "raw", raw)
        toast(getString(R.string.toast_raw_copied, raw.length))
    }

    // ---------------- 杂项 ----------------

    private fun applyDebugMode(on: Boolean) {
        b.tvDebug.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) b.webHost.visibility = View.GONE
    }

    private fun renderDebug() {
        if (!b.cbDebug.isChecked) return
        val lines = Diag.text().split('\n').filter { it.isNotBlank() }
        b.tvDebug.text = if (lines.size > debugTailLines) {
            lines.takeLast(debugTailLines).joinToString("\n")
        } else {
            lines.joinToString("\n")
        }
    }

    private fun setStatus(text: String, busy: Boolean) {
        b.tvStatus.text = text
        b.progress.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun ensureStorage(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            action()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) action() else {
            pendingAction = action
            permLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
