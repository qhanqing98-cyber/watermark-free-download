package com.pcxx.douyindl.platform.douyin

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.ParseEnv
import com.pcxx.douyindl.platform.PostParser
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * 抖音解析引擎（必须用 WebView，纯 HTTP 已被封死）。
 *
 * 抖音 web 端 detail 接口需要 `a_bogus` 签名，且签名与浏览器环境（UA/webid/verifyFp/cookie）强绑定，
 * 复制 URL 重放会返回 200 空响应体（实测）。
 *
 * 因此策略是「让抖音自己算签名，我们只旁观」：
 *   1. WebView 以 **PC UA** 加载 https://www.douyin.com/video/{awemeId}
 *   2. 页面自身的 JS 算出签名并向 /aweme/v1/web/aweme/detail/ 发起请求
 *   3. 抢在页面脚本之前注入 hook，劫持 XHR / fetch，把响应原文回传原生
 *   4. 原生侧交给 [DouyinDetail] 解析
 *
 * 关键机制（改之前先读 docs/PITFALLS.md 第 3 条）：
 *   - 注入必须走 document-start（`addDocumentStartJavaScript`），早于页面任何脚本
 *   - **不要**把「改写主文档 HTML」当主通道：合成 WebResourceResponse 会丢 Set-Cookie，
 *     页面拿不到风控 cookie 就签不出有效 a_bogus，detail 返回空体；只保留为兜底
 *   - 回传双通道：DYBridge.onData() 优先，console.log('DYHOOK::') 兜底
 */
@SuppressLint("SetJavaScriptEnabled")
class DouyinWebParser : PostParser {

    override val platform: Platform = Platform.DOUYIN

    companion object {
        /** 常规等待：页面自己发 detail 请求通常 3~10 秒内回来 */
        private const val PER_LOAD_TIMEOUT_MS = 30_000L

        /** 识别到验证页后延长到 3 分钟，给用户留出滑块操作时间 */
        private const val VERIFY_TIMEOUT_MS = 180_000L

        /** 超过这个时间还没拿到数据，就把网页露出来（可能是在等验证，也可能只是慢） */
        private const val REVEAL_AFTER_MS = 8_000L

        private val VERIFY_KEYWORDS = listOf(
            "请完成验证", "完成验证", "安全验证", "行为验证", "滑动验证", "拖动滑块",
            "人机验证", "真人操作", "请依次点击", "验证码", "验证失败", "请重试",
            "captcha", "verify", "滑块"
        )

        /** 注入脚本：劫持 XHR / fetch，捕获 detail 响应，并记录所有请求 URL 便于诊断 */
        val HOOK_JS = """
(function () {
  try {
    if (window.__DY_HOOKED__) return;
    window.__DY_HOOKED__ = true;
    window.__DY_CAPTURED__ = null;
    window.__DY_XHR_URLS__ = [];

    function log(m) { try { console.log('DYHOOK::' + m); } catch (e) {} }
    function isDetail(u) { return String(u || '').indexOf('/aweme/detail') >= 0; }
    function note(u) {
      try {
        window.__DY_XHR_URLS__.push(String(u).slice(0, 160));
        if (window.__DY_XHR_URLS__.length > 60) window.__DY_XHR_URLS__.shift();
      } catch (e) {}
    }
    function report(text) {
      try {
        if (!text) { log('EMPTY_BODY'); return; }
        if (String(text).indexOf('aweme_detail') < 0) { log('NO_FIELD len=' + String(text).length); return; }
        if (window.__DY_CAPTURED__) return;
        window.__DY_CAPTURED__ = text;
        log('CAPTURED len=' + text.length);
        try { if (window.DYBridge && window.DYBridge.onData) window.DYBridge.onData(text); } catch (e) { log('bridge_fail ' + e); }
      } catch (e) {}
    }

    try {
      var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function (m, u) { this.__dy_u = u; return XO.apply(this, arguments); };
      XMLHttpRequest.prototype.send = function () {
        var self = this;
        note(self.__dy_u);
        this.addEventListener('load', function () {
          try {
            if (!isDetail(self.__dy_u)) return;
            var t = '';
            if (self.responseType === '' || self.responseType === 'text') t = self.responseText;
            else if (self.responseType === 'json') t = JSON.stringify(self.response);
            report(t);
          } catch (e) { log('xhr_read_fail ' + e); }
        });
        this.addEventListener('error', function () { log('xhr_error status=' + self.status); });
        return XS.apply(this, arguments);
      };
    } catch (e) { log('xhr_hook_fail ' + e); }

    try {
      var OF = window.fetch;
      if (OF) {
        window.fetch = function () {
          var args = arguments, self = this;
          var u0 = (typeof args[0] === 'string') ? args[0] : (args[0] && args[0].url) || '';
          note(u0);
          return OF.apply(self, args).then(function (res) {
            try {
              if (isDetail(u0)) {
                res.clone().text().then(function (t) { report(t); }).catch(function (e) { log('fetch_read_fail ' + e); });
              }
            } catch (e) {}
            return res;
          });
        };
      }
    } catch (e) { log('fetch_hook_fail ' + e); }

    log('INSTALLED at ' + location.href);
  } catch (e) {}
})();
        """.trimIndent()

        /** 页面状态探针：失败时用来看抖音到底渲染了什么 */
        private val PROBE_JS = """
(function () {
  try {
    return JSON.stringify({
      title: document.title || '',
      href: location.href,
      hooked: !!window.__DY_HOOKED__,
      captured: window.__DY_CAPTURED__ ? window.__DY_CAPTURED__.length : 0,
      urls: (window.__DY_XHR_URLS__ || []).slice(-12),
      body: (document.body ? document.body.innerText : '').replace(/\s+/g, ' ').slice(0, 200)
    });
  } catch (e) { return 'probe_fail ' + e; }
})()
        """.trimIndent()

        private const val TAG_HOOK = "DYHOOK::"
    }

