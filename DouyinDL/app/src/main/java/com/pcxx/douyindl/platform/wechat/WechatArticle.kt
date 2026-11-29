package com.pcxx.douyindl.platform.wechat

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Html
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import org.json.JSONArray
import org.json.JSONObject

/**
 * 公众号文章 HTML → [MediaPost]。公众号有**两种页面形态**，都要处理：
 *
 * ## A. 图文文章（`id="js_content"` 存在）
 *   - 标题 `var msg_title = '…'`（注意是**单引号**），兜底 `<meta property="og:title">`
 *   - 公众号名 `var nickname = htmlDecode("…")`
 *   - 封面 `var msg_cdn_url = "…"`
 *   - 正文 `<div id="js_content">…</div>`，到 `rich_media_area_extra` 结束
 *   - 图片：`<img data-src="https://mmbiz.qpic.cn/…/640?wx_fmt=jpeg" data-w data-ratio>`
 *     （`src` 是懒加载占位）；原图 = 路径段 `/640` 换成 `/0`
 *
 * ## B. 图片消息 / 图集（没有 `js_content`，只有 `picture_page_info_list`）
 *   - 数据是 **JS 对象字面量**（`width: '2560' * 1`，键不带引号），不是 JSON
 *   - 标题同样取 `og:title`；公众号名在 `nick_name: '…'`；头像 `round_head_img`
 *   - 每张图有三个地址，**必须只取第二个**（抽帧实测 2026-11，见 docs/PITFALLS.md 第 23 条）：
 *     | 字段 | 实测 | 结论 |
 *     |---|---|---|
 *     | `cdn_url` | 2560×5540 / 1.17MB | 展示图，无水印但比原图小 |
 *     | `original_info.cdn_url` | **3463×7495 / 1.66MB** | ✅ **原图，无水印** |
 *     | `watermark_info.cdn_url` | 2560×5540 / 1.16MB | ❌ 右下角「公众号·xxx」水印，禁用 |
 *
 * 图片下载都不需要 Referer；整页 HTML 有 4MB 量级，所以 rawJson 只存精简摘要。
 */
object WechatArticle {

    private val IMG_TAG = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ORIGINAL_SEGMENT = Regex("/640(?=\\?|$)")

    private val TITLE_PATTERNS = listOf(
        Regex("var\\s+msg_title\\s*=\\s*'([^']*)'"),
        Regex("var\\s+msg_title\\s*=\\s*\"([^\"]*)\""),
        Regex("<meta\\s+property=\"og:title\"\\s+content=\"([^\"]*)\""),
        Regex("<meta\\s+name=\"twitter:title\"\\s+content=\"([^\"]*)\""),
        Regex("id=\"activity-name\"[^>]*>[\\s\\S]{0,200}?<span[^>]*>([^<]*)</span>"),
    )

    private val NICK_PATTERNS = listOf(
        Regex("var\\s+nickname\\s*=\\s*htmlDecode\\(\"([^\"]*)\"\\)"),
        Regex("var\\s+nickname\\s*=\\s*'([^']*)'"),
        Regex("id=\"js_name\"[^>]*>\\s*([^<]*?)\\s*<"),
        // 图片消息页用 nick_name
        Regex("nick_name:\\s*'([^']*)'"),
    )

    private val AVATAR_PATTERNS = listOf(
        Regex("round_head_img:\\s*'([^']*)'"),
        Regex("<meta\\s+property=\"og:image\"\\s+content=\"([^\"]*)\""),
    )

    private val ALBUM_MARKER = "picture_page_info_list: ["

    fun parse(html: String, fallbackId: String): MediaPost? {
        val title = firstOf(TITLE_PATTERNS, html)?.let { clean(it) }.orEmpty()
        val author = firstOf(NICK_PATTERNS, html)?.let { clean(it) }.orEmpty()
        val avatar = firstOf(AVATAR_PATTERNS, html)?.let { https(Html.unescapeJs(it).trim()) }.orEmpty()

        val contentItems = parseContentImages(html)
        val items = contentItems ?: parseAlbumImages(html)
        if (items.isNullOrEmpty()) {
            Diag.log("PARSE", "公众号：既没解析出图文正文，也没解析出图片消息")
            return null
        }

        val cover = Html.first(Regex("var\\s+msg_cdn_url\\s*=\\s*\"([^\"]*)\""), html)
            ?.let { https(Html.decode(it).trim()) }
            .orEmpty()

        return MediaPost(
            platform = Platform.WECHAT,
            id = fallbackId,
            title = title,
            desc = "",
            author = author,
            authorAvatar = avatar,
            cover = cover.ifBlank { items.first().url },
            items = items,
            rawJson = summaryJson(html, title, author, items),
        )
    }

