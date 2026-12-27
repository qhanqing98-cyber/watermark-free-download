package com.pcxx.douyindl.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.DialogInterface
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.core.WebViewUtil
import com.pcxx.douyindl.databinding.ActivityBrowserBinding
import com.pcxx.douyindl.databinding.DialogAddSiteBinding
import com.pcxx.douyindl.download.DownloadNaming
import com.pcxx.douyindl.download.DownloadQueue
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.platform.web.WebSniff
import com.pcxx.douyindl.platform.web.WebSniffer

/**
 * App 内网页浏览 + 视频嗅探模式。
 *
 * 顶部地址栏 / 后退前进 / 刷新，中间是可见 WebView；底部显示已嗅探数量：
 *   - 「一键下载」：把当前捕获到的全部视频地址交给 [DownloadQueue] 保存到相册
 *   - 点「已嗅探 N 个」：弹出列表勾选部分条目再下载
 *
 * 嗅探采集与隐藏解析器共用 [WebSniffer]（`shouldInterceptRequest` 主通道 + 页面探针兜底）。
 * 不覆盖 [DownloadQueue.listener]：下载进度继续由主界面 / 通知栏展示。
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "url"

        /** 从输入文本里提取首个 http(s) 链接作为起始页；没有就返回空 */
        fun startUrlFrom(text: String?): String =
            text?.let { Urls.extract(it).firstOrNull() }.orEmpty()
    }

    private lateinit var b: ActivityBrowserBinding
    private lateinit var permissions: DownloadPermissions
    private lateinit var siteAdapter: SiteAdapter
    private val sniffer = WebSniffer()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityBrowserBinding.inflate(layoutInflater)
        setContentView(b.root)

        permissions = DownloadPermissions(this) { toast(getString(R.string.toast_permission)) }

        setupSiteGrid()
        setupWebView()
        setupToolbar()
        setupSniffBar()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    b.homePanel.visibility == View.VISIBLE -> finish()
                    b.webView.canGoBack() -> b.webView.goBack()
                    else -> showHome()
                }
            }
        })

        val startUrl = intent.getStringExtra(EXTRA_URL).orEmpty().trim()
        if (startUrl.isNotBlank()) loadUrl(startUrl) else showHome()
        refreshSniffUi()
    }

    // ---------------- 首页：常用网站 / 自定义网站 ----------------

    private fun setupSiteGrid() {
        siteAdapter = SiteAdapter(
            onClick = { site -> loadUrl(site.url) },
            onLongClick = { site -> onSiteLongClick(site) },
        )
        b.rvSites.layoutManager = GridLayoutManager(this, 4)
        b.rvSites.adapter = siteAdapter
        b.btnAddSite.setOnClickListener { showAddSiteDialog() }
    }

    private fun showHome() {
        b.homePanel.visibility = View.VISIBLE
        b.webView.visibility = View.GONE
        b.etAddress.setText("")
        b.etAddress.clearFocus()
        hideKeyboard()
        siteAdapter.submit(BrowserSites.all(this))
    }

    private fun showAddSiteDialog() {
        val db = DialogAddSiteBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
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
            BrowserSites.add(this, name, url)
            siteAdapter.submit(BrowserSites.all(this))
            toast(getString(R.string.browser_site_added))
            dialog.dismiss()
        }
    }

    private fun onSiteLongClick(site: BrowserSite) {
        if (site.builtin) {
            toast(getString(R.string.browser_site_builtin_tip))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.browser_site_delete_title)
            .setMessage(getString(R.string.browser_site_delete_confirm, site.name))
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.browser_site_delete) { _, _ ->
                BrowserSites.remove(this, site.id)
                siteAdapter.submit(BrowserSites.all(this))
                toast(getString(R.string.browser_site_deleted))
            }
            .show()
    }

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
                b.progress.progress = newProgress
                b.progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (url != null) {
                    sniffer.onPageStarted(url)
                    if (!b.etAddress.hasFocus()) b.etAddress.setText(url)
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
                if (sniffer.count() != before) runOnUiThread { refreshSniffUi() }
                return null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url != null && !b.etAddress.hasFocus()) b.etAddress.setText(url)
                // 兜底通道：再问一遍 <video>/<source> 与 performance 资源
                view?.evaluateJavascript(WebSniffer.PROBE_JS) { raw ->
                    val before = sniffer.count()
                    sniffer.onProbe(raw)
                    if (sniffer.count() != before) refreshSniffUi()
                }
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
        val raw = b.etAddress.text?.toString().orEmpty().trim()
        if (raw.isBlank()) return
        val url = normalizeUrl(raw)
        if (url == null) {
            toast(getString(R.string.browser_toast_invalid_url))
            return
        }
        hideKeyboard()
        b.etAddress.clearFocus()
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
        val clean = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        b.homePanel.visibility = View.GONE
        b.webView.visibility = View.VISIBLE
        Diag.log("PAGE", "浏览器打开 ${clean.take(100)}")
        b.webView.loadUrl(clean)
    }

    private fun setupSniffBar() {
        b.btnSniffList.setOnClickListener { showSniffList() }
        b.btnSniffClear.setOnClickListener {
            sniffer.clear()
            refreshSniffUi()
        }
        b.btnSniffDownload.setOnClickListener { downloadAll() }
    }

    private fun refreshSniffUi() {
        val n = sniffer.count()
        b.btnSniffList.text = if (n > 0) {
            getString(R.string.browser_sniff_count, n)
        } else {
            getString(R.string.browser_sniff_none)
        }
        b.btnSniffDownload.isEnabled = n > 0
        b.btnSniffClear.isEnabled = n > 0
    }

    private fun currentPageUrl(): String {
        val u = b.webView.url.orEmpty()
        return if (u.startsWith("http://") || u.startsWith("https://")) u else ""
    }

    /** 一键下载：把当前捕获到的全部视频地址加入全局下载队列 */
    private fun downloadAll() {
        val snapshot = sniffer.entries()
        if (snapshot.isEmpty()) {
            toast(getString(R.string.browser_toast_nothing_sniffed))
            return
        }
        val post = buildPost(snapshot) ?: return
        enqueue(post, post.items.indices.toList())
    }

    /** 点「已嗅探 N 个」：列表勾选要下的条目（默认全选） */
    private fun showSniffList() {
        val snapshot = sniffer.entries()
        if (snapshot.isEmpty()) {
            toast(getString(R.string.browser_toast_nothing_sniffed))
            return
        }
        val labels = snapshot.mapIndexed { i, (url, _) ->
            val kind = WebSniff.kindOf(url)
            val tag = if (kind == "hls") "HLS" else WebSniff.extOf(url).uppercase()
            getString(R.string.browser_sniff_item, i + 1, tag, url.take(90))
        }.toTypedArray()
        val checked = BooleanArray(snapshot.size) { true }
        MaterialAlertDialogBuilder(this)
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

    private fun buildPost(snapshot: List<Pair<String, String>>): MediaPost? =
        sniffer.buildPost(
            id = WebSniff.idOf(currentPageUrl()),
            fallbackTitle = getString(R.string.browser_default_title),
            snapshot = snapshot,
        )

    private fun enqueue(post: MediaPost, indexes: List<Int>) {
        permissions.ensureStorage {
            val n = DownloadQueue.enqueue(this, post, indexes, DownloadNaming::baseName)
            if (n == 0) {
                toast(getString(R.string.toast_download_busy))
            } else {
                permissions.ensureNotification()
                toast(getString(R.string.browser_toast_queued, n))
            }
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(b.etAddress.windowToken, 0)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        b.webView.onResume()
    }

    override fun onPause() {
        b.webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        WebViewUtil.destroy(b.root, b.webView)
        super.onDestroy()
    }
}
