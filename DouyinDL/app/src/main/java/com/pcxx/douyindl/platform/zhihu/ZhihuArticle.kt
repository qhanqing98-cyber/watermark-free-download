package com.pcxx.douyindl.platform.zhihu

import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import org.json.JSONObject

/**
 * 知乎文章正文 → [MediaPost]。
 *
 * 文本来自 WebView 里 `document.querySelector('.Post-RichTextContainer').innerText`，
 * 由 [ZhihuParser] 的 EXTRACT_JS 打包成 `{ok, title, author, text}`。
 *
 * 知乎文章**没有可下载的媒体**：`items` 恒为空，正文放在 [MediaPost.desc]，
 * 界面上 [MediaPost.isText] 为 true 时走「正文 + 复制全文」的卡片样式。
 */
object ZhihuArticle {

    /**
     * @param json EXTRACT_JS 的返回值（已 unquote 的 JSON 字符串）
     * @return 解析成功（`ok=true` 且正文非空）返回 MediaPost，否则 null
     */
    fun parse(json: String, id: String): MediaPost? = try {
        val o = JSONObject(json)
        if (!o.optBoolean("ok", false)) null
        else {
            val title = o.optString("title").trim()
            val author = o.optString("author").trim()
            val text = o.optString("text").trim()
            if (text.isBlank()) null
            else MediaPost(
                platform = Platform.ZHIHU,
                id = id,
                title = title,
                desc = text,
                author = author,
                // 没有媒体，items 留空；rawJson 存一份提取结果，诊断面板「复制原始数据」可看
                rawJson = json,
            )
        }
    } catch (e: Exception) {
        null
    }
}
