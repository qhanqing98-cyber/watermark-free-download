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
 * 标题来源（按优先级）：
 *   1. 页面探针按 `<video>` 元素就近抓到的视频标题（每条地址单独对应）
 *   2. 页面探针抓到的当前视频标题（作者 + 描述 / 常见标题选择器）
 *   3. `document.title` > URL 文件名 > 域名 > 「网页视频」
 * 同标题的多条记录再追加画质 / 序号后缀，保证列表里能区分。
 *
 * 线程安全：`shouldInterceptRequest` 在后台线程回调，界面在主线程读；用 ConcurrentHashMap + volatile。
 */
class WebSniffer {

    private data class Capture(val referer: String, val title: String)

    /** url -> 捕获时的 Referer 与标题快照 */
    private val seen = ConcurrentHashMap<String, Capture>()

    @Volatile
    private var pageUrl: String = ""

    @Volatile
    private var pageTitle: String = ""

    @Volatile
    private var videoTitle: String = ""

    /** 页面开始加载：记录当前页地址（Referer 兜底 + 标题 / 文件名来源） */
    fun onPageStarted(url: String) {
        if (url.startsWith("http://") || url.startsWith("https://")) pageUrl = url
    }

    /** 主通道：页面发出的每个请求过一遍，只收视频地址；用当前视频标题做快照 */
    fun onRequest(url: String, referer: String?) {
        val kind = WebSniff.kindOf(url) ?: return
        val ref = referer?.takeIf { it.isNotBlank() } ?: pageUrl
        if (seen.putIfAbsent(url, Capture(ref, videoTitle)) == null) {
            Diag.log("SNIFF", "发现 $kind ${url.take(110)}")
        }
    }

