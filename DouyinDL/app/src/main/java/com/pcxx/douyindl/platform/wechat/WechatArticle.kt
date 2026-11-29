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
 * 公众号文章 HTML → [MediaPost]。
 *
 * 实测结构（2026-11，见 docs/PITFALLS.md 第 20、21 条）：
 *   - 标题：`var msg_title = '…'`（注意是**单引号**），兜底 `<meta property="og:title">`
 *   - 公众号名：`var nickname = htmlDecode("…")`
 *   - 封面：`var msg_cdn_url = "…"`
 *   - 正文：`<div id="js_content" …>…</div>`，到 `rich_media_area_extra` 结束
 *   - 图片：正文里 `<img data-src="https://mmbiz.qpic.cn/…/640?wx_fmt=jpeg" data-w data-ratio>`
 *     （`src` 是懒加载占位，真地址在 `data-src`）
 *   - 原图：把路径段 `/640` 换成 `/0` —— 实测 1080×811/120KB → 1280×961/158KB，24/24 可取
 *   - 图片下载**不需要** Referer
 *
 * 注意：整页 HTML 有 4MB 量级，所以 rawJson 只存「精简摘要」，不存整页
 * （诊断面板「复制原始数据」看到的是标题 / 作者 / 所有图片地址）。
 */
object WechatArticle {

    private val IMG_TAG = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ORIGINAL_SEGMENT = Regex("/640(?=\\?|$)")

    private val TITLE_PATTERNS = listOf(
        Regex("var\\s+msg_title\\s*=\\s*'([^']*)'"),
        Regex("var\\s+msg_title\\s*=\\s*\"([^\"]*)\""),
        Regex("<meta\\s+property=\"og:title\"\\s+content=\"([^\"]*)\""),
        Regex("id=\"activity-name\"[^>]*>[\\s\\S]{0,200}?<span[^>]*>([^<]*)</span>"),
    )

    private val NICK_PATTERNS = listOf(
        Regex("var\\s+nickname\\s*=\\s*htmlDecode\\(\"([^\"]*)\"\\)"),
        Regex("var\\s+nickname\\s*=\\s*'([^']*)'"),
        Regex("id=\"js_name\"[^>]*>\\s*([^<]*?)\\s*<"),
    )

    fun parse(html: String, fallbackId: String): MediaPost? {
        val contentStart = html.indexOf("id=\"js_content\"")
        if (contentStart < 0) {
            Diag.log("PARSE", "公众号：页面里没有 js_content（可能不是文章页，或被判环境异常）")
            return null
        }
        val endMarker = html.indexOf("rich_media_area_extra", contentStart)
        val contentEnd = if (endMarker > contentStart) endMarker
        else minOf(html.length, contentStart + 2_000_000)
        val body = html.substring(contentStart, contentEnd)

        val title = firstOf(TITLE_PATTERNS, html)?.let { Html.decode(it).trim() }.orEmpty()
        val author = firstOf(NICK_PATTERNS, html)?.let { Html.decode(it).trim() }.orEmpty()
        val coverRaw = Html.first(Regex("var\\s+msg_cdn_url\\s*=\\s*\"([^\"]*)\""), html)
        val cover = coverRaw?.let { Html.decode(it).trim() }.orEmpty()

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

        val distinct = items.distinctBy { it.url }
        if (distinct.size != items.size) {
            Diag.log("IMG", "公众号：去掉重复图片 ${items.size - distinct.size} 张")
        }
        if (skippedNonQpic > 0) Diag.log("IMG", "公众号：跳过非图片域名的图 $skippedNonQpic 个")
        if (skippedNoUrl > 0) Diag.log("IMG", "公众号：跳过没有地址的 img $skippedNoUrl 个")
        Diag.log("IMG", "公众号共 ${distinct.size} 张")

        if (distinct.isEmpty()) {
            Diag.log("PARSE", "公众号：正文里没抽到图片")
            return null
        }

        return MediaPost(
            platform = Platform.WECHAT,
            id = fallbackId,
            title = title,
            desc = "",
            author = author,
            authorAvatar = "",
            cover = cover.ifBlank { distinct.first().url },
            items = distinct,
            rawJson = summaryJson(title, author, cover, distinct),
        )
    }

    /** `/640?wx_fmt=…` → `/0?wx_fmt=…`；已经是 /0 或没有该段时原样返回 */
    fun toOriginal(url: String): String = ORIGINAL_SEGMENT.replace(url, "/0")

    /** 扩展名提示：从 `wx_fmt=` 取，取不到交给下载器按 Content-Type 判断 */
    private fun extOf(url: String): String = when {
        url.contains("wx_fmt=png", true) -> "png"
        url.contains("wx_fmt=gif", true) -> "gif"
        url.contains("wx_fmt=jpeg", true) || url.contains("wx_fmt=jpg", true) -> "jpg"
        else -> ""
    }

    private fun firstOf(patterns: List<Regex>, src: String): String? {
        for (p in patterns) Html.first(p, src)?.let { return it }
        return null
    }

    private fun summaryJson(title: String, author: String, cover: String, items: List<MediaItem>): String {
        val urls = JSONArray()
        items.forEach { urls.put(it.url) }
        return JSONObject()
            .put("platform", Platform.WECHAT.id)
            .put("title", title)
            .put("author", author)
            .put("cover", cover)
            .put("images", urls)
            .put("note", "公众号整页 HTML 有数 MB，这里只保留精简摘要")
            .toString(2)
    }
}
