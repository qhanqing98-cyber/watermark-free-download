package com.pcxx.douyindl.platform.douyin

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import org.json.JSONArray
import org.json.JSONObject

/**
 * 抖音 detail JSON → [MediaPost]。
 *
 * 去水印规则（全部实测，见 docs/PITFALLS.md 第 5～8 条）：
 *   - 视频：`video.play_addr` 系干净，`video.download_addr` 左上角带「抖音 logo + 号 + 昵称」，**永不使用**
 *   - 图片：`url_list`（网页展示图）优先，`download_url_list`（App 保存图）兜底，
 *     并且都先过 [pickClean] 过滤掉 URL 带 `watermark=1` 的变体
 *   - 图片 URL **不许**改写 `tplv` 参数：douyinpic 的 `x-signature` 对完整路径签名，改了必 403
 */
object DouyinDetail {

    fun parse(json: String): MediaPost? = try {
        val root = JSONObject(json)
        val d = when {
            root.optJSONObject("aweme_detail") != null -> root.getJSONObject("aweme_detail")
            (root.optJSONArray("aweme_details")?.length() ?: 0) > 0 ->
                root.getJSONArray("aweme_details").getJSONObject(0)
            else -> null
        }
        if (d == null) null else {
            val post = toPost(d, json)
            // 既没有图片也没有视频地址 -> 不是有效作品数据
            if (post != null && post.items.isEmpty()) null else post
        }
    } catch (e: Exception) {
        Diag.log("PARSE", "抖音 JSON 解析异常: ${e.message}")
        null
    }

    private fun toPost(d: JSONObject, raw: String): MediaPost? {
        val id = d.optString("aweme_id")
        val desc = d.optString("desc")
        val author = d.optJSONObject("author")
        val nickname = author?.optString("nickname").orEmpty()
        val avatar = author?.optJSONObject("avatar_thumb")
            ?.optJSONArray("url_list")?.optString(0).orEmpty()

        val items = mutableListOf<MediaItem>()

        // ---- 图片 ----
        val imagesArr = d.optJSONArray("images")
        if (imagesArr != null) {
            for (i in 0 until imagesArr.length()) {
                val img = imagesArr.optJSONObject(i) ?: continue
                val ul = pickClean(img.optJSONArray("url_list"))
                val dl = pickClean(img.optJSONArray("download_url_list"))
                if (i == 0) {
                    Diag.log("IMG", "共 ${imagesArr.length()} 张")
                    Diag.log("IMG", "url_list          = ${ul?.take(110) ?: "(空)"}")
                    Diag.log("IMG", "download_url_list = ${dl?.take(110) ?: "(空)"}")
                }
                val url = if (!ul.isNullOrBlank()) ul else dl ?: continue
                if (url.isBlank()) continue
                items.add(
                    MediaItem(
                        kind = MediaKind.IMAGE,
                        url = url.trim(),                       // 不改写任何参数！
                        candidates = listOfNotNull(dl?.trim()).filter { it != url.trim() },
                    )
                )
            }
        }

        // ---- 视频 ----
        var cover = ""
        val video = d.optJSONObject("video")
        if (video != null) {
            val candidates = mutableListOf<String>()
            val pa = pickClean(video.optJSONObject("play_addr")?.optJSONArray("url_list"))
            if (!pa.isNullOrBlank()) candidates.add(noWatermark(pa))

            val pa264 = pickClean(video.optJSONObject("play_addr_h264")?.optJSONArray("url_list"))
            if (!pa264.isNullOrBlank()) candidates.add(noWatermark(pa264))

            // 各档码率的 play_addr，按码率降序（画质优先）
            video.optJSONArray("bit_rate")?.let { br ->
                val rates = (0 until br.length())
                    .mapNotNull { br.optJSONObject(it) }
                    .sortedByDescending { it.optInt("bit_rate") }
                for (r in rates) {
                    val u = pickClean(r.optJSONObject("play_addr")?.optJSONArray("url_list"))
                    if (!u.isNullOrBlank()) candidates.add(noWatermark(u))
                }
            }

            val distinct = candidates.distinct()
            if (distinct.isNotEmpty()) {
                val w = video.optJSONObject("play_addr")?.optInt("width") ?: 0
                val h = video.optJSONObject("play_addr")?.optInt("height") ?: 0
                items.add(
                    MediaItem(
                        kind = MediaKind.VIDEO,
                        url = distinct.first(),
                        candidates = distinct.drop(1),
                        width = w,
                        height = h,
                        ext = "mp4",
                    )
                )
            }
            Diag.log("VID", "has_watermark=${video.optBoolean("has_watermark")} 候选=${distinct.size}")
            Diag.log("VID", "选中 = ${distinct.firstOrNull()?.take(110) ?: "(无)"}")

            cover = firstOf(video.optJSONObject("cover")?.optJSONArray("url_list"))
                ?: firstOf(video.optJSONObject("origin_cover")?.optJSONArray("url_list"))
                ?: ""
        }

        return MediaPost(
            platform = Platform.DOUYIN,
            id = id,
            title = "",
            desc = desc,
            author = nickname,
            authorAvatar = avatar,
            cover = cover,
            items = items,
            rawJson = raw,
        )
    }

    /** playwm（带水印）-> play（无水印）。只替换路径段，避免破坏签名里的其它 `playwm` 字样 */
    fun noWatermark(url: String): String = url.replace("/playwm/", "/play/")

    /**
     * 从 URL 数组里挑出优先「不带 watermark=1」的地址。
     * 抖音会把同一张图 / 同一个视频以多个变体放进同一个数组，
     * 其中可能混入带 `watermark=1` 的带水印版本（实测 download_addr 的第 3 条就是）。
     */
    fun pickClean(arr: JSONArray?): String? {
        if (arr == null || arr.length() == 0) return null
        var fallback: String? = null
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNullOrBlank()) continue
            if (s.contains("watermark=1")) {
                if (fallback == null) fallback = s
                continue
            }
            return s
        }
        return fallback
    }

    private fun firstOf(arr: JSONArray?): String? {
        if (arr == null || arr.length() == 0) return null
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (!s.isNullOrBlank()) return s
        }
        return null
    }
}