    // ---------------- A. 图文正文 ----------------

    private fun parseContentImages(html: String): List<MediaItem>? {
        val contentStart = html.indexOf("id=\"js_content\"")
        if (contentStart < 0) return null
        val endMarker = html.indexOf("rich_media_area_extra", contentStart)
        val contentEnd = if (endMarker > contentStart) endMarker
        else minOf(html.length, contentStart + 2_000_000)
        val body = html.substring(contentStart, contentEnd)

        val items = mutableListOf<MediaItem>()
        var skippedNonQpic = 0
        var skippedNoUrl = 0
        for (tag in IMG_TAG.findAll(body)) {
            val tagText = tag.value
            val raw = Html.attr(tagText, "data-src") ?: Html.attr(tagText, "src")
            if (raw.isNullOrBlank()) {
                skippedNoUrl++
                continue
            }
            val url = Html.decode(raw).trim()
            if (url.startsWith("data:") || url.isBlank()) {
                skippedNoUrl++
                continue
            }
            // 正文里混着表情 / 分割线之类的小图（非 qpic 域名），跳过
            if (!url.contains("qpic.cn")) {
                skippedNonQpic++
                continue
            }
            val original = toOriginal(url)
            val w = Html.attr(tagText, "data-w")?.toIntOrNull() ?: 0
            val ratio = Html.attr(tagText, "data-ratio")?.toDoubleOrNull() ?: 0.0
            val h = if (w > 0 && ratio > 0) (w * ratio).toInt() else 0
            items.add(
                MediaItem(
                    kind = MediaKind.IMAGE,
                    url = original,
                    candidates = listOf(url).filter { it != original },
                    width = w,
                    height = h,
                    ext = extOf(url),
                )
            )
        }
        if (skippedNonQpic > 0) Diag.log("IMG", "公众号：跳过非图片域名的图 $skippedNonQpic 个")
        if (skippedNoUrl > 0) Diag.log("IMG", "公众号：跳过没有地址的 img $skippedNoUrl 个")

        val distinct = items.distinctBy { it.url }
        Diag.log("IMG", "公众号图文：${distinct.size} 张（去重 ${items.size - distinct.size}）")
        return distinct.ifEmpty { null }
    }

    // ---------------- B. 图片消息 / 图集 ----------------

