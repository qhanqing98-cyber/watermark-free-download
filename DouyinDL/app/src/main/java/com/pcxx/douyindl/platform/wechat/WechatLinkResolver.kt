package com.pcxx.douyindl.platform.wechat

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.LinkResolver
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 微信公众号文章链接解析。
 *
 * 支持两种形态（都是公开文章，不需要登录）：
 *   - `https://mp.weixin.qq.com/s/{短token}`（App 里「复制链接」给的就是这个）
 *   - `https://mp.weixin.qq.com/s?__biz=…&mid=…&idx=…&sn=…`（网页版复制的长链接）
 *
 * 不需要跟随短链，也不需要 cookie；但**必须带任意一个正常 UA**，
 * 不带 UA 会被判「环境异常」（实测，见 docs/PITFALLS.md 第 20 条）。
 */
class WechatLinkResolver : LinkResolver {

    override val platform: Platform = Platform.WECHAT

    private val hosts = listOf("mp.weixin.qq.com")

    override fun matches(text: String): Boolean = hosts.any { text.contains(it) }

    override fun extractUrls(text: String): List<String> =
        Urls.extract(text).filter { u -> hosts.any { u.contains(it) } }

    override suspend fun resolve(url: String): ResolvedLink? = withContext(Dispatchers.IO) {
        val clean = url.substringBefore('#')
        val token = TOKEN.find(clean)?.groupValues?.getOrNull(1)
        val sn = SN.find(clean)?.groupValues?.getOrNull(1)
        val id = token ?: sn ?: clean.hashCode().toString(16)
        if (token == null && sn == null) {
            Diag.log("LINK", "公众号：URL 里没有 /s/{token} 或 sn，用 hash 兜底 id=$id")
        }
        Diag.log("LINK", "公众号 id=$id")
        ResolvedLink(platform, id, clean)
    }

    private companion object {
        val TOKEN = Regex("/s/([A-Za-z0-9_\\-]{6,})")
        val SN = Regex("[?&]sn=([0-9a-f]{16,})")
    }
}
