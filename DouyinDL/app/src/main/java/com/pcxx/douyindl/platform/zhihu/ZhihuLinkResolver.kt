package com.pcxx.douyindl.platform.zhihu

import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.LinkResolver
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 知乎链接解析：目前只认**专栏文章** `https://zhuanlan.zhihu.com/p/{id}`（实测 2026-12）。
 *
 * App 分享出来的文案长这样：
 * `https://zhuanlan.zhihu.com/p/2117264340617381184?share_code=R4QS06o84hwi&utm_psn=…`
 * —— id 就是 `/p/` 后面那串数字，查询参数（share_code / utm_psn）不参与，[ResolvedLink.pageUrl]
 * 里保留原样（和网页打开时一致）。
 *
 * 不认的形态：`www.zhihu.com/question/{qid}/answer/{aid}`（回答页，DOM 不同，没验过）、
 * `zhihu.com/people/...`（个人主页）。见到就不匹配，交给用户。
 */
class ZhihuLinkResolver : LinkResolver {

    override val platform: Platform = Platform.ZHIHU

    private val hosts = listOf("zhuanlan.zhihu.com")

    private val articlePattern = Regex("^https?://zhuanlan\\.zhihu\\.com/p/(\\d+)")

    override fun matches(text: String): Boolean = hosts.any { text.contains(it) }

    override fun extractUrls(text: String): List<String> {
        val found = Urls.extract(text).filter { u -> hosts.any { u.contains(it) } }
        if (found.isNotEmpty()) return found
        // 用户可能只贴了不带 scheme 的 `zhuanlan.zhihu.com/p/123…`
        return Urls.extractBare(text, Regex("zhuanlan\\.zhihu\\.com/p/\\d+"))
    }

    override suspend fun resolve(url: String): ResolvedLink? = withContext(Dispatchers.IO) {
        val clean = Urls.preferHttps(url.substringBefore('#'))
        val id = articlePattern.find(clean)?.groupValues?.get(1) ?: return@withContext null
        ResolvedLink(platform, id, clean)
    }
}
