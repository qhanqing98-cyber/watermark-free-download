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
 * ## 已实测（2026-11，一条视频微博 + 一条 9 图实况微博）
 * - 视频在 `page_info.media_info.stream_url_hd`（其次 `stream_url`），`page_info.object_type = video`
 * - `page_info.urls` 里也可能有分档 mp4（`mp4_720p_mp4` 等），值可能是字符串也可能是对象
 * - 文本 `text` 里带 `<a>` 等标签，要剥标签 + 解实体
 * - **图片原图**：JSON 里的 `pics[].large.url` 给的其实还是 `mw2000`（2000×3056），
 *   真正的原图要把路径段换成 `/large/`（实测 3681×5624 / 11.6MB，`/original/` 与之字节相同）
 * - **实况（live photo）**：`live_photo_video_data[pid].usid` → 拼包装地址
 *   `video.weibo.com/media/play?livephoto=<encoded livephoto.us.sinaimg.cn/{usid}.mov>` 可下到 MP4
 *   （**直连 .mov 是 403**）；`live_photo[]` 里那串地址与 pid 映射不重合，只能按序号兜底
 *
 * ## 已知无法解决
 * - 该条微博右下角「微博 @昵称」水印**烧在上传的原图里**：`mw2000` 与 `large` 都带，
 *   换任何尺寸档位都在（见 docs/PITFALLS.md 第 29 条）。属于内容级水印，不是取错变体。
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

        val liveMap = buildLiveMap(d)
        // 映射表没覆盖到的图，用 live_photo[] 里「没被映射用掉」的地址按顺序补
        val leftovers = leftoverLiveUrls(d, liveMap)
        var leftoverIndex = 0

        val items = mutableListOf<MediaItem>()
        items += imagesOf(d, liveMap) {
            leftovers.getOrNull(leftoverIndex++).orEmpty()
        }

        videoOf(d)?.let { items += it }

        // 混合媒体（图 + 视频）
        items += mixMediaOf(d)

        // 转发：自身没有媒体就取被转发那条
        if (items.isEmpty()) {
            val retweeted = d.optJSONObject("retweeted_status")
            if (retweeted != null) {
                Diag.log("PARSE", "微博：本体没有媒体，改用转发内容的媒体")
                items += imagesOf(retweeted, emptyMap()) { "" }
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

    private fun imagesOf(
        d: JSONObject,
        liveMap: Map<String, String>,
        liveByIndex: (Int) -> String,
    ): List<MediaItem> {
        val out = mutableListOf<MediaItem>()

        d.optJSONArray("pics")?.let { arr ->
            for (i in 0 until arr.length()) {
                val pic = arr.optJSONObject(i) ?: continue
                val pid = pic.optString("pid")
                val live = liveMap[pid].orEmpty().ifBlank { liveByIndex(i) }
                itemFromPic(pic, live)?.let { out.add(it) }
            }
        }

        // 兼容：pic_infos 是以 pic_id 为键的对象表
        d.optJSONObject("pic_infos")?.let { map ->
            val keys = map.keys()
            var idx = 0
            while (keys.hasNext()) {
                val key = keys.next()
                val pic = map.optJSONObject(key) ?: continue
                val live = liveMap[key].orEmpty().ifBlank { liveByIndex(idx) }
                itemFromPic(pic, live)?.let { out.add(it) }
                idx++
            }
        }
        return out
    }

    /**
     * 单个 pic 对象 → MediaItem。
     *
     * ★ 实测：JSON 里的 `large.url` 其实指向 `mw2000`（2000×3056），
     * 真正的原图是同一 pid 换成 `/large/`（3681×5624），所以这里**改写路径段**而不是照抄 URL。
     * 其余尺寸档位（mw2000 / bmiddle / orj360）留作候选，万一原图 403 还能退回。
     */
    private fun itemFromPic(pic: JSONObject, liveUrl: String): MediaItem? {
        val jsonUrls = mutableListOf<String>()
        for (key in listOf("large", "original", "largest", "bmiddle", "url")) {
            val v = pic.optString(key)
            if (v.isNotBlank() && v.startsWith("http")) jsonUrls.add(v)
            pic.optJSONObject(key)?.optString("url")?.takeIf { it.isNotBlank() }?.let { jsonUrls.add(it) }
        }
        val cleaned = jsonUrls.map { Urls.preferHttps(it) }.distinct()
        val best = cleaned.firstOrNull() ?: return null
        val original = toOriginalImage(best)
        val candidates = (listOf(best) + cleaned.drop(1)).map { Urls.preferHttps(it) }
            .filter { it != original }
            .distinct()

        val geo = pic.optJSONObject("large")?.optJSONObject("geo")
        return MediaItem(
            kind = MediaKind.IMAGE,
            url = original,
            candidates = candidates,
            width = geo?.optInt("width") ?: 0,
            height = geo?.optInt("height") ?: 0,
            ext = extOf(original),
            liveUrl = Urls.preferHttps(liveUrl),
        )
    }

    /**
     * 微博图片把尺寸档位放在路径第一段：`https://wx1.sinaimg.cn/mw2000/{pid}.jpg`。
     * 换成 `/large/` 就是原图（实测 2000×3056 → 3681×5624，`/original/` 与 `/large/` 字节相同）。
     * 只对 sinaimg 图片域名动手，其它地址原样返回。
     */
    fun toOriginalImage(best: String): String {
        val m = Regex("^(https?://[a-z0-9.]*sinaimg\\.cn/)([a-z0-9._]+)(/.*)$", RegexOption.IGNORE_CASE)
            .find(best) ?: return best
        val (host, seg, rest) = m.destructured
        if (!SIZE_SEGMENTS.contains(seg.lowercase())) return best
        return host + "large" + rest
    }

    private val SIZE_SEGMENTS = setOf(
        "orj360", "orj480", "orj1080", "thumb150", "thumbnail", "square", "small",
        "bmiddle", "mw690", "mw1024", "mw2000", "wap180", "wap320", "wap720", "original", "large",
    )

    /** 实况：`live_photo_video_data` 里 pid → usid（优先 hd），拼成可下载的包装地址 */
    private fun buildLiveMap(d: JSONObject): Map<String, String> {
        val out = HashMap<String, String>()
        d.optJSONObject("live_photo_video_data")?.let { map ->
            val keys = map.keys()
            while (keys.hasNext()) {
                val pid = keys.next()
                val obj = map.optJSONObject(pid) ?: continue
                val usid = obj.optString("usid_hd").ifBlank { obj.optString("usid") }
                if (usid.isNotBlank()) out[pid] = liveWrapper(usid)
            }
        }
        if (out.isNotEmpty()) Diag.log("VID", "微博：实况动态 ${out.size} 条")
        return out
    }

    /** 直连 `livephoto.us.sinaimg.cn/{usid}.mov` 会 403，必须走这个包装层（实测返回 video/mp4） */
    private fun liveWrapper(usid: String): String {
        val mov = "https://livephoto.us.sinaimg.cn/$usid.mov"
        val encoded = try {
            java.net.URLEncoder.encode(mov, "UTF-8")
        } catch (e: Exception) {
            mov
        }
        return "https://video.weibo.com/media/play?livephoto=$encoded"
    }

    /**
     * `live_photo[]` 里「映射表没用到的」地址。
     *
     * 实测这条：`pics` 9 张、`live_photo_video_data` 只覆盖 7 个 pid、`live_photo[]` 有 8 条，
     * 且数组与 pid 的 usid 完全不重合，所以只能把这些富余条目按顺序补给没有动态部分的图。
     */
    private fun leftoverLiveUrls(d: JSONObject, liveMap: Map<String, String>): List<String> {
        val arr = d.optJSONArray("live_photo") ?: return emptyList()
        val used = liveMap.values.map { it }.toSet()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val u = Urls.preferHttps(arr.optString(i))
            if (u.isBlank() || u in used) continue
            out.add(u)
        }
        if (out.isNotEmpty()) Diag.log("VID", "微博：实况兜底候选 ${out.size} 条")
        return out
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
