package com.pcxx.douyindl.platform.weibo

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Html
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import org.json.JSONArray
import org.json.JSONObject

/**
 * 微博 status JSON → [MediaPost]。
 *
 * 接口：`m.weibo.cn/statuses/show?id=…`，返回 `{"ok":1,"data":{…}}`；
 * 桌面接口 `weibo.com/ajax/statuses/show` 直接返回 status 本身（两种都兼容）。
 *
 * ## 已实测（2026-11，一条视频微博）
 * - 视频在 `page_info.media_info.stream_url_hd`（其次 `stream_url`），`page_info.object_type = video`
 * - `page_info.urls` 里也可能有分档 mp4（`mp4_720p_mp4` 等），值可能是字符串也可能是对象
 * - 文本 `text` 里带 `<a>` 等标签，要剥标签 + 解实体
 *
 * ## 未实测（缺多图样本，按兼容顺序兜底）
 * - 图片：`pics[]` 的 `large.url` → `original.url` → `url`；
 *   另兼容 `pic_infos`（以 pic_id 为键的对象表）
 * - 混合媒体 `mix_media_info.items[]`
 * - 转发微博（自身没有媒体时，取 `retweeted_status` 的媒体）
 * - 长文（`isLongText`）正文被截断，只影响描述文案，不影响图片/视频
 */
object WeiboStatus {

    fun parse(json: String, fallbackId: String): MediaPost? = try {
        val root = JSONObject(json)
        val d = when {
            root.has("ok") && root.optInt("ok", 0) != 1 -> null
            root.optJSONObject("data") != null -> root.getJSONObject("data")
            else -> root
        }
        if (d == null) {
            Diag.log("PARSE", "微博：接口返回 ok≠1 或没有 data")
            null
        } else {
            toPost(d, fallbackId, json)
        }
    } catch (e: Exception) {
        Diag.log("PARSE", "微博 JSON 解析异常: ${e.message}")
        null
    }

    private fun toPost(d: JSONObject, fallbackId: String, raw: String): MediaPost? {
        val id = listOf("mblogid", "mid", "idstr", "id")
            .map { d.optString(it) }
            .firstOrNull { it.isNotBlank() }
            ?: fallbackId

        val user = d.optJSONObject("user")
        val author = user?.optString("screen_name").orEmpty()
        val avatar = listOf("avatar_hd", "profile_image_url", "avatar_large")
            .map { user?.optString(it).orEmpty() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()

        val desc = cleanText(d.optString("text"))

        val items = mutableListOf<MediaItem>()
        items += imagesOf(d)

        videoOf(d)?.let { items += it }

        // 混合媒体（图 + 视频）
        items += mixMediaOf(d)

        // 转发：自身没有媒体就取被转发那条
        if (items.isEmpty()) {
            val retweeted = d.optJSONObject("retweeted_status")
            if (retweeted != null) {
                Diag.log("PARSE", "微博：本体没有媒体，改用转发内容的媒体")
                items += imagesOf(retweeted)
                videoOf(retweeted)?.let { items += it }
                items += mixMediaOf(retweeted)
            }
        }

        val distinct = items.distinctBy { it.url }
        if (distinct.isEmpty()) {
            Diag.log("IMG", "微博：这条没有图片也没有视频（纯文字微博？）")
            return null
        }

        val cover = d.optJSONObject("page_info")?.optJSONObject("page_pic")?.optString("url").orEmpty()

        Diag.log("IMG", "微博：图片 ${distinct.count { it.kind == MediaKind.IMAGE }} 张 / 视频 ${distinct.count { it.kind == MediaKind.VIDEO }} 个")

        return MediaPost(
            platform = Platform.WEIBO,
            id = id,
            title = "",
            desc = desc,
            author = author,
            authorAvatar = Urls.preferHttps(avatar),
            cover = Urls.preferHttps(cover).ifBlank { distinct.first().url },
            items = distinct,
            rawJson = raw,
        )
    }

    // ---------------- 图片 ----------------

    private fun imagesOf(d: JSONObject): List<MediaItem> {
        val out = mutableListOf<MediaItem>()

        d.optJSONArray("pics")?.let { arr ->
            for (i in 0 until arr.length()) {
                val pic = arr.optJSONObject(i) ?: continue
                itemFromPic(pic)?.let { out.add(it) }
            }
        }

        // 兼容：pic_infos 是以 pic_id 为键的对象表
        d.optJSONObject("pic_infos")?.let { map ->
            val keys = map.keys()
            while (keys.hasNext()) {
                val pic = map.optJSONObject(keys.next()) ?: continue
                itemFromPic(pic)?.let { out.add(it) }
            }
        }
        return out
    }

    /** 单个 pic 对象 → MediaItem。顺序：large → original → url（★ 多图样本未实测，见类注释） */
    private fun itemFromPic(pic: JSONObject): MediaItem? {
        val ordered = mutableListOf<String>()
        for (key in listOf("large", "original", "largest", "bmiddle", "url")) {
            val v = pic.optString(key)
            if (v.isNotBlank() && v.startsWith("http")) ordered.add(v)
            val obj = pic.optJSONObject(key)
            if (obj != null) {
                val u = obj.optString("url")
                if (u.isNotBlank()) ordered.add(u)
            }
        }
        val cleaned = ordered.map { Urls.preferHttps(it) }.distinct()
        val primary = cleaned.firstOrNull() ?: return null
        return MediaItem(
            kind = MediaKind.IMAGE,
            url = primary,
            candidates = cleaned.drop(1),
            ext = extOf(primary),
        )
    }

    // ---------------- 视频 ----------------

    private fun videoOf(d: JSONObject): MediaItem? {
        val page = d.optJSONObject("page_info") ?: return null
        val urls = LinkedHashSet<String>()

        val media = page.optJSONObject("media_info")
        if (media != null) {
            for (key in listOf("stream_url_hd", "stream_url")) {
                val u = media.optString(key)
                if (u.isNotBlank()) urls.add(u)
            }
        }

        // 分档 mp4：值可能是字符串，也可能是带 url 的对象
        page.optJSONObject("urls")?.let { map ->
            val keys = map.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val s = map.optString(k)
                if (s.isNotBlank() && s.startsWith("http")) urls.add(s)
                map.optJSONObject(k)?.let { o ->
                    val u = o.optString("url").ifBlank { o.optString("mp4_url") }
                    if (u.isNotBlank()) urls.add(u)
                }
            }
        }

        val cleaned = urls.map { Urls.preferHttps(it) }.distinct()
        val primary = cleaned.firstOrNull() ?: return null
        Diag.log("VID", "微博视频候选 ${cleaned.size} 个，选中 ${primary.take(90)}")
        return MediaItem(
            kind = MediaKind.VIDEO,
            url = primary,
            candidates = cleaned.drop(1),
            ext = "mp4",
        )
    }

