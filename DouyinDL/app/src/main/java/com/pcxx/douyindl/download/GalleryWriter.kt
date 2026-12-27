package com.pcxx.douyindl.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.model.Platform
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * 把下载流写入系统相册（MediaStore），并负责扩展名 / MIME 推断。
 *
 * - Android 10+ 直接写 MediaStore（无需存储权限）
 * - Android 9 及以下写公共目录再通知扫描；失败要把写了一半的文件删掉
 * - 保存目录：`Pictures|Movies/<Platform.album>`
 */
class GalleryWriter(private val context: Context) {

    fun resolveMime(isVideo: Boolean, contentType: String?, url: String): String {
        val byHeader = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (byHeader.startsWith("image/") || byHeader.startsWith("video/")) return byHeader
        if (isVideo) return "video/mp4"
        return when {
            url.contains(".png", true) -> "image/png"
            url.contains(".webp", true) -> "image/webp"
            url.contains(".gif", true) -> "image/gif"
            else -> "image/jpeg"
        }
    }

    fun resolveExt(extHint: String, mime: String, url: String, isVideo: Boolean): String {
        mimeToExt(mime)?.let { return it }
        if (extHint.isNotBlank()) return extHint
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".png") -> "png"
            path.endsWith(".webp") -> "webp"
            path.endsWith(".gif") -> "gif"
            path.endsWith(".mp4") -> "mp4"
            path.endsWith(".mov") -> "mov"
            isVideo -> "mp4"
            else -> "jpg"
        }
    }

    private fun mimeToExt(mime: String): String? = when (mime.lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic" -> "heic"
        "video/mp4" -> "mp4"
        "video/quicktime" -> "mov"
        "video/webm" -> "webm"
        else -> null
    }

    /**
     * @param expectedLength 响应声明的字节数（Content-Length）；> 0 时写完会核对「收到 == 声明」，
     *                       不一致按失败处理并清掉已写内容（防 chunked 断流「假成功」）。-1 = 不核对。
     */
    fun save(
        input: InputStream,
        fileName: String,
        mime: String,
        isVideo: Boolean,
        platform: Platform,
        expectedLength: Long = -1,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        saveViaMediaStore(input, fileName, mime, isVideo, platform, expectedLength)
    } else {
        saveViaFile(input, fileName, isVideo, platform, expectedLength)
    }

    /** Android 10+：直接写 MediaStore，无需存储权限 */
    private fun saveViaMediaStore(
        input: InputStream,
        fileName: String,
        mime: String,
        isVideo: Boolean,
        platform: Platform,
        expectedLength: Long,
    ): Boolean {
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val dir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/${platform.album}")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: return false
        return try {
            val out = resolver.openOutputStream(uri)
            if (out == null) {
                // 拿不到输出流也要把这行 IS_PENDING=1 的隐藏记录删掉，别留孤儿
                runCatching { resolver.delete(uri, null, null) }
                return false
            }
            val copied = out.use { input.copyTo(it) }
            if (expectedLength > 0 && copied != expectedLength) {
                Diag.log("DL", "字节数不符（$copied/$expectedLength），丢弃")
                runCatching { resolver.delete(uri, null, null) }
                return false
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    /** Android 9 及以下：写公共目录再通知扫描；失败要把写了一半的文件删掉 */
    private fun saveViaFile(
        input: InputStream,
        fileName: String,
        isVideo: Boolean,
        platform: Platform,
        expectedLength: Long,
    ): Boolean {
        var f: File? = null
        return try {
            val dirType = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val dir = File(Environment.getExternalStoragePublicDirectory(dirType), platform.album)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            f = file
            val copied = FileOutputStream(file).use { input.copyTo(it) }
            if (expectedLength > 0 && copied != expectedLength) {
                Diag.log("DL", "字节数不符（$copied/$expectedLength），丢弃")
                runCatching { file.delete() }
                return false
            }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            true
        } catch (e: Exception) {
            // 半截文件别留在相册目录
            runCatching { f?.delete() }
            false
        }
    }
}