    private fun parseAlbumImages(html: String): List<MediaItem>? {
        val marker = html.indexOf(ALBUM_MARKER)
        if (marker < 0) return null
        val arrayStart = marker + ALBUM_MARKER.length - 1
        val arrayEnd = matchBracket(html, arrayStart)
        if (arrayEnd < 0) return null
        val arrayText = html.substring(arrayStart, arrayEnd)

        val buckets = Html.splitTopLevelObjects(arrayText)
        if (buckets.isEmpty()) return null
        Diag.log("IMG", "公众号图片消息：${buckets.size} 个条目")

        val items = mutableListOf<MediaItem>()
        var skippedQr = 0
        for (bucket in buckets) {
            val cdn = Html.first(Regex("cdn_url:\\s*'([^']*)'"), bucket)
                ?.let { https(Html.unescapeJs(it)) }.orEmpty()
            val showOriginal = Regex("show_original:\\s*true").containsMatchIn(bucket)
            val original = Html.first(
                Regex("original_info:\\s*\\{[\\s\\S]{0,800}?cdn_url:\\s*'([^']*)'"), bucket
            )?.let { https(Html.unescapeJs(it)) }.orEmpty()
            val waterfall = Html.first(
                Regex("watermark_info:\\s*\\{[\\s\\S]{0,600}?cdn_url:\\s*'([^']*)'"), bucket
            )?.let { Html.unescapeJs(it) }.orEmpty()
            val isQr = Html.first(Regex("is_qr_code:\\s*'1'"), bucket) != null
            val w = Html.first(Regex("width:\\s*'(\\d+)'\\s*\\*\\s*1"), bucket)?.toIntOrNull() ?: 0
            val h = Html.first(Regex("height:\\s*'(\\d+)'\\s*\\*\\s*1"), bucket)?.toIntOrNull() ?: 0

            if (isQr) {
                skippedQr++
                continue
            }
            // ★ 只用原图；没有原图才退展示图；watermark_info 一律不用
            val primary = if (showOriginal && original.isNotBlank()) original else cdn
            if (primary.isBlank()) continue

            val candidates = LinkedHashSet<String>()
            if (cdn.isNotBlank() && cdn != primary) candidates.add(cdn)
            if (original.isNotBlank() && original != primary) candidates.add(original)
            if (waterfall.isNotBlank()) {
                // 仅记录，不参与下载：这是带水印版本
                Diag.log("IMG", "条目带水印版本已忽略")
            }

            items.add(
                MediaItem(
                    kind = MediaKind.IMAGE,
                    url = primary,
                    candidates = candidates.toList(),
                    width = w,
                    height = h,
                    ext = extOf(cdn.ifBlank { primary }),
                )
            )
            Diag.log(
                "IMG",
                "选择 ${if (primary == original) "original_info 原图" else "cdn_url 展示图"} 记录尺寸 ${w}x$h"
            )
        }
        if (skippedQr > 0) Diag.log("IMG", "公众号：跳过二维码图 $skippedQr 张")
        return items.distinctBy { it.url }.ifEmpty { null }
    }

    /** 从 `[` 位置开始做括号配对，返回 `]` 之后的下标；失败返回 -1 */
    private fun matchBracket(text: String, start: Int): Int {
        var depth = 0
        var inStr = false
        var quote = ' '
        var esc = false
        for (i in start until text.length) {
            val c = text[i]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == quote) inStr = false
                continue
            }
            when (c) {
                '\'', '"' -> {
                    inStr = true
                    quote = c
                }
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i + 1
                }
            }
        }
        return -1
    }

    // ---------------- 公共 ----------------

    /**
     * 公众号的图片地址里混着 http（图集原图 `http://320.wxapp.tc.qq.com/…`、头像等），
     * 而 App 禁用了明文流量，必须升级成 https 才能下载（实测这些域名都支持 https）。
     */
    private fun https(url: String): String = com.pcxx.douyindl.core.Urls.preferHttps(url)

    /** `/640?wx_fmt=…` → `/0?wx_fmt=…`；已经是 /0 或没有该段时原样返回 */
    fun toOriginal(url: String): String = https(ORIGINAL_SEGMENT.replace(url, "/0"))

    /** 扩展名提示：从 `wx_fmt=` 取，取不到交给下载器按 Content-Type 判断 */
    private fun extOf(url: String): String = when {
        url.contains("wx_fmt=png", true) -> "png"
        url.contains("wx_fmt=gif", true) -> "gif"
        url.contains("wx_fmt=jpeg", true) || url.contains("wx_fmt=jpg", true) -> "jpg"
        url.contains("wx_fmt=webp", true) -> "webp"
        else -> ""
    }

    private fun clean(raw: String): String = Html.unescapeJs(raw).trim()

    private fun firstOf(patterns: List<Regex>, src: String): String? {
        for (p in patterns) Html.first(p, src)?.let { return it }
        return null
    }

    private fun summaryJson(html: String, title: String, author: String, items: List<MediaItem>): String {
        val urls = JSONArray()
        items.forEach { urls.put(it.url) }
        val kind = if (html.contains("id=\"js_content\"")) "article" else "picture_message"
        return JSONObject()
            .put("platform", Platform.WECHAT.id)
            .put("page_kind", kind)
            .put("title", title)
            .put("author", author)
            .put("images", urls)
            .put("note", "公众号整页 HTML 有数 MB，这里只保留精简摘要")
            .toString(2)
    }
}
