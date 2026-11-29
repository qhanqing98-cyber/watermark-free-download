package com.pcxx.douyindl.core

/** 从任意文本（分享文案 / 剪贴板）里抠 URL 的通用工具，平台无关 */
object Urls {

    private val URL_PATTERN = Regex("https?://[^\\s，,。、\"'<>）)】\\[\\]]+")

    /** 文本里出现的所有 http(s) URL，已去掉尾部标点、按出现顺序去重 */
    fun extract(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (m in URL_PATTERN.findAll(text)) {
            val u = m.value.trimEnd('.', '。', '，', ',', '!', '！', '?', '？', '；', ';')
            if (u.length > 8) out.add(u)
        }
        return out.toList()
    }

    /** 用户可能只贴了不带 scheme 的域名（如 `v.douyin.com/xxx`），补一个 */
    fun extractBare(text: String, hostPattern: Regex): List<String> {
        val out = LinkedHashSet<String>()
        for (m in hostPattern.findAll(text)) out.add("https://" + m.value)
        return out.toList()
    }

    /**
     * 把 `http://` 升级成 `https://`。
     *
     * ★ Android 9+ 默认禁止明文流量，而本项目 `network_security_config.xml` 的
     * base-config 是 `cleartextTrafficPermitted="false"`——**它比 manifest 里的
     * usesCleartextTraffic 优先级更高**。公众号图集的原图地址（`http://320.wxapp.tc.qq.com/...`）
     * 和小红书 `imageList[].url`、公众号头像是 http 的，直接用会下载失败。
     * 实测这些域名都支持 https（2026-11），所以统一升级。
     */
    fun preferHttps(url: String): String =
        if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url
}