    private val main = Handler(Looper.getMainLooper())

    override suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost? {
        val container = env.container
        if (container == null) {
            Diag.log("ERROR", "抖音解析需要 WebView 宿主容器，但界面没提供")
            return null
        }
        Diag.log("STEP", "抖音 加载 /video/${link.id}")
        val byVideo = loadAndCapture("https://www.douyin.com/video/${link.id}", container, env)
        if (byVideo != null) return byVideo

        Diag.log("STEP", "video 路径未取到数据，改用 /note/${link.id} 重试")
        env.onProgress("换个入口重试中…")
        return loadAndCapture("https://www.douyin.com/note/${link.id}", container, env)
    }

    private suspend fun loadAndCapture(
        url: String,
        container: ViewGroup,
        env: ParseEnv,
    ): MediaPost? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        try {
            suspendCancellableCoroutine<MediaPost?> { cont ->
                var settled = false
                var verifyNotified = false
                var timeoutTask: Runnable? = null
                var revealTask: Runnable? = null

                fun clearTimers() {
                    timeoutTask?.let { main.removeCallbacks(it) }
                    revealTask?.let { main.removeCallbacks(it) }
                    timeoutTask = null
                    revealTask = null
                }

                fun armTimeout(ms: Long) {
                    timeoutTask?.let { main.removeCallbacks(it) }
                    if (settled) return
                    val t = Runnable {
                        if (settled) return@Runnable
                        settled = true
                        Diag.log("TIMEOUT", "未拿到 detail 数据")
                        clearTimers()
                        if (cont.isActive) cont.resume(null)
                    }
                    timeoutTask = t
                    main.postDelayed(t, ms)
                }

                fun finish(post: MediaPost?) {
                    if (settled) return
                    settled = true
                    clearTimers()
                    Diag.log("RESULT", if (post != null) "本轮解析成功" else "本轮未取到数据")
                    if (cont.isActive) cont.resume(post)
                }

                fun notifyVerify(reason: String) {
                    if (verifyNotified || settled) return
                    verifyNotified = true
                    Diag.log("VERIFY", "需要人工验证（$reason），等待时间延长至 3 分钟")
                    armTimeout(VERIFY_TIMEOUT_MS)
                    env.onNeedVerify(reason)
                }

                val docStartSupported = runCatching {
                    WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                }.getOrDefault(false)
                Diag.log("INIT", "document-start 注入支持 = $docStartSupported")

                val wv = buildWebView(
                    container = container,
                    docStartSupported = docStartSupported,
                    onCaptured = { json ->
                        if (settled) return@buildWebView
                        Diag.log("HOOK", "捕获响应 ${json.length} 字节")
                        val post = DouyinDetail.parse(json)
                        if (post != null) {
                            Diag.log(
                                "PARSE",
                                "成功 图片=${post.images.size} 视频=${post.videos.size}"
                            )
                            finish(post)
                        } else {
                            Diag.log("PARSE", "JSON 结构不符，解析返回 null")
                        }
                    },
                    onVerifyDetected = { reason -> notifyVerify(reason) },
                    isSettled = { settled },
                )
                webView = wv
                container.addView(
                    wv,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                wv.loadUrl(url)
                armTimeout(PER_LOAD_TIMEOUT_MS)

                // 兜底：迟迟拿不到数据就把网页露出来，用户能看到卡在哪、也能手动过验证
                val rv = Runnable { if (!settled) notifyVerify("超过 8 秒未取到数据") }
                revealTask = rv
                main.postDelayed(rv, REVEAL_AFTER_MS)

                cont.invokeOnCancellation {
                    settled = true
                    clearTimers()
                }
            }
        } catch (e: Exception) {
            Diag.log("ERROR", "loadAndCapture 异常: ${e.message}")
            null
        } finally {
            webView?.let { wv ->
                try {
                    wv.stopLoading()
                    container.removeView(wv)
                    wv.destroy()
                } catch (e: Exception) {
                    Diag.log("WARN", "销毁 WebView 失败: ${e.message}")
                }
            }
        }
    }

