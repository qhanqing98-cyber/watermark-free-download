package com.pcxx.douyindl.platform.wechat

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.ParseEnv
import com.pcxx.douyindl.platform.PostParser
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 公众号解析器：**纯 HTTP**，不需要 WebView、不要 cookie、不要签名。
 *
 * 页面里是服务端渲染好的 HTML，正文图片地址直接在 `data-src` 里，
 * 所以这条链路比抖音（要注入算签名）和小红书（要内嵌 state）都简单。
 *
 * 没有做 WebView 兜底：公众号页面不需要 JS 渲染，HTTP 拿不到就说明链接失效 /
 * 文章被删 / 需要登录，兜底也救不了，不如直接把原因打进日志。
 */
class WechatParser : PostParser {

    override val platform: Platform = Platform.WECHAT

    override suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost? {
        if (link.pageUrl.isBlank()) {
            Diag.log("ERROR", "公众号：pageUrl 为空")
            return null
        }
        val html = withContext(Dispatchers.IO) {
            Http.getText(
                url = link.pageUrl,
                ua = Http.UA_MOBILE,                  // 不带 UA 会被判「环境异常」
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "zh-CN,zh;q=0.9",
                ),
            )
        } ?: return null
        Diag.log("STEP", "公众号 HTML ${html.length} 字符")
        if (SUSPEND_MARKERS.any { html.contains(it) }) {
            Diag.log("PARSE", "公众号：页面是提示页（文章被删 / 需在微信内打开 / 环境异常）")
            return null
        }
        return WechatArticle.parse(html, link.id)
    }

    private companion object {
        val SUSPEND_MARKERS = listOf(
            "该内容已被发布者删除",
            "此内容因违规无法查看",
            "请在微信客户端打开链接",
            "环境异常",
            "此帐号已被屏蔽",
        )
    }
}
