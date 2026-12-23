package com.pcxx.douyindl.platform.zhihu

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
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
import kotlin.coroutines.resume

/**
 * 知乎专栏文章解析：**只能走 WebView**（实测 2026-12）。
 *
 * 纯 HTTP 一律 403：curl 直接 GET `zhuanlan.zhihu.com/p/{id}` 返回 650 字节的挑战页
 * （`<meta id="zh-zse-ck">` + `static.zhihu.com/zse-ck/v4/…js`），
 * 换 UA（桌面 / 移动 / 微信 / 爬虫）、带全套浏览器头、走 `www.zhihu.com/api/v4/articles/{id}`
 * 或 `m.zhihu.com/article/{id}` 都是 403 —— 见 docs/PITFALLS.md 第 32 条。
 *
 * 做法：WebView（JS 开）加载文章页 → 页面自己的 zse-ck 脚本算出 cookie 后放行 → 等 DOM 出现正文 →
 * `evaluateJavascript` 读 `.Post-RichTextContainer` 的 innerText 回传。
 * 不用登录：桌面浏览器**未登录**（页面右上角是「登录/注册」）就能拿到全文（实测）。
 *
 * 注意：页面 403 时 onPageFinished 也会触发（拿到的只是挑战页），所以要**反复取**：
 * 取不到就隔 [RETRY_MS] 再取；每 [RELOAD_EVERY] 次取不到就 reload 一次；
 * 超过 [REVEAL_AFTER_MS] 还取不到就把网页露出来（[ParseEnv.onNeedVerify]），并把总超时拉长。
 */
@SuppressLint("SetJavaScriptEnabled")
class ZhihuParser : PostParser {

    override val platform: Platform = Platform.ZHIHU

    companion object {
        private const val TIMEOUT_MS = 45_000L
        private const val VERIFY_TIMEOUT_MS = 150_000L
        private const val RETRY_MS = 1_200L
        private const val MAX_TRIES = 24
        private const val RELOAD_EVERY = 4
        private const val REVEAL_AFTER_MS = 12_000L

        /** 取正文：返回 JSON 字符串（外层 evaluateJavascript 会再包一层引号，Kotlin 侧 unquote） */
        private val EXTRACT_JS = """
            (function(){
              try {
                var c = document.querySelector('.Post-RichTextContainer') || document.querySelector('.RichText.ztext');
                var t = document.querySelector('h1.Post-Title') || document.querySelector('h1');
                var a = document.querySelector('.AuthorInfo-name');
                if (!c) {
                  return JSON.stringify({ok:false, title: (document.title || ''),
                    href: location.href,
                    body: (document.body ? document.body.innerText : '').replace(/\s+/g, ' ').slice(0, 120)});
                }
                var text = (c.innerText || '')
                  .replace(/\u00a0/g, ' ')
                  .replace(/[ \t]+\n/g, '\n')
                  .replace(/\n{3,}/g, '\n\n')
                  .trim();
                return JSON.stringify({ok:true,
                  title: (t ? t.innerText : '').trim(),
                  author: (a ? a.innerText : '').trim(),
                  text: text});
              } catch (e) { return JSON.stringify({ok:false, err: String(e)}); }
            })()
        """.trimIndent()
    }

    private val main = Handler(Looper.getMainLooper())

    override suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost? {
        if (link.pageUrl.isBlank()) {
            Diag.log("ERROR", "知乎：pageUrl 为空")
            return null
        }
        val container = env.container
        if (container == null) {
            Diag.log("ERROR", "知乎解析需要 WebView 宿主容器，但界面没提供")
            return null
        }
        Diag.log("STEP", "知乎 加载 ${link.pageUrl.take(100)}")
        return withContext(Dispatchers.Main) { loadArticle(link, container, env) }
    }

