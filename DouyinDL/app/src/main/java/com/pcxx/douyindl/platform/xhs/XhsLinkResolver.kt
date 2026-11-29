package com.pcxx.douyindl.platform.xhs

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
 * 小红书链接解析。
 *
 * 实测要点（docs/PITFALLS.md 第 16、17 条）：
 *   - 分享短链有**两个域名**：`xhslink.com` 和 `xhslink.cn`，都要认（iOS 版 App 给的是 .cn）
 *   - 短链 302 后得到 `/discovery/item/{noteId}?xsec_token=…`，
 *     ★ `xsec_token` 是访问笔记页的必要参数，必须原样保留；去掉会 302 到 /404/sec_…
 *   - 跟随短链必须用**移动端 UA**，PC UA 会被带到 /login
 */
class XhsLinkResolver : LinkResolver {

    override val platform: Platform = Platform.XHS

    private val hosts = listOf("xiaohongshu.com", "xhslink.com", "xhslink.cn")

    private val idPatterns = listOf(
        Regex("/explore/([0-9a-f]{24})"),
        Regex("/discovery/item/([0-9a-f]{24})"),
        Regex("/item/([0-9a-f]{24})"),
        Regex("/note/([0-9a-f]{24})"),
    )

    override fun matches(text: String): Boolean = hosts.any { text.contains(it) }

    override fun extractUrls(text: String): List<String> {
        val found = Urls.extract(text).filter { u -> hosts.any { u.contains(it) } }
        if (found.isNotEmpty()) return found
        return Urls.extractBare(text, Regex("xhslink\\.(?:cn|com)/[A-Za-z0-9_\\-]+/?"))
    }

    override suspend fun resolve(url: String): ResolvedLink? = withContext(Dispatchers.IO) {
        val directId = idFromUrl(url)
        // 已经是完整笔记页且带着 token：直接用，不浪费一次请求
        if (directId != null && url.contains("xsec_token=")) {
            return@withContext ResolvedLink(platform, directId, url)
        }

        val finalUrl = follow(url) ?: url
        val id = idFromUrl(finalUrl) ?: directId ?: run {
            Diag.log("LINK", "小红书：URL 里找不到 noteId ${finalUrl.take(90)}")
            return@withContext null
        }
        if (!finalUrl.contains("xsec_token=")) {
            Diag.log("LINK", "小红书：最终地址缺少 xsec_token，页面可能返回 404")
        }
        ResolvedLink(platform, id, finalUrl)
    }

    private fun idFromUrl(url: String): String? {
        for (p in idPatterns) {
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
        Diag.log("LINK", "小红书短链跟随失败: ${e.message}")
        null
    }
}
