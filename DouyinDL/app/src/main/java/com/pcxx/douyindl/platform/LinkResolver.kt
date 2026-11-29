package com.pcxx.douyindl.platform

import com.pcxx.douyindl.model.Platform

/**
 * 链接解析结果。
 *
 * @param id      作品 id（抖音 aweme_id / 小红书 noteId）
 * @param pageUrl 解析时该打开的页面地址。
 *                ★ 小红书必须原样保留分享链接里的 `xsec_token`，否则页面 302 到 /404/sec_…（实测）
 */
data class ResolvedLink(
    val platform: Platform,
    val id: String,
    val pageUrl: String,
)

/**
 * 平台链接解析器：负责「这段文本里有没有我的链接」+「把短链跟随成带 id 的页面地址」。
 * 实现必须是幂等、无 UI 依赖的。
 */
interface LinkResolver {

    val platform: Platform

    /** 文本里是否可能包含本平台的链接（只做便宜的字符串判断） */
    fun matches(text: String): Boolean

    /** 从文本里提取本平台的候选 URL（按出现顺序） */
    fun extractUrls(text: String): List<String>

    /** 跟随短链、取出作品 id；失败返回 null。IO 自行切线程。 */
    suspend fun resolve(url: String): ResolvedLink?
}
