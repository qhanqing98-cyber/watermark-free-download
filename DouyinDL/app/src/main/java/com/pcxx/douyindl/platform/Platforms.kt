package com.pcxx.douyindl.platform

import android.view.ViewGroup
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.douyin.DouyinLinkResolver
import com.pcxx.douyindl.platform.douyin.DouyinWebParser
import com.pcxx.douyindl.platform.xhs.XhsHtmlParser
import com.pcxx.douyindl.platform.xhs.XhsLinkResolver
import com.pcxx.douyindl.platform.wechat.WechatLinkResolver
import com.pcxx.douyindl.platform.wechat.WechatParser
import com.pcxx.douyindl.platform.weibo.WeiboLinkResolver
import com.pcxx.douyindl.platform.weibo.WeiboParser
import com.pcxx.douyindl.platform.web.WebSniffParser
import com.pcxx.douyindl.platform.web.WebSniffResolver
import com.pcxx.douyindl.platform.zhihu.ZhihuLinkResolver
import com.pcxx.douyindl.platform.zhihu.ZhihuParser
import com.pcxx.douyindl.core.Urls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 平台注册表 —— 唯一需要改动的地方，用来接入新平台。
 *
 * 加一个平台：
 *   1. model/Platform.kt 加枚举项
 *   2. platform/<name>/ 下实现 [LinkResolver] 与 [PostParser]
 *   3. 在 [resolvers] / [parsers] 各加一行
 */
object Platforms {

    private val resolvers: List<LinkResolver> = listOf(
        DouyinLinkResolver(),
        XhsLinkResolver(),
        WechatLinkResolver(),
        WeiboLinkResolver(),
        ZhihuLinkResolver(),
        WebSniffResolver(), // 兜底：必须放最后，只接前面没人认领的链接
    )

    private val parsers: Map<Platform, PostParser> = mapOf(
        Platform.DOUYIN to DouyinWebParser(),
        Platform.XHS to XhsHtmlParser(),
        Platform.WECHAT to WechatParser(),
        Platform.WEIBO to WeiboParser(),
        Platform.ZHIHU to ZhihuParser(),
        Platform.WEB to WebSniffParser(),
    )

    fun parserFor(platform: Platform): PostParser? = parsers[platform]

    /**
     * 文本里是否可能包含已知平台链接（自动读剪贴板用）。
     * 不含通用网页兜底，避免剪贴板里任何 http 链接都触发自动粘贴。
     */
    fun looksLikeSupported(text: String): Boolean =
        resolvers.any { it.platform != Platform.WEB && it.matches(text) }

    /**
     * 从一段文本里解析出所有可处理的作品。
     *
     * - 支持一次粘贴多条链接（含混合平台），按「平台:id」去重
     * - 单条失败不影响其它条，失败原因写日志
     * - 平台专属解析器先认领；**剩下的 http(s) 链接**才交给兜底的通用网页嗅探（[Platform.WEB]）
     */
    suspend fun resolveAll(text: String): List<ResolvedLink> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, ResolvedLink>()
        val claimed = HashSet<String>()

        // 1) 平台专属解析器（除通用网页嗅探外）
        for (resolver in resolvers) {
            if (resolver.platform == Platform.WEB) continue
            if (!resolver.matches(text)) continue
            val urls = resolver.extractUrls(text)
            if (urls.isEmpty()) {
                Diag.log("LINK", "${resolver.platform.label}：文本里没找到可用的 URL")
                continue
            }
            for (u in urls) {
                claimed.add(u)
                val link = runCatching { resolver.resolve(u) }.getOrNull()
                if (link == null) {
                    Diag.log("LINK", "${resolver.platform.label}：解析失败 ${u.take(90)}")
                    continue
                }
                val key = link.platform.id + ":" + link.id
                if (out.containsKey(key)) continue
                Diag.log("LINK", "${link.platform.label} id=${link.id}")
                out[key] = link
            }
        }

        // 2) 通用网页嗅探兜底：只接前面没人认领的链接
        val generic = resolvers.firstOrNull { it.platform == Platform.WEB }
        if (generic != null) {
            for (u in Urls.extract(text)) {
                if (u in claimed) continue
                val clean = u.substringBefore('#')
                val link = runCatching { generic.resolve(clean) }.getOrNull() ?: continue
                val key = link.platform.id + ":" + link.id
                if (out.containsKey(key)) continue
                Diag.log("LINK", "${link.platform.label}（通用嗅探） ${u.take(80)}")
                out[key] = link
            }
        }
        out.values.toList()
    }

    /**
     * 逐条解析，每解析出一条就回调一次（界面可以边解析边展示）。
     */
    suspend fun parseAll(
        links: List<ResolvedLink>,
        container: ViewGroup?,
        onProgress: (index: Int, total: Int, link: ResolvedLink) -> Unit,
        onNeedVerify: (String) -> Unit,
        onPost: suspend (MediaPost) -> Unit,
    ): Int {
        var ok = 0
        links.forEachIndexed { index, link ->
            onProgress(index, links.size, link)
            val parser = parserFor(link.platform)
            if (parser == null) {
                Diag.log("PARSE", "${link.platform.label}：没有注册解析器")
                return@forEachIndexed
            }
            val env = ParseEnv(
                container = container,
                onNeedVerify = onNeedVerify,
                onProgress = { msg -> Diag.log("PROGRESS", msg) },
            )
            val post = runCatching { parser.parse(link, env) }.getOrElse { e ->
                Diag.log("ERROR", "${link.platform.label} 解析异常: ${e.message}")
                null
            }
            if (post != null) {
                ok++
                Diag.log("RESULT", "${link.platform.label} ${post.id} 成功：图 ${post.images.size} / 视频 ${post.videos.size}")
                onPost(post)
            } else {
                Diag.log("RESULT", "${link.platform.label} ${link.id} 解析失败")
            }
        }
        return ok
    }
}
