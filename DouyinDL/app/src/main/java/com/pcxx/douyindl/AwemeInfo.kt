package com.pcxx.douyindl

import org.json.JSONObject
import java.io.Serializable

/** 解析结果 */
data class AwemeInfo(
    val awemeId: String,
    val type: Int,              // 68 = 图文, 其他 = 视频
    val desc: String,
    val author: String,
    val authorAvatar: String,
    val cover: String,
    val images: List<String>,   // 无水印图片
    val videoUrl: String,       // 无水印视频
    val videoCandidates: List<String>,
    val musicUrl: String,
) : Serializable {

    val isImage: Boolean get() = images.isNotEmpty() || type == 68

    companion object {

        /**
         * 图片 URL 清洗。
         *
         * 这里**不改写** URL 里的 tplv 处理参数。
         * 抖音图片 CDN（douyinpic）的 x-signature 是对完整路径签名的，
         * 强行把 `~tplv-xxx:q75.webp` 换成别的参数会让签名失配，下载直接 403。
         * 挑源的工作交给 [pickClean]：只负责在多个变体里选出不带 watermark=1 的那条。
         */
        fun cleanImageUrl(raw: String): String = raw.trim()

        /**
         * 从抖音 detail JSON 中抽取信息。
         * 兼容 aweme_detail / aweme_details[0] 两种外层结构。
         */
        fun parse(json: String): AwemeInfo? {
            return try {
                val root = JSONObject(json)
                val d = when {
                    root.optJSONObject("aweme_detail") != null -> root.getJSONObject("aweme_detail")
                    (root.optJSONArray("aweme_details")?.length() ?: 0) > 0 ->
                        root.getJSONArray("aweme_details").getJSONObject(0)
                    else -> return null
                }
                val info = parseDetail(d)
                // 既没有图片也没有视频地址 -> 不是有效作品数据，返回 null 让上层继续等待
                if (info.images.isEmpty() && info.videoUrl.isBlank()) null else info
            } catch (e: Exception) {
                null
            }
        }

        private fun parseDetail(d: JSONObject): AwemeInfo {
            val id = d.optString("aweme_id")
            val desc = d.optString("desc")
            val author = d.optJSONObject("author")
            val nickname = author?.optString("nickname") ?: ""
            val avatar = author?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.optString(0) ?: ""

            // ---- 图片 ----
            // ★ 规律与视频一致：url_list 是页面「展示用图」，不带平台水印；
            //   download_url_list 是 App 内「保存到相册」用的图，抖音会预先叠加平台水印。
            //   并且两个数组里都可能混入 URL 带 watermark=1 参数的变体，必须优先挑出干净的。
            val images = mutableListOf<String>()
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
                    val url = if (!ul.isNullOrBlank()) ul else dl
                    if (!url.isNullOrBlank()) images.add(cleanImageUrl(url))
                }
            }

            // ---- 视频 ----
            var videoUrl = ""
            val candidates = mutableListOf<String>()
            val video = d.optJSONObject("video")
            if (video != null) {
                // ★ 实测结论（2026-09，本机抽帧比对）：
                //   video.play_addr       → 画面干净，无水印
                //   video.download_addr   → 左上角带「抖音 logo + 抖音号 + 昵称」水印
                //   所以候选里**只放 play_addr 系**，绝不使用 download_addr。
                val pa = pickClean(video.optJSONObject("play_addr")?.optJSONArray("url_list"))
                if (!pa.isNullOrBlank()) candidates.add(noWatermark(pa))

                val pa264 = pickClean(video.optJSONObject("play_addr_h264")?.optJSONArray("url_list"))
                if (!pa264.isNullOrBlank()) candidates.add(noWatermark(pa264))

                // 各档码率的 play_addr，按码率降序（画质优先）
                val br = video.optJSONArray("bit_rate")
                if (br != null) {
                    val rates = (0 until br.length())
                        .mapNotNull { br.optJSONObject(it) }
                        .sortedByDescending { it.optInt("bit_rate") }
                    for (r in rates) {
                        val u = pickClean(r.optJSONObject("play_addr")?.optJSONArray("url_list"))
                        if (!u.isNullOrBlank()) candidates.add(noWatermark(u))
                    }
                }

                videoUrl = candidates.firstOrNull().orEmpty()
                Diag.log("VID", "has_watermark=${video.optBoolean("has_watermark")} 候选=${candidates.size}")
                Diag.log("VID", "选中 = ${videoUrl.take(110)}")
            }

            val cover = firstOf(video?.optJSONObject("cover")?.optJSONArray("url_list"))
                ?: firstOf(video?.optJSONObject("origin_cover")?.optJSONArray("url_list"))
                ?: ""

            val music = firstOf(d.optJSONObject("music")?.optJSONObject("play_url")?.optJSONArray("url_list")).orEmpty()

            return AwemeInfo(
                awemeId = id, type = d.optInt("aweme_type"), desc = desc,
                author = nickname, authorAvatar = avatar, cover = cover,
                images = images.distinct(), videoUrl = videoUrl,
                videoCandidates = candidates.distinct(), musicUrl = music,
            )
        }

        /**
         * playwm（带水印）-> play（无水印）。
         * ★ 只替换路径段，避免误伤 URL 里其它位置出现的 "playwm" 字样而破坏签名。
         */
        fun noWatermark(url: String): String = url.replace("/playwm/", "/play/")

        /**
         * 从一个 URL 数组里挑出优先「不带 watermark=1」的地址。
         * 抖音会把同一张图 / 同一个视频以多个变体放进同一个数组，
         * 其中可能混入带 `watermark=1` 参数的带水印版本（实测 download_addr 的第 3 条就是）。
         */
        private fun pickClean(arr: org.json.JSONArray?): String? {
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

        private fun firstOf(arr: org.json.JSONArray?): String? {
            if (arr == null || arr.length() == 0) return null
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (!s.isNullOrBlank()) return s
            }
            return null
        }
    }
}
