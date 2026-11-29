package com.pcxx.douyindl.platform

import android.view.ViewGroup
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform

/**
 * 解析过程中平台实现可用的「宿主能力」。
 *
 * - [container]：界面上的 WebView 宿主容器。抖音必须有它（注入 hook），
 *   小红书只在纯 HTTP 失败时才用（兜底）。
 * - [onNeedVerify]：遇到人类检测 / 安全验证，请求界面把网页露出来让用户手动处理。
 * - [onProgress]：给界面推进度文案（如「改用网页兜底…」）。
 */
class ParseEnv(
    val container: ViewGroup?,
    val onNeedVerify: (String) -> Unit = {},
    val onProgress: (String) -> Unit = {},
)

/**
 * 平台解析器：吃 [ResolvedLink]，吐 [MediaPost]。
 *
 * 契约：
 *   - 返回 null 表示「本轮没解析出东西」，调用方负责提示与重试，不需要抛异常。
 *   - 实现自己决定用纯 HTTP 还是 WebView，调用方不关心。
 */
interface PostParser {

    val platform: Platform

    suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost?
}
