package com.pcxx.douyindl.platform.web

/**
 * 网页嗅探的「什么是视频地址」判定。纯字符串判断，不依赖 WebView，方便单测 / 探针复刻。
 */
object WebSniff {

    /** 直接可下的视频文件后缀（按优先级） */
    private val FILE_EXTS = listOf(".mp4", ".m4v", ".mov", ".webm", ".flv", ".mkv")

    /**
     * 归类：
     *   - `"hls"`  → m3u8 播放列表（要下载分片再拼）
     *   - `"file"` → 单个视频文件
     *   - null     → 不是视频地址（图片 / js / css / ts 分片 / 其它）
     */
    fun kindOf(url: String): String? {
        val lower = url.lowercase()
        if (lower.startsWith("blob:") || lower.startsWith("data:")) return null
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val path = lower.substringBefore('?').substringBefore('#')
        if (path.endsWith(".m3u8")) return "hls"
        if (lower.contains(".m3u8")) return "hls"
        for (e in FILE_EXTS) if (path.endsWith(e)) return "file"
        return null
    }

    /** 直接文件的扩展名（不带点） */
    fun extOf(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        for (e in FILE_EXTS) if (path.endsWith(e)) return e.substring(1)
        return "mp4"
    }

    /** 通用网页作品的 id：URL 哈希（同一条链接去重、同名文件用） */
    fun idOf(url: String): String = url.hashCode().toUInt().toString(16)
}
