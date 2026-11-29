package com.pcxx.douyindl

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.recyclerview.widget.GridLayoutManager
import coil.load
import com.pcxx.douyindl.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var parser: WebViewParser
    private lateinit var downloader: Downloader
    private lateinit var adapter: ImageAdapter

    private var current: AwemeInfo? = null
    private var pendingAction: (() -> Unit)? = null

    /** 诊断面板最多显示的行数 */
    private val debugTailLines = 16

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

        parser = WebViewParser(this, b.webHost) {
            // 抖音弹人类检测时：把网页露出来，让用户能手动完成验证；等待时间也自动延长
            runOnUiThread {
                b.webHost.visibility = View.VISIBLE
                b.tvVerifyTip.visibility = View.VISIBLE
                setStatus(getString(R.string.status_need_verify), busy = true)
            }
        }
        downloader = Downloader(this)
        adapter = ImageAdapter { pos -> saveOne(pos) }

        b.rvImages.layoutManager = GridLayoutManager(this, 3)
        b.rvImages.adapter = adapter
        b.rvImages.isNestedScrollingEnabled = false

        b.btnPaste.setOnClickListener { readClipboard(auto = false) }
        b.btnParse.setOnClickListener { startParse() }
        b.btnSaveAll.setOnClickListener { saveAll() }
        b.btnCopyLinks.setOnClickListener { copyLinks() }
        b.btnClearLog.setOnClickListener { Diag.clear(); renderDebug() }
        b.btnCopyRaw.setOnClickListener { copyRawJson() }
        b.cbDebug.setOnCheckedChangeListener { _, checked -> applyDebugMode(checked) }

        // 诊断日志实时推给界面
        Diag.sink = { runOnUiThread { renderDebug() } }
        applyDebugMode(b.cbDebug.isChecked)

        // 冷启动时：优先用外部传入的分享内容，其次读剪贴板
        if (!handleIntent(intent)) readClipboard(auto = true)
    }

    private fun applyDebugMode(on: Boolean) {
        b.tvDebug.visibility = if (on) View.VISIBLE else View.GONE
        // 关掉诊断后立刻收起网页视图，避免占屏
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

    /** 处理从抖音「分享」或点击链接进来的内容 */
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
        // 自动模式下只认抖音链接，避免无意义的剪贴板读取提示
        if (auto && !text.contains("douyin.com")) return

        b.etInput.setText(text)
        b.etInput.setSelection(text.length)
        if (!auto) toast(getString(R.string.toast_clipboard_ok))
    }

    private fun startParse() {
        val text = b.etInput.text?.toString().orEmpty().trim()
        if (text.isBlank()) {
            toast(getString(R.string.toast_no_link))
            return
        }
        b.btnParse.isEnabled = false
        b.resultCard.visibility = View.GONE
        b.tvVerifyTip.visibility = View.GONE
        current = null
        Diag.clear()
        renderDebug()
        Diag.log("USER", "输入长度 ${text.length}")

        lifecycleScope.launch {
            setStatus(getString(R.string.status_resolving_link), busy = true)

            val id = withContext(Dispatchers.IO) { LinkParser.resolveAwemeId(text) }
            if (id.isNullOrBlank()) {
                Diag.log("LINK", "未能从文本中提取 aweme_id")
                b.btnParse.isEnabled = true
                setStatus(getString(R.string.toast_no_link), busy = false)
                return@launch
            }
            Diag.log("LINK", "aweme_id = $id")

            setStatus(getString(R.string.status_loading_page), busy = true)
            if (b.cbDebug.isChecked) b.webHost.visibility = View.VISIBLE

            val info = parser.parse(id)

            b.webHost.visibility = View.GONE
            b.tvVerifyTip.visibility = View.GONE
            b.btnParse.isEnabled = true
            if (info == null) {
                Diag.log("RESULT", "解析失败")
                setStatus(getString(R.string.toast_parse_fail), busy = false)
            } else {
                Diag.log("RESULT", "解析成功")
                render(info)
            }
        }
    }

    private fun render(info: AwemeInfo) {
        current = info
        b.resultCard.visibility = View.VISIBLE
        b.tvAuthor.text = info.author.ifBlank { "抖音用户" }
        b.tvDesc.text = info.desc.ifBlank { "（无标题）" }

        if (info.isImage) {
            b.tvMeta.text = getString(R.string.label_image_count, info.images.size)
            b.ivVideoCover.visibility = View.GONE
            b.rvImages.visibility = View.VISIBLE
            adapter.submit(info.images)
            b.btnSaveAll.text = getString(R.string.btn_save_all)
        } else {
            b.tvMeta.text = getString(R.string.label_video)
            b.rvImages.visibility = View.GONE
            b.ivVideoCover.visibility = View.VISIBLE
            b.ivVideoCover.load(info.cover)
            adapter.submit(emptyList())
            b.btnSaveAll.text = getString(R.string.btn_download_video)
        }
        b.ivAvatar.load(info.authorAvatar)
        setStatus(getString(R.string.toast_parse_ok), busy = false)
    }

    private fun setStatus(text: String, busy: Boolean) {
        b.tvStatus.text = text
        b.progress.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun saveAll() {
        val info = current ?: return
        ensureStorage { lifecycleScope.launch { doSaveAll(info) } }
    }

    private fun saveOne(index: Int) {
        val info = current ?: return
        if (!info.isImage || index !in info.images.indices) return
        ensureStorage {
            lifecycleScope.launch {
                adapter.setSaving(index, true)
                val ok = downloader.download(info.images[index], buildName(info, index), false)
                adapter.setSaving(index, false)
                if (ok) adapter.setSaved(index)
                setStatus(
                    if (ok) getString(R.string.toast_saved, 1, Downloader.ALBUM)
                    else getString(R.string.toast_save_fail, 1),
                    busy = false
                )
            }
        }
    }

    private suspend fun doSaveAll(info: AwemeInfo) {
        val total = if (info.isImage) info.images.size else 1
        setStatus(getString(R.string.toast_saving, total), busy = true)

        var ok = 0
        if (info.isImage) {
            info.images.forEachIndexed { i, u ->
                adapter.setSaving(i, true)
                val r = downloader.download(u, buildName(info, i), false)
                adapter.setSaving(i, false)
                if (r) {
                    adapter.setSaved(i); ok++
                } else {
                    Diag.log("DL", "第 ${i + 1} 张失败")
                }
            }
        } else {
            if (downloader.download(info.videoUrl, buildName(info, 0), true)) ok++
            else Diag.log("DL", "视频下载失败")
        }

        setStatus(
            if (ok == total) getString(R.string.toast_saved, ok, Downloader.ALBUM)
            else getString(R.string.toast_save_fail, total - ok),
            busy = false
        )
    }

    private fun buildName(info: AwemeInfo, index: Int): String {
        val who = info.author.ifBlank { "douyin" }
            .replace(Regex("[\\\\/:*?\"<>|\\s]"), "_")
            .take(16)
        return "${who}_${info.awemeId}_${index + 1}"
    }

    private fun copyLinks() {
        val info = current ?: return
        val links = if (info.isImage) info.images.joinToString("\n") else info.videoUrl
        if (links.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("douyin", links))
        toast(getString(R.string.toast_copied))
    }

    /** 把捕获到的原始 detail JSON 复制到剪贴板，便于反馈字段结构排查水印等问题 */
    private fun copyRawJson() {
        val raw = parser.lastRawJson
        if (raw.isBlank()) {
            toast(getString(R.string.toast_no_raw))
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("douyin_raw", raw))
        toast(getString(R.string.toast_raw_copied, raw.length))
    }

    private fun ensureStorage(action: () -> Unit) {        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
