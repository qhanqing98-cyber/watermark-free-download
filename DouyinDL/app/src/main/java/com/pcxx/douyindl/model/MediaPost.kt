package com.pcxx.douyindl.model

/**
 * 平台无关的作品模型。抖音的 aweme、小红书的 note 都映射到这里。
 *
 * @param rawJson 捕获到的原始数据（诊断面板「复制原始数据」用）
 */
data class MediaPost(
    val platform: Platform,
    val id: String,
    val title: String = "",
    val desc: String = "",
    val author: String = "",
    val authorAvatar: String = "",
    val cover: String = "",
    val items: List<MediaItem> = emptyList(),
    val rawJson: String = "",
) {
    val images: List<MediaItem> get() = items.filter { it.kind == MediaKind.IMAGE }
    val videos: List<MediaItem> get() = items.filter { it.kind == MediaKind.VIDEO }

    /** 图集作品（含「没有视频」的兜底判断，与旧版 isImage 语义一致） */
    val isImage: Boolean get() = images.isNotEmpty() || videos.isEmpty()

    /** 纯文本作品（知乎文章）：没有可下载的媒体，正文在 [desc]，卡片显示正文 +「复制全文」 */
    val isText: Boolean get() = items.isEmpty() && desc.isNotBlank()

    /** 卡片标题：作品标题 > 正文前 40 字 */
    val headline: String
        get() = title.trim().ifBlank { desc.trim().take(40) }.ifBlank { "（无标题）" }

    /** 作者的展示名 */
    val authorLabel: String get() = author.trim().ifBlank { platform.label + "用户" }
}
