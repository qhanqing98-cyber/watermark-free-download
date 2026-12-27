package com.pcxx.douyindl.download

import com.pcxx.douyindl.model.MediaPost

/** 保存到相册时的基础文件名：`作者_作品id_序号` */
object DownloadNaming {

    private val INVALID = Regex("[\\\\/:*?\"<>|\\s]")

    fun baseName(post: MediaPost, index: Int): String {
        val who = post.author.ifBlank { post.platform.id }
            .replace(INVALID, "_")
            .take(16)
        return "${who}_${post.id}_${index + 1}"
    }
}
