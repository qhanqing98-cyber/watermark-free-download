package com.pcxx.douyindl.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaKind
import com.pcxx.douyindl.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * 媒体下载器：把图片 / 视频写入系统相册（MediaStore）。
 *
 * 行为要点：
 *   - 每次请求都带平台 Referer（抖音 CDN 不带必 403；小红书不带也行，统一加）
 *   - 一个 [MediaItem] 有多个候选地址，按顺序重试，第一个成功即停
 *   - 扩展名优先按响应 `Content-Type` 判断（小红书的原图地址没有后缀）
 *   - 保存目录：`Pictures|Movies/<Platform.album>`
 */
class Downloader(private val context: Context) {

    /** 下载单个媒体到相册，返回是否成功 */
    suspend fun download(
        item: MediaItem,
        platform: Platform,
        baseName: String,
    ): Boolean = withContext(Dispatchers.IO) {
        // http 一律升级成 https：App 禁用了明文流量，http 地址在 Android 9+ 会被直接拦掉
        val attempts = item.attempts.map { Urls.preferHttps(it) }.distinct()
        if (attempts.isEmpty()) return@withContext false

        for ((i, url) in attempts.withIndex()) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", Http.UA_MOBILE)
                    .header("Referer", platform.referer)
                    .header("Accept", "*/*")
                    .build()

                val ok = Http.media.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Diag.log("DL", "第 ${i + 1} 个候选 HTTP ${resp.code}，换下一个")
                        return@use false
                    }
                    val body = resp.body ?: return@use false
                    val mime = resolveMime(item, resp.header("Content-Type"), url)
                    val ext = resolveExt(item, mime, url)
                    val name = "$baseName.$ext"
                    body.byteStream().use { input ->
                        saveToGallery(input, name, mime, item.kind == MediaKind.VIDEO, platform)
                    }
                }
                if (ok) {
                    if (i > 0) Diag.log("DL", "第 ${i + 1} 个候选成功")
                    return@withContext true
                }
            } catch (e: Exception) {
                Diag.log("DL", "第 ${i + 1} 个候选异常: ${e.message}")
            }
        }
        Diag.log("DL", "全部 ${attempts.size} 个候选都失败：${baseName}")
        false
    }

    private fun resolveMime(item: MediaItem, contentType: String?, url: String): String {
        val byHeader = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (byHeader.startsWith("image/") || byHeader.startsWith("video/")) return byHeader
        if (item.kind == MediaKind.VIDEO) return "video/mp4"
        return when (guessExt(item, url)) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
    }

    private fun resolveExt(item: MediaItem, mime: String, url: String): String {
        mimeToExt(mime)?.let { return it }
        if (item.ext.isNotBlank()) return item.ext
        return guessExt(item, url)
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

    private fun guessExt(item: MediaItem, url: String): String {
        if (item.ext.isNotBlank()) return item.ext
        val path = url.substringBefore('?').lowercase()
        return when {
            path.contains(".png") -> "png"
            path.contains(".webp") -> "webp"
            path.contains(".gif") -> "gif"
            path.contains(".mp4") -> "mp4"
            item.kind == MediaKind.VIDEO -> "mp4"
            else -> "jpg"
        }
    }

    private fun saveToGallery(
        input: InputStream,
        fileName: String,
        mime: String,
        isVideo: Boolean,
        platform: Platform,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        saveViaMediaStore(input, fileName, mime, isVideo, platform)
    } else {
        saveViaFile(input, fileName, isVideo, platform)
    }

    /** Android 10+：直接写 MediaStore，无需存储权限 */
    private fun saveViaMediaStore(
        input: InputStream,
        fileName: String,
        mime: String,
        isVideo: Boolean,
        platform: Platform,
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
            resolver.openOutputStream(uri)?.use { out -> input.copyTo(out) } ?: return false
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    /** Android 9 及以下：写公共目录再通知扫描 */
    private fun saveViaFile(
        input: InputStream,
        fileName: String,
        isVideo: Boolean,
        platform: Platform,
    ): Boolean = try {
        val dirType = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val dir = File(Environment.getExternalStoragePublicDirectory(dirType), platform.album)
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, fileName)
        FileOutputStream(f).use { input.copyTo(it) }
        MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null)
        true
    } catch (e: Exception) {
        false
    }
}
