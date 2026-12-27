package com.pcxx.douyindl.platform.web

import android.net.Uri
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.WebViewUtil
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** 一条嗅探到的视频：地址 + Referer + 给用户看的标题 */
data class SniffEntry(
    val url: String,
    val referer: String,
    val title: String,
)

/**
 * 网页视频嗅探的采集器：隐藏解析器 [WebSniffParser] 与浏览器页签 [com.pcxx.douyindl.ui.BrowserFragment] 共用。
 *
 * 抓两种：
 *   - HLS 播放列表（`.m3u8`，`hls=true`，下载时由 HlsDownloader 拼成 .ts）
 *   - 直接视频文件（`.mp4` / `.m4v` / `.mov` / `.webm` / `.flv` / `.mkv`）
 *
 * 线程安全：`shouldInterceptRequest` 在后台线程回调，界面在主线程读；用 ConcurrentHashMap + volatile。
 */
class WebSniffer {

    /** url -> 该请求自己的 Referer（没有就用当前页地址） */
    private val seen = ConcurrentHashMap<String, String>()

    @Volatile
    private var pageUrl: String = ""

    @Volatile
    private var pageTitle: String = ""

    /** 页面开始加载：记录当前页地址（Referer 兜底 + 标题 / 文件名来源） */
    fun onPageStarted(url: String) {
        if (url.startsWith("http://") || url.startsWith("https://")) pageUrl = url
    }

    /** 主通道：页面发出的每个请求过一遍，只收视频地址 */
    fun onRequest(url: String, referer: String?) {
        val kind = WebSniff.kindOf(url) ?: return
        val ref = referer?.takeIf { it.isNotBlank() } ?: pageUrl
        if (seen.putIfAbsent(url, ref) == null) {
            Diag.log("SNIFF", "发现 $kind ${url.take(110)}")
        }
    }

    /** 兜底通道：页面加载完后由 [PROBE_JS] 问 `<video>/<source>` + performance 资源列表 */
    fun onProbe(raw: String?) {
        val s = WebViewUtil.unquoteJs(raw)
        if (s.isBlank()) return
        try {
            val o = JSONObject(s)
            val t = o.optString("title")
            if (t.isNotBlank()) pageTitle = t
            val arr = o.optJSONArray("urls") ?: return
            for (i in 0 until arr.length()) {
                val u = arr.optString(i)
                if (WebSniff.kindOf(u) != null) seen.putIfAbsent(u, pageUrl)
            }
        } catch (e: Exception) {
            Diag.log("SNIFF", "页面探针结果解析失败: ${e.message}")
        }
    }

    fun count(): Int = seen.size

    /** 当前捕获结果：HLS 在前、直接文件在后，最多 [MAX_ITEMS] 条；每条带用户可读标题 */
    fun entries(): List<SniffEntry> {
        val hls = seen.keys.filter { WebSniff.kindOf(it) == "hls" }
        val files = seen.keys.filter { WebSniff.kindOf(it) == "file" }
        return (hls + files).distinct().take(MAX_ITEMS).map { u ->
            SniffEntry(
                url = u,
                referer = seen[u] ?: pageUrl,
                title = titleFor(u),
            )
        }
    }

    fun clear() {
        seen.clear()
        pageTitle = ""
    }

    /**
     * 把捕获结果打包成 [MediaPost]；没有可用地址返回 null。
     *
     * @param snapshot 传了就用这份快照（浏览器弹窗勾选期间可能又有新地址进来，避免下标错位）
     */
    fun buildPost(
        id: String,
        fallbackTitle: String = "",
        snapshot: List<SniffEntry>? = null,
    ): MediaPost? {
        val ordered = (snapshot ?: entries()).take(MAX_ITEMS)
        if (ordered.isEmpty()) {
            Diag.log("RESULT", "网页嗅探：没拦到视频地址（页面可能走 blob / 加密流 / 还没开始播）")
            return null
        }
        val items = ordered.map { e ->
            val kind = WebSniff.kindOf(e.url) ?: "file"
            MediaItem(
                kind = MediaKind.VIDEO,
                url = e.url,
                ext = if (kind == "hls") "ts" else WebSniff.extOf(e.url),
                referer = e.referer,
                hls = kind == "hls",
            )
        }
        val host = host()
        val title = pageTitle.ifBlank { fallbackTitle }.ifBlank { host }.ifBlank { "网页视频" }

        val raw = JSONObject().apply {
            put("pageUrl", pageUrl)
            put("title", pageTitle)
            val arr = JSONArray()
            ordered.forEach { arr.put(it.url) }
            put("urls", arr)
        }
        val hlsCount = ordered.count { WebSniff.kindOf(it.url) == "hls" }
        Diag.log("RESULT", "网页嗅探：${ordered.size} 个视频地址（hls $hlsCount / 文件 ${ordered.size - hlsCount}）")
        return MediaPost(
            platform = Platform.WEB,
            id = id,
            title = title,
            author = host,
            items = items,
            rawJson = raw.toString(),
        )
    }

    private fun host(): String =
        runCatching { Uri.parse(pageUrl).host.orEmpty() }.getOrDefault("")

    /** 给用户看的视频标题：页面标题 > 文件名 > 域名 > 「网页视频」 */
    private fun titleFor(url: String): String {
        if (pageTitle.isNotBlank()) return pageTitle
        val file = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val name = file.substringBeforeLast('.')
        val generic = setOf("index", "playlist", "master", "video", "media")
        if (name.isNotBlank() && name.length in 4..80 && name.lowercase() !in generic) return name
        return host().ifBlank { "网页视频" }
    }

    companion object {
        const val MAX_ITEMS = 12

        /** 页面加载完再问一次：video 标签的地址 + 已加载的资源清单 */
        val PROBE_JS = """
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
}
