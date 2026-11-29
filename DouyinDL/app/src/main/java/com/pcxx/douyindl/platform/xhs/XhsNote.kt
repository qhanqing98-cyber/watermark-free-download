package com.pcxx.douyindl.platform.xhs

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import org.json.JSONArray
import org.json.JSONObject

/**
 * 小红书 note JSON → [MediaPost]。
 *
 * 数据来源：笔记页 HTML 里的 `window.__INITIAL_STATE__`，路径为
 * `noteData.data.noteData`（实测 2026-11，两条真实笔记）。
 *
 * 实测结论：
 *   - 原图地址 = `https://sns-img-bd.xhscdn.com/{fileId}`，尺寸等于笔记里记录的 width/height，
 *     比页面里的 `!h5_1080jpg` 版本大 **3 倍**（816KB vs 279KB），且**无平台水印**
 *   - `url` 字段里的 `!h5_1080jpg` 后缀是压缩变体；把 `!` 后缀直接删掉会 403（签名绑定），
 *     所以要用 fileId 重新拼原图地址，而不是裁剪原 URL
 *   - 图片下载**不需要** Referer，但带上无妨
 *
 * 未实测：视频笔记、实况照片（缺样本，字段按公开结构实现，等拿到链接再收口）。
 */
object XhsNote {

    private const val HOST_ORIGIN = "https://sns-img-bd.xhscdn.com"
    private const val HOST_ORIGIN_ALT = "https://sns-img-qc.xhscdn.com"
    private const val HOST_VIDEO = "https://sns-video-bd.xhscdn.com"

    /** 从整页 HTML 里解析 */
    fun parseFromHtml(html: String, noteId: String): MediaPost? {
        val state = com.pcxx.douyindl.core.PageJson.extractInitialState(html)
        if (state == null) {
            Diag.log("PARSE", "小红书页面里没有 __INITIAL_STATE__（可能被拦到登录页 / 404）")
            return null
        }
        return parseState(state, noteId)
    }

    /** 从 `__INITIAL_STATE__` 的 JSON 文本里解析 */
    fun parseState(stateJson: String, noteId: String): MediaPost? = try {
        val root = JSONObject(stateJson)
        val data = root.optJSONObject("noteData")?.optJSONObject("data")
        val note = data?.optJSONObject("noteData")
        if (note == null) {
            Diag.log("PARSE", "小红书 state 里没有 noteData.data.noteData")
            null
        } else {
            toPost(note, noteId, stateJson)
        }
    } catch (e: Exception) {
        Diag.log("PARSE", "小红书 JSON 解析异常: ${e.message}")
        null
    }