    // ---------------- 混合媒体 ----------------

    private fun mixMediaOf(d: JSONObject): List<MediaItem> {
        val mix = d.optJSONObject("mix_media_info")?.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<MediaItem>()
        for (i in 0 until mix.length()) {
            val item = mix.optJSONObject(i) ?: continue
            val type = item.optString("type")
            val data = item.optJSONObject("data") ?: continue
            if (type == "video") {
                val media = data.optJSONObject("media_info")
                val u = listOf("stream_url_hd", "stream_url")
                    .map { media?.optString(it).orEmpty() }
                    .firstOrNull { it.isNotBlank() }
                if (!u.isNullOrBlank()) {
                    out.add(MediaItem(MediaKind.VIDEO, Urls.preferHttps(u), ext = "mp4"))
                }
            } else {
                // 图片类
                val ordered = mutableListOf<String>()
                for (key in listOf("large", "original", "url")) {
                    val v = data.optString(key)
                    if (v.isNotBlank() && v.startsWith("http")) ordered.add(v)
                    data.optJSONObject(key)?.optString("url")?.takeIf { it.isNotBlank() }?.let { ordered.add(it) }
                }
                val cleaned = ordered.map { Urls.preferHttps(it) }.distinct()
                if (cleaned.isNotEmpty()) {
                    out.add(
                        MediaItem(
                            kind = MediaKind.IMAGE,
                            url = cleaned.first(),
                            candidates = cleaned.drop(1),
                            ext = extOf(cleaned.first()),
                        )
                    )
                }
            }
        }
        return out
    }

    // ---------------- 工具 ----------------

    private fun cleanText(raw: String): String {
        if (raw.isBlank()) return ""
        val noTag = raw.replace(Regex("<[^>]+>"), " ")
        return Html.decode(noTag)
            .replace(Regex("\\s+"), " ")
            .removeSuffix("全文")
            .trim()
    }

    private fun extOf(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".png") -> "png"
            path.endsWith(".gif") -> "gif"
            path.endsWith(".webp") -> "webp"
            path.endsWith(".mp4") -> "mp4"
            else -> "jpg"
        }
    }
}
