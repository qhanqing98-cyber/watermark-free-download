package com.pcxx.douyindl.platform.weibo

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.LinkResolver
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * 微博链接解析。
 *
 * 支持的形态（实测 2026-11）：
 *   - `https://weibo.com/{uid}/{mblogid}`（网页版 / App 分享都是这个）
 *   - `https://m.weibo.cn/detail/{id}`、`https://m.weibo.cn/status/{id}`
 *   - `https://weibo.cn/status/{id}`
 *   - `https://t.cn/xxxxx`（短链，跟随 302 后再取 id）
 *
 * id 用 **mblogid（base62，如 `RtKyJcjmT`）或数字 mid** 都行，
 * 下游接口 `m.weibo.cn/statuses/show?id=…` 两种都认（实测）。
 */
class WeiboLinkResolver : LinkResolver {

    override val platform: Platform = Platform.WEIBO

    private val hosts = listOf("weibo.com", "m.weibo.cn", "weibo.cn", "t.cn")

    /** 从完整 URL 里抠 id 的规则，按可靠性排序 */
    private val patterns = listOf(
        Regex("/status/([A-Za-z0-9]{6,})"),
        Regex("/detail/([A-Za-z0-9]{6,})"),
        // weibo.com/{uid}/{mblogid}：uid 是纯数字，第二段是 base62
        Regex("^https?://(?:www\\.)?weibo\\.com/\\d+/([A-Za-z0-9]{6,})"),
        Regex("[?&]mblogid=([A-Za-z0-9]{6,})"),
        Regex("[?&]mid=([A-Za-z0-9]{6,})"),
    )

    override fun matches(text: String): Boolean = hosts.any { text.contains(it) }

    override fun extractUrls(text: String): List<String> {
        val found = Urls.extract(text).filter { u -> hosts.any { u.contains(it) } }
        if (found.isNotEmpty()) return found
        return Urls.extractBare(text, Regex("t\\.cn/[A-Za-z0-9]+"))
    }

    override suspend fun resolve(url: String): ResolvedLink? = withContext(Dispatchers.IO) {
        val clean = url.substringBefore('#')
        idFromUrl(clean)?.let { id ->
            return@withContext ResolvedLink(platform, id, "https://m.weibo.cn/detail/$id")
        }
        // t.cn 短链 / 需要跳转的形态
        val finalUrl = follow(clean) ?: return@withContext null
        val id = idFromUrl(finalUrl) ?: run {
            Diag.log("LINK", "微博：跳转后仍找不到 id ${finalUrl.take(90)}")
            return@withContext null
        }
        Diag.log("LINK", "微博 id=$id（短链跳转到 ${finalUrl.take(70)}）")
        ResolvedLink(platform, id, "https://m.weibo.cn/detail/$id")
    }

    private fun idFromUrl(url: String): String? {
        for (p in patterns) {
            p.find(url)?.let { return it.groupValues[1] }
        }
        return null
    }

    private fun follow(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA_MOBILE)
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            .build()
        Http.page.newCall(req).execute().use { resp -> resp.request.url.toString() }
    } catch (e: Exception) {
        Diag.log("LINK", "微博短链跟随失败: ${e.message}")
        null
    }
}
