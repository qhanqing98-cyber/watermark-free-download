package com.pcxx.douyindl.platform.douyin

import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.LinkResolver
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 抖音链接解析：
 *  1. 从分享文案里抠出 URL
 *  2. 短链（v.douyin.com/xxx）跟随 302 重定向，拿到最终地址里的 aweme_id
 *  3. 直接是长链（/video/{id}、/note/{id}、?modal_id={id}）时直接取 id
 */
class DouyinLinkResolver : LinkResolver {

    override val platform: Platform = Platform.DOUYIN

    private val hosts = listOf("douyin.com", "iesdouyin.com")

    private val idPatterns = listOf(
        Regex("/video/(\\d{15,})"),
        Regex("/note/(\\d{15,})"),
        Regex("/share/video/(\\d{15,})"),
        Regex("/share/note/(\\d{15,})"),
        Regex("[?&]modal_id=(\\d{15,})"),
        Regex("[?&]aweme_id=(\\d{15,})"),
    )

    override fun matches(text: String): Boolean = hosts.any { text.contains(it) }

    override fun extractUrls(text: String): List<String> {
        val found = Urls.extract(text).filter { u -> hosts.any { u.contains(it) } }
        if (found.isNotEmpty()) return found
        // 只贴了 v.douyin.com/xxx（无 scheme）
        return Urls.extractBare(text, Regex("v\\.douyin\\.com/[A-Za-z0-9_\\-]+/?"))
    }

    override suspend fun resolve(url: String): ResolvedLink? = withContext(Dispatchers.IO) {
        idFromUrl(url)?.let { id ->
            return@withContext ResolvedLink(platform, id, "https://www.douyin.com/video/$id")
        }
        val finalUrl = Http.follow(url) ?: return@withContext null
        val id = idFromUrl(finalUrl) ?: return@withContext null
        ResolvedLink(platform, id, "https://www.douyin.com/video/$id")
    }

    private fun idFromUrl(url: String): String? {
        for (p in idPatterns) {
            p.find(url)?.let { return it.groupValues[1] }
        }
        return null
    }
}
