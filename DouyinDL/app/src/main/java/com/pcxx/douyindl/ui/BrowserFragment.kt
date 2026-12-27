package com.pcxx.douyindl.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.DialogInterface
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.core.WebViewUtil
import com.pcxx.douyindl.databinding.DialogAddSiteBinding
import com.pcxx.douyindl.databinding.FragmentBrowserBinding
import com.pcxx.douyindl.download.DownloadNaming
import com.pcxx.douyindl.download.DownloadQueue
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.platform.web.SniffEntry
import com.pcxx.douyindl.platform.web.WebSniff
import com.pcxx.douyindl.platform.web.WebSniffer

/**
 * 「浏览」页签：App 内网页浏览 + 视频嗅探。
 *
 * 首页是常用网站 / 自定义网站网格；打开网页后底部实时显示已嗅探数量：
 *   - 「一键下载」：把当前捕获到的全部视频地址交给 [DownloadQueue] 保存到相册
 *   - 点「已嗅探 N 个」：弹出列表（显示视频标题）勾选部分条目再下载
 *
 * 嗅探采集与隐藏解析器共用 [WebSniffer]（`shouldInterceptRequest` 主通道 + 页面探针兜底）。
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserFragment : Fragment() {

    companion object {
        /** 从输入文本里提取首个 http(s) 链接作为起始页；没有就返回空 */
        fun startUrlFrom(text: String?): String =
            text?.let { Urls.extract(it).firstOrNull() }.orEmpty()

        /** 页面加载后定时探一次标题（用户滑动 / 切集时视频标题会变） */
        private const val TITLE_POLL_MS = 2000L
    }

    private var _b: FragmentBrowserBinding? = null
    private val b get() = _b!!

    private lateinit var permissions: DownloadPermissions
    private lateinit var siteAdapter: SiteAdapter
    private val sniffer = WebSniffer()
    private var pendingUrl: String? = null
    private val main = Handler(Looper.getMainLooper())

    private val titlePoll = object : Runnable {
        override fun run() {
            val binding = _b ?: return
            if (isHidden || binding.homePanel.visibility == View.VISIBLE ||
                binding.webView.visibility != View.VISIBLE
            ) return
            if (!binding.webView.url.orEmpty().startsWith("http")) return
            binding.webView.evaluateJavascript(WebSniffer.PROBE_JS) { raw ->
                val before = sniffer.count()
                sniffer.onProbe(raw)
                if (sniffer.count() != before && _b != null) refreshSniffUi()
            }
            main.postDelayed(this, TITLE_POLL_MS)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _b = FragmentBrowserBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        permissions = DownloadPermissions(requireActivity() as AppCompatActivity) {
            toast(getString(R.string.toast_permission))
        }
        setupSiteGrid()
        setupWebView()
        setupToolbar()
        setupSniffBar()
        showHome()
        refreshSniffUi()
        pendingUrl?.let { url ->
            pendingUrl = null
            loadUrl(url)
        }
    }

    override fun onDestroyView() {
        stopTitlePoll()
        _b?.let { WebViewUtil.destroy(it.root, it.webView) }
        _b = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        if (_b != null && !isHidden) {
            b.webView.onResume()
            if (b.webView.visibility == View.VISIBLE) startTitlePoll()
        }
    }

    override fun onPause() {
        stopTitlePoll()
        if (_b != null && !isHidden) b.webView.onPause()
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        val binding = _b ?: return
        if (hidden) {
            stopTitlePoll()
            binding.webView.onPause()
            hideKeyboard()
        } else {
            binding.webView.onResume()
            if (binding.webView.visibility == View.VISIBLE) startTitlePoll()
        }
    }

    private fun startTitlePoll() {
        main.removeCallbacks(titlePoll)
        main.postDelayed(titlePoll, TITLE_POLL_MS)
    }

    private fun stopTitlePoll() {
        main.removeCallbacks(titlePoll)
    }

    /** 供主界面「浏览网页」快捷入口调用：切到本页并打开指定链接 */
    fun openUrl(url: String) {
        if (_b == null) {
            pendingUrl = url
        } else {
            loadUrl(url)
        }
    }

    /** 系统返回键：页面内先回退网页历史，再回首页；已在首页返回 false 交给主界面处理 */
    fun handleBack(): Boolean {
        val binding = _b ?: return false
        return when {
            binding.homePanel.visibility == View.VISIBLE -> false
            binding.webView.canGoBack() -> {
                binding.webView.goBack()
                true
            }
            else -> {
                showHome()
                true
            }
        }
    }

    // ---------------- 首页：常用网站 / 自定义网站 ----------------

    private fun setupSiteGrid() {
        siteAdapter = SiteAdapter(
            onClick = { site -> loadUrl(site.url) },
            onLongClick = { site -> onSiteLongClick(site) },
        )
        b.rvSites.layoutManager = GridLayoutManager(requireContext(), 4)
        b.rvSites.adapter = siteAdapter
        b.btnAddSite.setOnClickListener { showAddSiteDialog() }
    }

    private fun showHome() {
        val binding = _b ?: return
        stopTitlePoll()
        binding.homePanel.visibility = View.VISIBLE
        binding.webView.visibility = View.GONE
        binding.etAddress.setText("")
        binding.etAddress.clearFocus()
        hideKeyboard()
        siteAdapter.submit(BrowserSites.all(requireContext()))
    }

    private fun showAddSiteDialog() {
        val db = DialogAddSiteBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.browser_site_add_title)
            .setView(db.root)
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.browser_site_save, null)
            .show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val name = db.etSiteName.text?.toString().orEmpty().trim()
            val rawUrl = db.etSiteUrl.text?.toString().orEmpty().trim()
            if (name.isBlank()) {
                toast(getString(R.string.browser_site_name_empty))
                return@setOnClickListener
            }
            val url = normalizeUrl(rawUrl)
            if (url == null) {
                toast(getString(R.string.browser_site_url_invalid))
                return@setOnClickListener
            }
            BrowserSites.add(requireContext(), name, url)
            siteAdapter.submit(BrowserSites.all(requireContext()))
            toast(getString(R.string.browser_site_added))
            dialog.dismiss()
        }
    }

    private fun onSiteLongClick(site: BrowserSite) {
        if (site.builtin) {
            toast(getString(R.string.browser_site_builtin_tip))
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.browser_site_delete_title)
            .setMessage(getString(R.string.browser_site_delete_confirm, site.name))
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.browser_site_delete) { _, _ ->
                BrowserSites.remove(requireContext(), site.id)
                siteAdapter.submit(BrowserSites.all(requireContext()))
                toast(getString(R.string.browser_site_deleted))
            }
            .show()
    }

    // ---------------- WebView ----------------

    private fun setupWebView() {
        val wv = b.webView
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = Http.UA_MOBILE
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                val binding = _b ?: return
                binding.progress.progress = newProgress
                binding.progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val binding = _b ?: return
                if (url != null) {
                    sniffer.onPageStarted(url)
                    if (!binding.etAddress.hasFocus()) binding.etAddress.setText(url)
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                // 主通道：页面发出的每个请求过一遍（后台线程回调）
                val u = request?.url?.toString().orEmpty()
                val ref = request?.requestHeaders?.get("Referer")
                val before = sniffer.count()
                sniffer.onRequest(u, ref)
                if (sniffer.count() != before) {
                    activity?.runOnUiThread { if (_b != null) refreshSniffUi() }
                }
                return null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val binding = _b ?: return
                if (url != null && !binding.etAddress.hasFocus()) binding.etAddress.setText(url)
                // 兜底通道：再问一遍 <video>/<source> 与 performance 资源
                view?.evaluateJavascript(WebSniffer.PROBE_JS) { raw ->
                    val before = sniffer.count()
                    sniffer.onProbe(raw)
                    if (sniffer.count() != before && _b != null) refreshSniffUi()
                }
                startTitlePoll()
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString().orEmpty()
                return !(u.startsWith("http://") || u.startsWith("https://"))
            }
        }
    }

    private fun setupToolbar() {
        b.btnHome.setOnClickListener { showHome() }
        b.btnBack.setOnClickListener { if (b.webView.canGoBack()) b.webView.goBack() }
        b.btnForward.setOnClickListener { if (b.webView.canGoForward()) b.webView.goForward() }
        b.btnRefresh.setOnClickListener { b.webView.reload() }
        b.btnGo.setOnClickListener { openAddress() }
        b.etAddress.setOnEditorActionListener { _, _, _ ->
            openAddress()
            true
        }
    }

    private fun openAddress() {
        val binding = _b ?: return
        val raw = binding.etAddress.text?.toString().orEmpty().trim()
        if (raw.isBlank()) return
        val url = normalizeUrl(raw)
        if (url == null) {
            toast(getString(R.string.browser_toast_invalid_url))
            return
        }
        hideKeyboard()
        binding.etAddress.clearFocus()
        loadUrl(url)
    }

    /** 把用户输入整理成可加载的 URL：缺协议补 https://；无效返回 null */
    private fun normalizeUrl(raw: String): String? {
        val extracted = Urls.extract(raw).firstOrNull() ?: raw
        val withScheme = BrowserSites.normalizeUrl(extracted)
        return runCatching {
            val uri = Uri.parse(withScheme)
            if (uri.host.isNullOrBlank()) null else withScheme
        }.getOrNull()
    }

    private fun loadUrl(url: String) {
        val binding = _b ?: return
        val clean = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        binding.homePanel.visibility = View.GONE
        binding.webView.visibility = View.VISIBLE
        Diag.log("PAGE", "浏览器打开 ${clean.take(100)}")
        binding.webView.loadUrl(clean)
    }

    // ---------------- 嗅探栏 ----------------

    private fun setupSniffBar() {
        b.btnSniffList.setOnClickListener { showSniffList() }
        b.btnSniffClear.setOnClickListener {
            sniffer.clear()
            refreshSniffUi()
        }
        b.btnSniffDownload.setOnClickListener { downloadAll() }
    }

    private fun refreshSniffUi() {
        val binding = _b ?: return
        val n = sniffer.count()
        binding.btnSniffList.text = if (n > 0) {
            getString(R.string.browser_sniff_count, n)
        } else {
            getString(R.string.browser_sniff_none)
        }
        binding.btnSniffDownload.isEnabled = n > 0
        binding.btnSniffClear.isEnabled = n > 0
    }

    private fun currentPageUrl(): String {
        val u = _b?.webView?.url.orEmpty()
        return if (u.startsWith("http://") || u.startsWith("https://")) u else ""
    }

    private fun downloadAll() {
        val snapshot = sniffer.entries()
        if (snapshot.isEmpty()) {
            toast(getString(R.string.browser_toast_nothing_sniffed))
            return
        }
        val post = buildPost(snapshot) ?: return
        enqueue(post, post.items.indices.toList())
    }

    /** 点「已嗅探 N 个」：列表显示标题 + 类型，勾选要下的条目（默认全选） */
    private fun showSniffList() {
        val snapshot = sniffer.entries()
        if (snapshot.isEmpty()) {
            toast(getString(R.string.browser_toast_nothing_sniffed))
            return
        }
        val labels = snapshot.mapIndexed { i, entry ->
            val kind = WebSniff.kindOf(entry.url)
            val tag = if (kind == "hls") "HLS" else WebSniff.extOf(entry.url).uppercase()
            getString(R.string.browser_sniff_item, i + 1, entry.title.take(60), tag)
        }.toTypedArray()
        val checked = BooleanArray(snapshot.size) { true }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.browser_sniff_dialog_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.browser_sniff_download_selected) { _, _ ->
                val indexes = checked.indices.filter { checked[it] }
                if (indexes.isEmpty()) {
                    toast(getString(R.string.browser_toast_no_selection))
                } else {
                    val post = buildPost(snapshot) ?: return@setPositiveButton
                    enqueue(post, indexes)
                }
            }
            .show()
    }

    private fun buildPost(snapshot: List<SniffEntry>): MediaPost? =
        sniffer.buildPost(
            id = WebSniff.idOf(currentPageUrl()),
            fallbackTitle = getString(R.string.browser_default_title),
            snapshot = snapshot,
        )

    private fun enqueue(post: MediaPost, indexes: List<Int>) {
        val ctx = context ?: return
        permissions.ensureStorage {
            val n = DownloadQueue.enqueue(ctx, post, indexes, DownloadNaming::baseName)
            if (n == 0) {
                toast(getString(R.string.toast_download_busy))
            } else {
                permissions.ensureNotification()
                toast(getString(R.string.browser_toast_queued, n))
            }
        }
    }

    private fun hideKeyboard() {
        val ctx = context ?: return
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(_b?.etAddress?.windowToken, 0)
    }

    private fun toast(msg: String) {
        context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() }
    }
}
