package com.pcxx.douyindl.model

/** 媒体类型 */
enum class MediaKind { IMAGE, VIDEO }

/**
 * 单个可下载媒体。
 *
 * @param url        首选地址（已是无水印 / 原图）
 * @param candidates 备用地址，按优先级排列；[url] 失败时依次重试
 * @param ext        期望扩展名提示（空 = 按响应 Content-Type 决定）
 * @param liveUrl    小红书实况照片的动态部分（真机实测可用 2026-11-29；动态部分能否在相册按实况播放未单独验证）
 */
data class MediaItem(
    val kind: MediaKind,
    val url: String,
    val candidates: List<String> = emptyList(),
    val width: Int = 0,
    val height: Int = 0,
    val ext: String = "",
    val liveUrl: String = "",
    /** 单条目自己的 Referer（通用网页嗅探：页面地址）；空 = 用 [Platform.referer] */
    val referer: String = "",
    /** HLS 播放列表（m3u8）：下载时走 HlsDownloader 拼分片，不是单文件 */
    val hls: Boolean = false,
) {
    /** 去重后的完整尝试序列 */
    val attempts: List<String>
        get() = (listOf(url) + candidates).filter { it.isNotBlank() }.distinct()
}
