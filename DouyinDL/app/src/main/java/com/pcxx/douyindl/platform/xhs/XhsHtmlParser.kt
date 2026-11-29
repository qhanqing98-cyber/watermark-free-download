package com.pcxx.douyindl.platform.xhs

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import kotlin.coroutines.resume

/**
 * 小红书解析：**纯 HTTP 为主，WebView 只做兜底**（实测 2026-11）。
 *
 * 为什么能纯 HTTP：笔记页 HTML 里直接内嵌 `window.__INITIAL_STATE__`，
 * 里面有完整的 note（标题 / 作者 / imageList / video），不需要签名、不需要 cookie。
 *
 * 两个必须遵守的前提（改之前先读 docs/PITFALLS.md 第 16、17 条）：
 *   1. **移动端 UA**。PC UA 或无 UA 会被 302 到 /login，页面里没有笔记数据
 *   2. **保留 `xsec_token`**。它是 [ResolvedLink.pageUrl] 里带过来的，去掉会 302 到 /404/sec_…
 */
@SuppressLint("SetJavaScriptEnabled")
class XhsHtmlParser : PostParser {

    override val platform: Platform = Platform.XHS

    companion object {
        private const val WEBVIEW_TIMEOUT_MS = 30_000L
        private const val STATE_JS =
            "(function(){try{return JSON.stringify(window.__INITIAL_STATE__||null)}catch(e){return 'null'}})()"
    }

    override suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost? {
        if (link.pageUrl.isBlank()) {
            Diag.log("ERROR", "小红书：pageUrl 为空")
            return null
        }

        // ---- 1. 纯 HTTP ----
        val html = fetch(link.pageUrl)
        if (html != null && html.contains("__INITIAL_STATE__")) {
            val post = XhsNote.parseFromHtml(html, link.id)
            if (post != null && post.items.isNotEmpty()) return post
            Diag.log("PARSE", "小红书：页面有 state 但没解析出媒体（len=${html.length}）")
        } else if (html != null) {
            Diag.log("PARSE", "小红书：页面没有 state（len=${html.length}，多半是被拦到登录/404）")
        }

        // ---- 2. WebView 兜底 ----
        val container = env.container
        if (container == null) {
            Diag.log("ERROR", "小红书兜底需要 WebView 宿主容器，但界面没提供")
            return null
        }
        env.onProgress("纯 HTTP 没拿到数据，改用网页兜底…")
        val state = loadStateViaWebView(link.pageUrl, container) ?: return null
        return XhsNote.parseState(state, link.id)
    }

    private suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", Http.UA_MOBILE)     // ★ 必须移动端 UA
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Referer", Platform.XHS.referer)
                .build()
            Http.page.newCall(req).execute().use { resp ->
                Diag.log("HTTP", "GET ${resp.code} ${resp.request.url.toString().take(100)}")
                if (!resp.isSuccessful) return@withContext null
                resp.body?.string()
            }
        } catch (e: Exception) {
            Diag.log("HTTP", "小红书抓取失败: ${e.message}")
            null
        }
    }

    /** 用 WebView 打开笔记页，直接读 `window.__INITIAL_STATE__`（比注入 hook 简单，失败率也低） */
    private suspend fun loadStateViaWebView(
        url: String,
        container: ViewGroup,
    ): String? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        try {
            suspendCancellableCoroutine<String?> { cont ->
                var settled = false
                val main = Handler(Looper.getMainLooper())
                val timeoutTask = Runnable {
                    if (settled) return@Runnable
                    settled = true
                    Diag.log("TIMEOUT", "小红书网页兜底超时")
                    if (cont.isActive) cont.resume(null)
                }

                fun finish(state: String?) {
                    if (settled) return
                    settled = true
                    main.removeCallbacks(timeoutTask)
                    if (cont.isActive) cont.resume(state)
                }

                val wv = WebView(container.context)
                webView = wv
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    userAgentString = Http.UA_MOBILE      // ★ 移动端 UA
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                }
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, u: String?) {
                        Diag.log("PAGE", "小红书兜底加载完成 ${u?.take(90)}")
                        view?.evaluateJavascript(STATE_JS) { raw ->
                            val state = unquote(raw)
                            if (state.isBlank() || state == "null") {
                                Diag.log("PAGE", "小红书兜底：页面里没有 __INITIAL_STATE__")
                                finish(null)
                            } else {
                                Diag.log("PAGE", "小红书兜底：拿到 state ${state.length} 字符")
                                finish(state)
                            }
                        }
                    }
                }
                container.addView(
                    wv,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                wv.loadUrl(url)
                main.postDelayed(timeoutTask, WEBVIEW_TIMEOUT_MS)

                cont.invokeOnCancellation {
                    settled = true
                    main.removeCallbacks(timeoutTask)
                }
            }
        } catch (e: Exception) {
            Diag.log("ERROR", "小红书网页兜底异常: ${e.message}")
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

    /** evaluateJavascript 返回的是 JSON 字符串字面量，这里还原成原始文本 */
    private fun unquote(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            org.json.JSONTokener(raw).nextValue() as? String ?: ""
        } catch (e: Exception) {
            ""
        }
    }
}
