package com.pcxx.douyindl.platform.web

import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.LinkResolver
import com.pcxx.douyindl.platform.ResolvedLink

/**
 * 通用「网页视频」链接解析：**兜底**——前面所有平台都没认领的 http(s) 链接都归它。
 *
 * 真正的分派在 [com.pcxx.douyindl.platform.Platforms.resolveAll]：先让抖音 / 小红书 / 公众号 /
 * 微博 / 知乎的专属解析器认领 URL，剩下的才进这里（所以抖音链接不会被当成网页去嗅探）。
 *
 * id 用 URL 的哈希（同一条链接去重、同名文件用）；pageUrl 原样保留（嗅探时 WebView 打开的就是它）。
 */
class WebSniffResolver : LinkResolver {

    override val platform: Platform = Platform.WEB

    override fun matches(text: String): Boolean = Urls.extract(text).isNotEmpty()

    override fun extractUrls(text: String): List<String> = Urls.extract(text)

    override suspend fun resolve(url: String): ResolvedLink? {
        val clean = Urls.preferHttps(url.substringBefore('#'))
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return null
        return ResolvedLink(platform, idOf(clean), clean)
    }

    private fun idOf(url: String): String = url.hashCode().toUInt().toString(16)
}