    private fun buildWebView(
        container: ViewGroup,
        docStartSupported: Boolean,
        onCaptured: (String) -> Unit,
        onVerifyDetected: (String) -> Unit,
        isSettled: () -> Boolean,
    ): WebView {
        val context = container.context
        val wv = WebView(context)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            userAgentString = Http.UA_PC
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(false)
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        wv.isVerticalScrollBarEnabled = false
        wv.isHorizontalScrollBarEnabled = false

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        var lastDelivered = false
        val deliver: (String) -> Unit = { json ->
            if (!lastDelivered) {
                lastDelivered = true
                onCaptured(json)
            }
        }

        wv.addJavascriptInterface(object {
            // ★ JSBridge 回调跑在 WebView 的 JavaBridge 线程，统一切回主线程再处理
            @JavascriptInterface
            fun onData(json: String) {
                main.post { deliver(json) }
            }

            @JavascriptInterface
            fun log(msg: String) = Unit
        }, "DYBridge")

        if (docStartSupported) {
            try {
                WebViewCompat.addDocumentStartJavaScript(wv, HOOK_JS, setOf("*"))
                Diag.log("INJECT", "document-start 注入成功")
            } catch (e: Throwable) {
                Diag.log("INJECT", "document-start 注入失败，退化为 HTML 改写: ${e.message}")
            }
        }

        wv.webViewClient = object : WebViewClient() {

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                Diag.log("PAGE", "开始加载 ${url?.take(90)}")
                if (!docStartSupported) view?.evaluateJavascript(HOOK_JS, null)
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                if (!docStartSupported) view?.evaluateJavascript(HOOK_JS, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                Diag.log("PAGE", "加载完成 ${url?.take(90)}")
                if (!docStartSupported) view?.evaluateJavascript(HOOK_JS, null)
                runCatching { CookieManager.getInstance().flush() }

                view?.evaluateJavascript(PROBE_JS) { r ->
                    Diag.log("PROBE", r?.take(500) ?: "null")
                    val text = (r ?: "").lowercase()
                    if (!isSettled() && VERIFY_KEYWORDS.any { text.contains(it.lowercase()) }) {
                        onVerifyDetected("页面出现验证文案")
                    }
                }
                main.postDelayed({
                    view?.evaluateJavascript(PROBE_JS) { r ->
                        Diag.log("PROBE+6s", r?.take(500) ?: "null")
                    }
                }, 6000)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    Diag.log("PAGE_ERR", "主文档加载失败: ${error?.description} (${error?.errorCode})")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                if (request?.isForMainFrame == true) {
                    Diag.log("PAGE_HTTP", "主文档 HTTP ${errorResponse?.statusCode}")
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null

                if (reqUrl.contains("/aweme/v1/web/aweme/detail/")) {
                    Diag.log("SNIFF", "detail 请求已发出")
                    return null
                }

                // 兜底通道：仅在无法做 document-start 注入时，才改写主文档 HTML
                if (!docStartSupported &&
                    request.isForMainFrame &&
                    (reqUrl.startsWith("https://www.douyin.com/video/") ||
                        reqUrl.startsWith("https://www.douyin.com/note/"))
                ) {
                    Diag.log("FALLBACK", "走 HTML 改写通道")
                    return try {
                        val cookie = CookieManager.getInstance().getCookie(reqUrl).orEmpty()
                        val req = Request.Builder()
                            .url(reqUrl)
                            .header("User-Agent", Http.UA_PC)
                            .header("Cookie", cookie)
                            .header(
                                "Accept",
                                "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                            )
                            .header("Accept-Language", "zh-CN,zh;q=0.9")
                            .build()
                        val html = Http.page.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return null
                            resp.body?.string()
                        } ?: return null

                        if (!html.contains("</head>") && !html.contains("<head>")) return null
                        val injected = injectHookIntoHtml(html)
                        WebResourceResponse(
                            "text/html", "utf-8",
                            ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8))
                        )
                    } catch (e: Exception) {
                        Diag.log("FALLBACK", "HTML 改写失败: ${e.message}")
                        null
                    }
                }
                return null
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                val text = msg?.message() ?: return false
                if (text.startsWith(TAG_HOOK)) {
                    val body = text.substring(TAG_HOOK.length)
                    Diag.log("JS", body)
                    // console 兜底通道：只有在 JSBridge 没成功回传时才会走到这里
                    if (body.startsWith("CAPTURED len=")) {
                        wv.evaluateJavascript("window.__DY_CAPTURED__ || ''") { r ->
                            val json = unquote(r)
                            if (json.length > 100 && json.contains("aweme_detail")) deliver(json)
                        }
                    }
                }
                return true
            }
        }

        return wv
    }

    /** evaluateJavascript 返回的是 JSON 字符串字面量，这里还原成原始文本 */
    private fun unquote(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            org.json.JSONTokener(raw).nextValue() as? String ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun injectHookIntoHtml(html: String): String {
        val script = "<script>$HOOK_JS</script>"
        val idx = html.indexOf("<head>")
        return if (idx >= 0) {
            html.substring(0, idx + 6) + script + html.substring(idx + 6)
        } else {
            val idx2 = html.indexOf("<html>")
            if (idx2 >= 0) html.substring(0, idx2 + 6) + script + html.substring(idx2 + 6)
            else script + html
        }
    }
}
