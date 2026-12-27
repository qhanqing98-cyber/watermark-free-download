package com.pcxx.douyindl.platform.web

import android.annotation.SuppressLint
import android.graphics.Bitmap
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
import com.pcxx.douyindl.core.WebViewUtil
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.ParseEnv
import com.pcxx.douyindl.platform.PostParser
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * 通用「网页视频」嗅探：**任意网页链接** → 隐藏 WebView 打开 → 拦页面请求里的视频地址。
 *
 * 采集逻辑在 [WebSniffer]（与 App 内浏览器模式共用）：`shouldInterceptRequest` 主通道 +
 * 页面加载完成后 [WebSniffer.PROBE_JS] 探针兜底。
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
                val sniffer = WebSniffer()
                sniffer.onPageStarted(link.pageUrl)
                var settled = false
                var windowTask: Runnable? = null
                var timeoutTask: Runnable? = null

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
                    val post = sniffer.buildPost(link.id)
                    if (cont.isActive) cont.resume(post)
                }

                fun armWindow() {
                    if (settled) return
                    windowTask?.let { main.removeCallbacks(it) }
                    val t = Runnable { finish() }
                    windowTask = t
                    main.postDelayed(t, SETTLE_AFTER_FINISH_MS)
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
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        sniffer.onPageStarted(url.orEmpty())
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        // ★ 主通道：页面发出的请求都在这里过一遍（后台线程回调）
                        val u = request?.url?.toString().orEmpty()
                        sniffer.onRequest(u, request?.requestHeaders?.get("Referer"))
                        return null // 不拦截，让页面自己加载
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        Diag.log("PAGE", "网页嗅探加载完成 ${url?.take(90)}")
                        view?.evaluateJavascript(WebSniffer.PROBE_JS) { raw -> sniffer.onProbe(raw) }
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
            WebViewUtil.destroy(container, webView)
        }
    }
}