    /** 兜底通道 + 标题更新：解析 [PROBE_JS] 返回的 document.title / videoTitle / urls / videos */
    fun onProbe(raw: String?) {
        val s = WebViewUtil.unquoteJs(raw)
        if (s.isBlank()) return
        try {
            val o = JSONObject(s)
            val t = o.optString("title")
            if (t.isNotBlank()) pageTitle = t
            val vt = o.optString("videoTitle")
            if (vt.isNotBlank()) videoTitle = vt

            val arr = o.optJSONArray("urls")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i)
                    if (WebSniff.kindOf(u) != null) remember(u, pageUrl, videoTitle)
                }
            }
            // 每个 <video>/<source> 元素就近抓到的标题：同一页面多个视频时能分别对应
            val vids = o.optJSONArray("videos")
            if (vids != null) {
                for (i in 0 until vids.length()) {
                    val vo = vids.optJSONObject(i) ?: continue
                    val u = vo.optString("url")
                    if (WebSniff.kindOf(u) == null) continue
                    val vt2 = vo.optString("title")
                    remember(u, pageUrl, vt2.ifBlank { videoTitle })
                }
            }
        } catch (e: Exception) {
            Diag.log("SNIFF", "页面探针结果解析失败: ${e.message}")
        }
    }

    /** 记下地址；已存在但当时没标题的，补上后来探到的标题 */
    private fun remember(url: String, referer: String, title: String) {
        val old = seen[url]
        when {
            old == null -> seen[url] = Capture(referer, title)
            old.title.isBlank() && title.isNotBlank() -> seen[url] = old.copy(title = title)
        }
    }

    fun count(): Int = seen.size

    /** 当前捕获结果：HLS 在前、直接文件在后，最多 [MAX_ITEMS] 条；每条带可区分的视频标题 */
    fun entries(): List<SniffEntry> {
        val hls = seen.keys.filter { WebSniff.kindOf(it) == "hls" }
        val files = seen.keys.filter { WebSniff.kindOf(it) == "file" }
        val raw = (hls + files).distinct().take(MAX_ITEMS).map { u ->
            val cap = seen[u]
            val title = cap?.title?.takeIf { it.isNotBlank() }
                ?: videoTitle.takeIf { it.isNotBlank() }
                ?: titleFor(u)
            SniffEntry(url = u, referer = cap?.referer ?: pageUrl, title = title)
        }
        // 多条标题仍然相同：追加画质 / 序号后缀，保证列表能区分
        val counts = raw.groupingBy { it.title }.eachCount()
        val seq = mutableMapOf<String, Int>()
        return raw.map { e ->
            if ((counts[e.title] ?: 0) <= 1) {
                e
            } else {
                val n = (seq[e.title] ?: 0) + 1
                seq[e.title] = n
                val quality = qualityOf(e.url)
                val suffix = if (quality.isNotBlank()) " · $quality #$n" else " · 视频$n"
                e.copy(title = e.title + suffix)
            }
        }
    }

    fun clear() {
        seen.clear()
        pageTitle = ""
        videoTitle = ""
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
        val title = videoTitle.ifBlank { pageTitle }.ifBlank { fallbackTitle }.ifBlank { host }.ifBlank { "网页视频" }

        val raw = JSONObject().apply {
            put("pageUrl", pageUrl)
            put("title", pageTitle)
            put("videoTitle", videoTitle)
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

    /** 给用户看的兜底标题：页面标题 > 文件名 > 域名 > 「网页视频」 */
    private fun titleFor(url: String): String {
        if (pageTitle.isNotBlank()) return pageTitle
        val file = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val name = file.substringBeforeLast('.')
        val generic = setOf("index", "playlist", "master", "video", "media")
        if (name.isNotBlank() && name.length in 4..80 && name.lowercase() !in generic) return name
        return host().ifBlank { "网页视频" }
    }

    private fun qualityOf(url: String): String {
        val m = Regex("(\\d{3,4})[pP]").find(url) ?: return ""
        return "${m.groupValues[1]}P"
    }

    companion object {
        const val MAX_ITEMS = 12

        /**
         * 页面探针：抓 video/source 地址 + performance 资源 + 视频标题。
         * 标题优先按 `<video>` 元素就近找（支持同页多个视频分别对应），其次常见标题选择器，
         * 最后在正在播放的视频祖先容器里挑可见文字（过滤 UI 按钮 / 作者声明等）。
         */
        val PROBE_JS = """
            (function(){
              function clean(s){ return (s||'').replace(/\s+/g,' ').trim(); }
              function visible(el){
                try {
                  var r = el.getBoundingClientRect();
                  if (r.width < 2 || r.height < 2) return false;
                  var cs = window.getComputedStyle(el);
                  return cs && cs.display !== 'none' && cs.visibility !== 'hidden' && parseFloat(cs.opacity || '1') > 0.05;
                } catch(e){ return false; }
              }
              function generic(s){
                if (!s) return true;
                var t = (document.title || '').trim();
                if (t && (s === t || s.indexOf('抖音旗下优质视频平台') >= 0)) return true;
                if (s.length < 2 || s.length > 120) return true;
                return false;
              }
              // 播放器 / 导航里的按钮文案：短句命中这些词整行丢弃，避免被当成视频标题
              var NOISE = /(稍后再看|添加至|不感兴趣|作者声明|相关推荐|大家都在搜|打开APP|下载APP|客户端|网页全屏|小窗|画中画|投屏|清屏|连播|智能|倍速|全屏|弹幕|发送|举报|复制链接|收藏|点赞|评论|分享|关注|粉丝|已关注|私信|登录|注册|搜索|首页|推荐|精选|直播|放映厅|短剧|小游戏|通知|消息|投稿|发布作品|壁纸|充钻石|观看历史|我的喜欢|我的收藏|我的作品|更多|展开|收起|看相关|TA的作品|合集|原声|音乐)/;
              function isNoise(line){
                if (/^\d{1,2}:\d{2}$/.test(line)) return true;
                if (/^\d+(\.\d+)?万?$/.test(line)) return true;
                return line.length <= 16 && NOISE.test(line);
              }
              // 抖音精选卡片一行里带「时长 点赞数 标题 @作者 · 日期」，剥掉这些前后缀
              function stripMeta(s){
                var t = clean(s);
                t = t.replace(/^\d{1,2}:\d{2}\s+/, '');
                t = t.replace(/^\d+(\.\d+)?万?\s+/, '');
                t = t.replace(/\s*@[^@\s]{1,30}\s*·\s*[^·]{1,16}$/, '');
                return clean(t);
              }
              function fromSelectors(root){
                var sels = [
                  '[data-e2e="video-desc"]','[data-e2e*="video-desc"]','[data-e2e*="feed-desc"]','[data-e2e*="desc"]',
                  '[data-e2e*="video-title"]','[data-e2e*="title"]',
                  '[class*="video-title"]','[class*="videoTitle"]','[class*="video-desc"]','[class*="videoDesc"]',
                  '[class*="note-title"]','[class*="noteTitle"]','[class*="article-title"]','[class*="articleTitle"]',
                  'h1'
                ];
                for (var si=0; si<sels.length; si++) {
                  var els = (root || document).querySelectorAll(sels[si]);
                  for (var i=0; i<els.length && i<6; i++) {
                    var el = els[i];
                    var t = '';
                    if (el.tagName === 'META') t = clean(el.getAttribute('content'));
                    else if (visible(el)) t = clean(el.innerText || el.textContent);
                    if (!generic(t) && !isNoise(t)) return t;
                  }
                }
                return '';
              }
              function fromNearby(v){
                if (!v) return '';
                var el = v;
                for (var d=0; d<8 && el; d++, el = el.parentElement) {
                  var raw = (el.innerText || '').replace(/\r/g,'');
                  if (raw.length < 6) continue;
                  var lines = raw.split('\n');
                  var author = '';
                  var cands = [];
                  for (var i=0; i<lines.length && i<80; i++) {
                    var rawLine = clean(lines[i]);
                    if (!rawLine) continue;
                    if (/^@/.test(rawLine)) { if (!author) author = rawLine.split('·')[0].trim(); continue; }
                    var line = stripMeta(rawLine);
                    if (!line || line.length < 4 || line.length > 160) continue;
                    if (isNoise(line)) continue;
                    if (/^[\d\s\.:：\/]+$/.test(line)) continue;
                    if (!/[\u4e00-\u9fa5A-Za-z]{2,}/.test(line)) continue;
                    if (generic(line)) continue;
                    cands.push(line);
                    if (cands.length >= 5) break;
                  }
                  if (!cands.length) continue;
                  // 优先带话题标签的、较长的描述行；避免把按钮 / 导航短句当标题
                  var pick = '';
                  for (var a=0; a<cands.length; a++) if (cands[a].indexOf('#') >= 0) { pick = cands[a]; break; }
                  if (!pick) for (var b=0; b<cands.length; b++) if (cands[b].length >= 8) { pick = cands[b]; break; }
                  if (!pick) pick = cands[0];
                  var joined = clean((author ? author + ' ' : '') + pick);
                  if (joined && !generic(joined)) return joined;
                }
                return '';
              }
              function titleFor(v){
                // 先就近找：同页多个视频时避免把第一个卡片的标题套到所有视频上
                var t2 = fromNearby(v);
                if (t2) return t2;
                var t = fromSelectors(v && v.parentElement ? v.parentElement : document);
                if (t) return t;
                return '';
              }
              try {
                var urls = [];
                var videos = [];
                var nodes = document.querySelectorAll('video, source');
                for (var i = 0; i < nodes.length; i++) {
                  var node = nodes[i];
                  var s = node.currentSrc || node.src || '';
                  if (s) {
                    urls.push(s);
                    var v = node.tagName === 'VIDEO' ? node : (node.closest ? node.closest('video') : null);
                    videos.push({url: s, title: titleFor(v)});
                  }
                }
                try {
                  var es = performance.getEntriesByType('resource') || [];
                  for (var j = 0; j < es.length; j++) if (es[j].name) urls.push(es[j].name);
                } catch (e) {}
                var best = '';
                for (var k = 0; k < videos.length; k++) if (videos[k].title) { best = videos[k].title; break; }
                if (!best) {
                  var meta = document.querySelector('meta[property="og:title"],meta[name="twitter:title"]');
                  if (meta) {
                    var mt = clean(meta.getAttribute('content'));
                    if (!generic(mt)) best = mt;
                  }
                }
                if (!best) best = fromSelectors(document);
                if (!best) {
                  var vids = document.querySelectorAll('video');
                  var active = null;
                  for (var m = 0; m < vids.length; m++) { if (!vids[m].paused) { active = vids[m]; break; } if (!active) active = vids[m]; }
                  best = fromNearby(active);
                }
                return JSON.stringify({title: document.title || '', videoTitle: best || '', urls: urls, videos: videos});
              } catch (e) { return JSON.stringify({title: document.title || '', videoTitle: '', urls: [], videos: []}); }
            })()
        """.trimIndent()
    }
}
