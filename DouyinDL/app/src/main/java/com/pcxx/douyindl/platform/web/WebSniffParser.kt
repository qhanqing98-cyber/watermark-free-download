package com.pcxx.douyindl.platform.web

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.ParseEnv
import com.pcxx.douyindl.platform.PostParser
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * 通用「网页视频」嗅探：**任意网页链接** → 隐藏 WebView 打开 → 拦页面请求里的视频地址。
 *
 * 抓两种：
 *   - HLS 播放列表（`.m3u8`，`hls=true`，下载时由 [com.pcxx.douyindl.download.HlsDownloader] 拼成 .ts）
 *   - 直接视频文件（`.mp4` / `.m4v` / `.mov` / `.webm` / `.flv` / `.mkv`）
 *
 * 怎么抓：
 *   1. `shouldInterceptRequest` —— 页面发出的每个请求都过这里（含 `<video>` / XHR / fetch 拉的分片、
 *      播放列表），这是主通道
 *   2. `onPageFinished` 后 `evaluateJavascript` 问一遍：`<video>` / `<source>` 的 src + `performance` 资源列表，
 *      兜住某些不走网络栈的地址（`blob:` 会被 [WebSniff.kindOf] 丢掉）
 *
 * 已知抓不到：`blob:`（MSE 拼接）、加密且没有密钥地址的流、DRM、自定义协议。
 * 页面加载完后等 [SETTLE_AFTER_FINISH_MS] 就收网（通常播放器 1–3 秒内就发请求了），总超时 [HARD_TIMEOUT_MS]。
 */
@SuppressLint("SetJavaScriptEnabled")
class WebSniffParser : PostParser {

    override val platform: Platform = Platform.WEB

    companion object {
        private const val HARD_TIMEOUT_MS = 25_000L
        private const val SETTLE_AFTER_FINISH_MS = 6_000L
        private const val MAX_ITEMS = 12

        /** 页面加载完再问一次：video 标签的地址 + 已加载的资源清单 */
        private val PROBE_JS = """
            (function(){
              try {
                var out = [];
                var v = document.querySelectorAll('video, source');
                for (var i = 0; i < v.length; i++) {
                  var s = v[i].currentSrc || v[i].src || '';
                  if (s) out.push(s);
                }
                try {
                  var es = performance.getEntriesByType('resource') || [];
                  for (var j = 0; j < es.length; j++) if (es[j].name) out.push(es[j].name);
                } catch (e) {}
                return JSON.stringify({title: document.title || '', urls: out});
              } catch (e) { return JSON.stringify({title: '', urls: []}); }
            })()
        """.trimIndent()
    }

    private val main = Handler(Looper.getMainLooper())

    override suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost? {
        if (link.pageUrl.isBlank()) {
            Diag.log("ERROR", "网页嗅探：pageUrl 为空")
            return null
        }
        val container = env.container
        if (container == null) {
            Diag.log("ERROR", "网页嗅探需要 WebView 宿主容器，但界面没提供")
            return null
        }
        Diag.log("STEP", "网页嗅探 加载 ${link.pageUrl.take(100)}")
        return withContext(Dispatchers.Main) { sniff(link, container) }
    }

