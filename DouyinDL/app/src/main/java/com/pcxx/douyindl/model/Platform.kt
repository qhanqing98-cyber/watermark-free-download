package com.pcxx.douyindl.model

/**
 * 支持的平台。
 *
 * 新增平台只需：在枚举里加一项 + 在 platform/ 下补 `XxxLinkResolver` / `XxxParser`，
 * 再到 [com.pcxx.douyindl.platform.Platforms] 注册，UI 层不用改。
 *
 * @param id      内部标识，也会写进日志
 * @param label   界面展示名
 * @param album   相册子目录名（保存位置：Pictures|Movies/<album>）
 * @param referer 下载 / 预览媒体时必带的 Referer（不带会被 CDN 403）
 */
enum class Platform(
    val id: String,
    val label: String,
    val album: String,
    val referer: String,
) {
    DOUYIN("douyin", "抖音", "抖音下载", "https://www.douyin.com/"),
    XHS("xhs", "小红书", "小红书下载", "https://www.xiaohongshu.com/"),
    WECHAT("wechat", "公众号", "公众号下载", "https://mp.weixin.qq.com/"),
    WEIBO("weibo", "微博", "微博下载", "https://weibo.com/"),
    ZHIHU("zhihu", "知乎", "知乎下载", "https://www.zhihu.com/"),
    /** 通用网页视频嗅探（兜底）：任意网页链接 → WebView 嗅探 → 拿到的地址自带 Referer */
    WEB("web", "网页", "网页下载", "");

    companion object {
        /**
         * 按媒体 CDN 域名反查预览图应带的 Referer（Coil 拦截器用）。
         * 抖音 / 小红书图片 CDN 需要；其它域名返回 null（不额外加 Referer）。
         */
        fun refererForHost(host: String): String? = when {
            host.contains("douyin") || host.contains("amemv") || host.contains("byteimg") -> DOUYIN.referer
            host.contains("xhscdn") || host.contains("xiaohongshu") || host.contains("xhslink") -> XHS.referer
            else -> null
        }
    }
}