    private suspend fun loadArticle(
        link: ResolvedLink,
        container: ViewGroup,
        env: ParseEnv,
    ): MediaPost? {
        var webView: WebView? = null
        return try {
            suspendCancellableCoroutine<MediaPost?> { cont ->
                var settled = false
                var verifyNotified = false
                var tries = 0
                var timeoutTask: Runnable? = null
                var revealTask: Runnable? = null
                var retryTask: Runnable? = null

                fun clearTimers() {
                    timeoutTask?.let { main.removeCallbacks(it) }
                    revealTask?.let { main.removeCallbacks(it) }
                    retryTask?.let { main.removeCallbacks(it) }
                    timeoutTask = null
                    revealTask = null
                    retryTask = null
                }

                fun armTimeout(ms: Long) {
                    timeoutTask?.let { main.removeCallbacks(it) }
                    if (settled) return
                    val t = Runnable {
                        if (settled) return@Runnable
                        settled = true
                        Diag.log("TIMEOUT", "知乎：等正文超时")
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
                    if (cont.isActive) cont.resume(post)
                }

                fun notifyVerify(reason: String) {
                    if (verifyNotified || settled) return
                    verifyNotified = true
                    Diag.log("VERIFY", "知乎：$reason，等待时间延长")
                    armTimeout(VERIFY_TIMEOUT_MS)
                    env.onNeedVerify(reason)
                }

                // extract 与 scheduleRetry 互相调用，用 var 先声明 extract
                var extract: () -> Unit = {}
                var extracting = false

                fun scheduleRetry() {
                    if (settled) return
                    tries++
                    if (tries >= MAX_TRIES) {
                        Diag.log("TIMEOUT", "知乎：取了 $tries 次仍没有正文")
                        finish(null)
                        return
                    }
                    if (tries % RELOAD_EVERY == 0) {
                        Diag.log("PAGE", "知乎：第 $tries 次没取到，reload 重试")
                        webView?.reload()
                    }
                    retryTask?.let { main.removeCallbacks(it) }
                    val t = Runnable { extract() }
                    retryTask = t
                    main.postDelayed(t, RETRY_MS)
                }

                extract = extract@{
                    if (settled || extracting) return@extract
                    val wv = webView ?: return@extract
                    extracting = true
                    wv.evaluateJavascript(EXTRACT_JS) { raw ->
                        extracting = false
                        if (settled) return@evaluateJavascript
                        val json = unquote(raw)
                        val post = if (json.isNotBlank()) ZhihuArticle.parse(json, link.id) else null
                        if (post != null) {
                            Diag.log("PARSE", "知乎：正文 ${post.desc.length} 字 / 作者 ${post.author.ifBlank { "?" }}")
                            finish(post)
                        } else {
                            scheduleRetry()
                        }
                    }
                }

                val wv = WebView(container.context)
                webView = wv
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    userAgentString = Http.UA_PC
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportZoom(false)
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        Diag.log("PAGE", "知乎加载完成 ${url?.take(90)}")
                        // 页面脚本可能还要一会儿才算完 cookie / 渲染正文，稍等再取；
                        // 同时把重试链清掉，避免 onPageFinished 和定时重试各跑一条链
                        retryTask?.let { main.removeCallbacks(it) }
                        main.postDelayed({ extract() }, 500)
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: android.webkit.WebResourceResponse?,
                    ) {
                        val code = errorResponse?.statusCode ?: 0
                        if (code == 403) Diag.log("PAGE", "知乎：主文档 403（zse-ck 挑战页），等页面脚本自动放行")
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val u = request?.url?.toString().orEmpty()
                        // 只允许 http(s)，别让知乎的唤端 scheme 把 WebView 带走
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
                armTimeout(TIMEOUT_MS)

                // 迟迟拿不到正文：把网页露出来，用户能看见卡在哪 / 手动过验证
                val rv = Runnable {
                    if (!settled) notifyVerify("知乎超过 ${REVEAL_AFTER_MS / 1000} 秒还没拿到正文")
                }
                revealTask = rv
                main.postDelayed(rv, REVEAL_AFTER_MS)

                cont.invokeOnCancellation {
                    settled = true
                    clearTimers()
                }
            }
        } catch (e: Exception) {
            Diag.log("ERROR", "知乎解析异常: ${e.message}")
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