    private suspend fun sniff(link: ResolvedLink, container: ViewGroup): MediaPost? {
        var webView: WebView? = null
        return try {
            suspendCancellableCoroutine<MediaPost?> { cont ->
                // url -> 该请求自己的 Referer（没有就用页面地址）
                val seen = ConcurrentHashMap<String, String>()
                var settled = false
                var windowTask: Runnable? = null
                var timeoutTask: Runnable? = null
                var pageTitle = ""

                fun clearTimers() {
                    windowTask?.let { main.removeCallbacks(it) }
                    timeoutTask?.let { main.removeCallbacks(it) }
                    windowTask = null
                    timeoutTask = null
                }

                fun finish() {
                    if (settled) return
                    settled = true
                    clearTimers()
                    val post = buildPost(link, seen, pageTitle)
                    if (cont.isActive) cont.resume(post)
                }

                fun armWindow() {
                    if (settled) return
                    windowTask?.let { main.removeCallbacks(it) }
                    val t = Runnable { finish() }
                    windowTask = t
                    main.postDelayed(t, SETTLE_AFTER_FINISH_MS)
                }

                fun collectProbe(raw: String?) {
                    if (raw.isNullOrBlank() || raw == "null") return
                    try {
                        val s = JSONTokener(raw).nextValue() as? String ?: return
                        val o = JSONObject(s)
                        val t = o.optString("title")
                        if (t.isNotBlank() && pageTitle.isBlank()) pageTitle = t
                        val arr = o.optJSONArray("urls") ?: return
                        for (i in 0 until arr.length()) {
                            val u = arr.optString(i)
                            if (WebSniff.kindOf(u) != null) seen.putIfAbsent(u, link.pageUrl)
                        }
                    } catch (e: Exception) {
                        Diag.log("SNIFF", "页面探针结果解析失败: ${e.message}")
                    }
                }

                val wv = WebView(container.context)
                webView = wv
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    userAgentString = Http.UA_MOBILE
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    mediaPlaybackRequiresUserGesture = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportZoom(false)
                    loadWithOverviewMode = true
                    useWideViewPort = true
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

                wv.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        // ★ 主通道：页面发出的请求都在这里过一遍（后台线程回调）
                        val u = request?.url?.toString().orEmpty()
                        val kind = WebSniff.kindOf(u)
                        if (kind != null) {
                            val ref = request?.requestHeaders?.get("Referer")?.takeIf { it.isNotBlank() }
                                ?: link.pageUrl
                            if (seen.putIfAbsent(u, ref) == null) {
                                Diag.log("SNIFF", "发现 $kind ${u.take(110)}")
                            }
                        }
                        return null // 不拦截，让页面自己加载
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        Diag.log("PAGE", "网页嗅探加载完成 ${url?.take(90)}")
                        view?.evaluateJavascript(PROBE_JS) { raw -> collectProbe(raw) }
                        armWindow()
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val u = request?.url?.toString().orEmpty()
                        return !(u.startsWith("http://") || u.startsWith("https://"))
                    }
                }

                container.addView(
                    wv,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                wv.loadUrl(link.pageUrl)

                val tt = Runnable {
                    if (!settled) {
                        Diag.log("TIMEOUT", "网页嗅探总超时（${HARD_TIMEOUT_MS / 1000} 秒），有多少算多少")
                        finish()
                    }
                }
                timeoutTask = tt
                main.postDelayed(tt, HARD_TIMEOUT_MS)

                cont.invokeOnCancellation {
                    settled = true
                    clearTimers()
                }
            }
        } catch (e: Exception) {
            Diag.log("ERROR", "网页嗅探异常: ${e.message}")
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

    private fun buildPost(
        link: ResolvedLink,
        seen: Map<String, String>,
        pageTitle: String,
    ): MediaPost? {
        val hls = seen.keys.filter { WebSniff.kindOf(it) == "hls" }
        val files = seen.keys.filter { WebSniff.kindOf(it) == "file" }
        val ordered = (hls + files).distinct().take(MAX_ITEMS)
        if (ordered.isEmpty()) {
            Diag.log("RESULT", "网页嗅探：没拦到视频地址（页面可能走 blob / 加密流 / 还没开始播）")
            return null
        }
        val items = ordered.map { u ->
            val kind = WebSniff.kindOf(u) ?: "file"
            MediaItem(
                kind = MediaKind.VIDEO,
                url = u,
                ext = if (kind == "hls") "ts" else WebSniff.extOf(u),
                referer = seen[u] ?: link.pageUrl,
                hls = kind == "hls",
            )
        }
        val host = runCatching { Uri.parse(link.pageUrl).host.orEmpty() }.getOrDefault("")
        val title = pageTitle.ifBlank { host.ifBlank { "网页视频" } }

        val raw = JSONObject().apply {
            put("pageUrl", link.pageUrl)
            put("title", pageTitle)
            val arr = JSONArray()
            ordered.forEach { arr.put(it) }
            put("urls", arr)
        }
        Diag.log("RESULT", "网页嗅探：${ordered.size} 个视频地址（hls ${hls.size} / 文件 ${files.size}）")
        return MediaPost(
            platform = Platform.WEB,
            id = link.id,
            title = title,
            author = host,
            items = items,
            rawJson = raw.toString(),
        )
    }
}
