package com.pcxx.douyindl.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.databinding.ActivityMainBinding
import com.pcxx.douyindl.download.DownloadCalls
import com.pcxx.douyindl.download.Downloader
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.platform.Platforms
import com.pcxx.douyindl.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 界面与流程编排。
 *
 * 这里**不关心平台细节**：文本进 → [Platforms] 找出所有作品 → 逐条解析 → 列表展示 → 下载。
 * 新增平台时这个文件基本不用改。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var downloader: Downloader
    private lateinit var adapter: PostAdapter

    private var pendingAction: (() -> Unit)? = null

    /** 诊断面板最多显示的行数 */
    private val debugTailLines = 12

    /** 最近一次解析成功的作品，供「复制原始数据」使用 */
    private var lastPost: MediaPost? = null

    /** 检查更新：防止连点 */
    private var checkingUpdate = false

    /** 已下载待安装的 APK：去「允许安装未知应用」设置页授权回来后自动接着装 */
    private var pendingInstallApk: File? = null

    /** 正在下载的条目 key（"post.id#index"）——防连点 / 重复点造成同一条目并发重复下载 */
    private val savingKeys = mutableSetOf<String>()

    /** 正在跑的下载协程（「取消下载」时 job.cancel()） */
    private val downloadJobs = mutableSetOf<Job>()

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

        downloader = Downloader(this)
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
        b.btnCheckUpdate.setOnClickListener { checkUpdate() }
        b.btnCancelDownload.setOnClickListener { cancelDownloads() }
        b.tvSubtitle.text = getString(R.string.app_subtitle) + " · v" + currentVersionName()

        Diag.sink = { runOnUiThread { renderDebug() } }
        applyDebugMode(b.cbDebug.isChecked)

        // 冷启动：优先用外部传入的分享内容，其次读剪贴板
        if (!handleIntent(intent)) readClipboard(auto = true)
    }

    override fun onResume() {
        super.onResume()
        // 从「允许安装未知应用」设置页回来：接着装刚才下载好的包
        val apk = pendingInstallApk ?: return
        if (canInstallPackages()) {
            pendingInstallApk = null
            installApk(apk)
        }
    }

    // ---------------- 检查更新（GitHub Releases） ----------------

    private fun currentVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    private fun currentVersionCode(): Long = try {
        androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(
            packageManager.getPackageInfo(packageName, 0)
        )
    } catch (e: Exception) {
        0L
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()

    private fun checkUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        b.btnCheckUpdate.isEnabled = false
        b.btnCheckUpdate.text = getString(R.string.btn_checking_update)
        setStatus(getString(R.string.status_checking_update), busy = true)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { Updater.fetchLatest() }
            checkingUpdate = false
            b.btnCheckUpdate.isEnabled = true
            b.btnCheckUpdate.text = getString(R.string.btn_check_update)

            result.fold(
                onSuccess = { info ->
                    Diag.log("UPDATE", "最新 release v${info.versionName}，附件 ${info.apkName}")
                    if (Updater.hasUpdate(info, currentVersionCode(), currentVersionName())) {
                        setStatus(getString(R.string.status_update_available, info.versionName), busy = false)
                        showUpdateDialog(info)
                    } else {
                        setStatus(getString(R.string.status_latest, currentVersionName()), busy = false)
                        toast(getString(R.string.toast_latest, currentVersionName()))
                    }
                },
                onFailure = { e ->
                    Diag.log("UPDATE", "检查失败：${e.message}")
                    setStatus(getString(R.string.status_update_fail), busy = false)
                    toast(getString(R.string.toast_update_fail, e.message ?: e.javaClass.simpleName))
                }
            )
        }
    }

    private fun showUpdateDialog(info: Updater.UpdateInfo) {
        val notes = info.notes.trim().ifBlank { getString(R.string.update_dialog_no_notes) }.take(1500)
        val size = if (info.size > 0) {
            "\n\n" + getString(R.string.update_dialog_size, String.format("%.1f MB", info.size / 1048576.0))
        } else ""
        val msg = notes + size + "\n\n" + getString(R.string.update_dialog_current, currentVersionName())

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.update_dialog_title, info.versionName))
            .setMessage(msg)
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.btn_update_now) { _, _ -> downloadUpdate(info) }
            .show()
    }

    private fun downloadUpdate(info: Updater.UpdateInfo) {
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.update_downloading_title, info.versionName))
            .setMessage(getString(R.string.update_downloading_percent, 0))
            .setCancelable(false)
            .create()
        dlg.show()

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                Updater.download(this@MainActivity, info) { done, total ->
                    val text = if (total > 0) {
                        getString(R.string.update_downloading_percent, (done * 100 / total).toInt())
                    } else {
                        getString(R.string.update_downloading_bytes, (done / 1048576).toInt())
                    }
                    runOnUiThread { dlg.setMessage(text) }
                }
            }
            dlg.dismiss()

            result.fold(
                onSuccess = { file ->
                    Diag.log("UPDATE", "下载完成并校验通过：${file.name}（${file.length() / 1024} KB）")
                    toast(getString(R.string.toast_update_installing))
                    if (canInstallPackages()) {
                        installApk(file)
                    } else {
                        pendingInstallApk = file
                        toast(getString(R.string.toast_need_install_permission))
                        runCatching {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        }
                    }
                },
                onFailure = { e ->
                    Diag.log("UPDATE", "下载/校验失败：${e.message}")
                    toast(getString(R.string.toast_update_download_fail, e.message ?: e.javaClass.simpleName))
                }
            )
        }
    }

    private fun installApk(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: Exception) {
            Diag.log("UPDATE", "调起安装失败：${e.message}")
            toast(getString(R.string.toast_update_install_fail, e.message ?: e.javaClass.simpleName))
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
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        } else ""

        if (text.isBlank()) {
            if (!auto) toast(getString(R.string.toast_clipboard_empty))
            return
        }
        // 自动模式下只认能处理的平台链接，避免无意义的剪贴板读取提示
        val looksLikeLink = text.contains("douyin.com") || text.contains("iesdouyin.com") ||
            text.contains("xiaohongshu.com") || text.contains("xhslink") ||
            text.contains("mp.weixin.qq.com") ||
            text.contains("weibo.com") || text.contains("weibo.cn") || text.contains("t.cn") ||
            text.contains("zhuanlan.zhihu.com")
        if (auto && !looksLikeLink) return

        b.etInput.setText(text)
        b.etInput.setSelection(text.length)
        if (!auto) toast(getString(R.string.toast_clipboard_ok))
    }

    // ---------------- 下载 ----------------

    private fun keyOf(post: MediaPost, index: Int): String = "${post.id}#$index"

    /** 有下载在跑才显示「取消下载」 */
    private fun updateDownloadingUi() {
        b.btnCancelDownload.visibility = if (savingKeys.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** 「取消下载」：取消所有在飞的 HTTP 请求 + cancel 下载协程（循环里靠 ensureActive 退出） */
    private fun cancelDownloads() {
        if (savingKeys.isEmpty()) return
        Diag.log("DL", "用户取消下载（进行中 ${savingKeys.size} 项）")
        DownloadCalls.cancelAll()
        downloadJobs.forEach { it.cancel() }
    }

    /**
     * 下载若干条（「全部保存」= 该作品所有还没在下的条目；点单个 = 只下那一条）。
     *
     * 去重：进这里就**同步**把 key 写进 [savingKeys]（主线程），第二次连点看到的 key 已存在
     * → 直接 toast「正在下载中」，不会再起一条下载。
     */
    private fun startDownload(post: MediaPost, indexes: List<Int>) {
        val items = post.items
        val todo = indexes.filter { it in items.indices && keyOf(post, it) !in savingKeys }
        if (todo.isEmpty()) {
            toast(getString(R.string.toast_download_busy))
            return
        }
        todo.forEach { savingKeys.add(keyOf(post, it)) }
        setStatus(getString(R.string.toast_saving, todo.size), busy = true)
        updateDownloadingUi()

        val job = lifecycleScope.launch {
            var ok = 0
            var cancelled = false
            try {
                for (i in todo) {
                    adapter.setItemSaving(post, i, true)
                    val r = downloader.download(items[i], post.platform, buildName(post, i))
                    adapter.setItemSaving(post, i, false)
                    if (r) {
                        adapter.setItemSaved(post, i)
                        ok++
                    } else {
                        Diag.log("DL", "第 ${i + 1} 项失败")
                    }
                    ensureActive() // 被「取消下载」cancel 了就在这里抛 CancellationException
                }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } finally {
                todo.forEach {
                    adapter.setItemSaving(post, it, false)
                    savingKeys.remove(keyOf(post, it))
                }
                updateDownloadingUi()
                if (cancelled) setStatus(getString(R.string.status_download_cancelled, ok), busy = false)
            }
            setStatus(
                if (ok == todo.size) getString(R.string.toast_saved, ok, post.platform.album)
                else getString(R.string.toast_save_fail, todo.size - ok),
                busy = false
            )
        }
        downloadJobs.add(job)
        job.invokeOnCompletion { downloadJobs.remove(job) }
    }

    private fun savePost(post: MediaPost) {
        ensureStorage { startDownload(post, post.items.indices.toList()) }
    }

    private fun saveOne(post: MediaPost, index: Int) {
        if (index !in post.items.indices) return
        ensureStorage { startDownload(post, listOf(index)) }
    }

    private fun buildName(post: MediaPost, index: Int): String {
        val who = post.author.ifBlank { post.platform.id }
            .replace(Regex("[\\\\/:*?\"<>|\\s]"), "_")
            .take(16)
        return "${who}_${post.id}_${index + 1}"
    }

    // ---------------- 复制 ----------------

    private fun copyLinks(post: MediaPost) {
        val links = post.items.joinToString("\n") { it.url }
        if (links.isBlank()) return
        setClipboard("post", links)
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
        setClipboard("links", text)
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
        setClipboard("text", text)
        toast(getString(R.string.toast_text_copied, text.length))
    }

    /** 把最近一次捕获到的原始数据复制到剪贴板，便于反馈字段结构 */
    private fun copyRawJson() {
        val raw = lastPost?.rawJson.orEmpty()
        if (raw.isBlank()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        setClipboard("raw", raw)
        toast(getString(R.string.toast_raw_copied, raw.length))
    }

    private fun setClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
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