    private fun toPost(note: JSONObject, noteId: String, raw: String): MediaPost? {
        val id = note.optString("noteId").ifBlank { noteId }
        val title = note.optString("title")
        val desc = note.optString("desc")
        val user = note.optJSONObject("user")
        val author = user?.let {
            listOf("nickName", "nickname", "name")
                .map { k -> it.optString(k) }
                .firstOrNull { s -> s.isNotBlank() }
        }.orEmpty()
        val avatar = user?.optString("avatar").orEmpty()

        val items = mutableListOf<MediaItem>()

        // ---- 图片 ----
        val imageList = note.optJSONArray("imageList")
        if (imageList != null && imageList.length() > 0) {
            Diag.log("IMG", "小红书共 ${imageList.length()} 张")
            for (i in 0 until imageList.length()) {
                val img = imageList.optJSONObject(i) ?: continue
                val fileId = img.optString("fileId")
                val h5 = img.optString("url")
                val infoUrls = infoListUrls(img.optJSONArray("infoList"))
                val original = if (fileId.isNotBlank()) "$HOST_ORIGIN/$fileId" else ""
                val primary = original.ifBlank { h5.ifBlank { infoUrls.firstOrNull().orEmpty() } }
                if (primary.isBlank()) continue

                val candidates = LinkedHashSet<String>()
                if (fileId.isNotBlank()) candidates.add("$HOST_ORIGIN_ALT/$fileId")
                candidates.addAll(infoUrls)
                if (h5.isNotBlank()) candidates.add(h5)

                if (i == 0) {
                    Diag.log("IMG", "原图 = ${primary.take(110)}")
                    Diag.log("IMG", "记录尺寸 = ${img.optInt("width")}x${img.optInt("height")}")
                }

                items.add(
                    MediaItem(
                        kind = MediaKind.IMAGE,
                        url = primary,
                        candidates = candidates.filter { it != primary },
                        width = img.optInt("width"),
                        height = img.optInt("height"),
                        ext = "jpg",
                        liveUrl = livePhotoUrl(img),
                    )
                )
            }
        }

        // ---- 视频（未实测，缺视频样本）----
        val video = note.optJSONObject("video")
        var coverFromVideo = ""
        if (video != null) {
            val urls = mutableListOf<String>()

            // 1) masterUrl（web 端播放地址），按码率降序
            val stream = video.optJSONObject("media")?.optJSONObject("stream")
            if (stream != null) {
                for (codec in listOf("h264", "h265", "av1")) {
                    val arr = stream.optJSONArray(codec) ?: continue
                    val entries = (0 until arr.length())
                        .mapNotNull { arr.optJSONObject(it) }
                        .sortedByDescending { it.optInt("avgBitrate") }
                    for (e in entries) {
                        val master = e.optString("masterUrl")
                        if (master.isNotBlank()) urls.add(master)
                        val backup = e.optJSONArray("backupUrls")
                        if (backup != null) {
                            for (b in 0 until backup.length()) {
                                val u = backup.optString(b)
                                if (u.isNotBlank()) urls.add(u)
                            }
                        }
                    }
                }
            }

            // 2) 原始码流 key（更干净，但未实测可用性，放候选末尾）
            val originKey = video.optJSONObject("consumer")?.optString("originVideoKey").orEmpty()
            if (originKey.isNotBlank()) urls.add("$HOST_VIDEO/$originKey")

            val distinct = urls.distinct()
            if (distinct.isNotEmpty()) {
                items.add(
                    MediaItem(
                        kind = MediaKind.VIDEO,
                        url = distinct.first(),
                        candidates = distinct.drop(1),
                        ext = "mp4",
                    )
                )
                Diag.log("VID", "小红书视频候选=${distinct.size}（该链路未实测）")
            } else {
                Diag.log("VID", "小红书笔记有 video 字段但没有取到地址")
            }

            val frame = video.optJSONObject("image")?.optString("firstFrameFileid").orEmpty()
            if (frame.isNotBlank()) coverFromVideo = "$HOST_ORIGIN/$frame"
        }

        // ---- 封面 ----
        val coverFileId = note.optJSONObject("cover")?.optString("fileId").orEmpty()
        val cover = coverFromVideo.ifBlank {
            if (coverFileId.isNotBlank()) "$HOST_ORIGIN/$coverFileId" else ""
        }

        return MediaPost(
            platform = Platform.XHS,
            id = id,
            title = title,
            desc = desc,
            author = author,
            authorAvatar = avatar,
            cover = cover,
            items = items,
            rawJson = raw,
        )
    }

    /** infoList 里各场景的 URL（H5_DTL 是详情大图，H5_PRV 是预览小图），按 DTL 优先排序 */
    private fun infoListUrls(arr: JSONArray?): List<String> {
        if (arr == null || arr.length() == 0) return emptyList()
        val entries = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        val sorted = entries.sortedByDescending {
            when (it.optString("imageScene")) {
                "H5_DTL" -> 2
                "H5_PRV" -> 1
                else -> 0
            }
        }
        return sorted.mapNotNull { e -> e.optString("url").takeIf { s -> s.isNotBlank() } }
    }

    /** 实况照片的动态部分（未实测，字段按公开结构实现） */
    private fun livePhotoUrl(img: JSONObject): String {
        if (!img.optBoolean("livePhoto")) return ""
        val stream = img.optJSONObject("stream") ?: return ""
        val h264 = stream.optJSONArray("h264") ?: return ""
        val first = h264.optJSONObject(0) ?: return ""
        return first.optString("masterUrl")
    }
}
