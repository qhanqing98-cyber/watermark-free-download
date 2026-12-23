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
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * 媒体下载器：把图片 / 视频写入系统相册（MediaStore）。
 *
 * 行为要点：
 *   - 每次请求都带平台 Referer（抖音 CDN 不带必 403；其它平台也统一带）
 *   - 一个 [MediaItem] 有多个候选地址，按顺序重试，第一个成功即停
 *   - 扩展名优先按响应 `Content-Type` 判断（小红书原图地址没后缀、实况返回 octet-stream）
 *   - **实况照片**：静态图存好后再下载 `liveUrl` 的动态部分，存成 `<名字>_live.mp4`
 *     （小红书 livePhoto / 微博 live_photo 共用这套逻辑）
 *   - 保存目录：`Pictures|Movies/<Platform.album>`
 */
class Downloader(private val context: Context) {

    /** 下载单个媒体到相册（含实况动态部分），返回静态部分是否成功 */
    suspend fun download(
        item: MediaItem,
        platform: Platform,
        baseName: String,
    ): Boolean = withContext(Dispatchers.IO) {
        // 取消：MainActivity 点了「取消下载」会把本协程 job.cancel() + DownloadCalls.cancelAll()
        val job = coroutineContext[Job]
        val isCancelled: () -> Boolean = { job?.isActive == false }

        // HLS（m3u8）：不是单文件，走分片下载 + 拼接
        if (item.hls) return@withContext downloadHls(item, platform, baseName, isCancelled)

        // http 一律升级成 https：App 禁用了明文流量，http 地址在 Android 9+ 会被直接拦掉
        val attempts = item.attempts.map { Urls.preferHttps(it) }.distinct()
        if (attempts.isEmpty()) return@withContext false

        var ok = false
        for ((i, url) in attempts.withIndex()) {
            if (isCancelled()) {
                Diag.log("DL", "已取消：$baseName")
                return@withContext false
            }
            if (downloadOne(url, baseName, platform, item.kind == MediaKind.VIDEO, item.ext, item.referer)) {
                if (i > 0) Diag.log("DL", "第 ${i + 1} 个候选成功")
                ok = true
                break
            }
            Diag.log("DL", "第 ${i + 1}/${attempts.size} 个候选失败")
        }
        if (!ok) {
            if (isCancelled()) { Diag.log("DL", "已取消：$baseName"); return@withContext false }
            Diag.log("DL", "全部 ${attempts.size} 个候选都失败：$baseName")
            return@withContext false
        }
        if (isCancelled()) return@withContext false

        // ★ 实况：静态图存好后再补动态部分
        if (item.liveUrl.isNotBlank()) {
            val liveOk = downloadOne(
                Urls.preferHttps(item.liveUrl),
                "${baseName}_live",
                platform,
                isVideo = true,
                extHint = "mp4",
                referer = item.referer,
            )
            Diag.log("DL", if (liveOk) "实况动态已保存 ${baseName}_live" else "实况动态下载失败 $baseName")
        }
        true
    }

    /**
     * HLS（m3u8）：下分片 → 拼成临时文件 → 存相册 `Movies/<album>/<名字>.<ext>`。
     * TS 分片存 `.ts`（`video/mp2t`）；fMP4 分片（`#EXT-X-MAP`）存 `.mp4`（`video/mp4`）。
     * 分片解析 / AES-128 解密 / BYTERANGE 见 [HlsDownloader]。
     */
    private fun downloadHls(
        item: MediaItem,
        platform: Platform,
        baseName: String,
        isCancelled: () -> Boolean,
    ): Boolean {
        val ref = item.referer.ifBlank { platform.referer }
        val out = HlsDownloader.fetchToTemp(context, Urls.preferHttps(item.url), ref, isCancelled)
        if (out == null) {
            Diag.log("DL", "HLS 下载失败：$baseName")
            return false
        }
        return try {
            val ok = out.file.inputStream().use {
                saveToGallery(it, "$baseName.${out.ext}", out.mime, true, platform, out.file.length())
            }
            Diag.log("DL", if (ok) "HLS 已保存 $baseName.${out.ext}" else "HLS 写入相册失败 $baseName")
            ok
        } catch (e: Exception) {
            Diag.log("DL", "HLS 保存异常: ${e.message}")
            false
        } finally {
            out.file.delete()
        }
    }

    /**
     * 下载一个 URL 到相册。
     *
     * @param extHint 响应没有明确 Content-Type 时的扩展名提示（实况那条常返回 octet-stream）
     */
    private fun downloadOne(
        url: String,
        baseName: String,
        platform: Platform,
        isVideo: Boolean,
        extHint: String,
        referer: String = "",
    ): Boolean = try {
        val ref = referer.ifBlank { platform.referer }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA_MOBILE)
            .header("Accept", "*/*")
        if (ref.isNotBlank()) builder.header("Referer", ref)
        val req = builder.build()

        DownloadCalls.execute(Http.media, req).use { resp ->
            if (!resp.isSuccessful) {
                Diag.log("DL", "HTTP ${resp.code} ${url.take(80)}")
                false
            } else {
                val body = resp.body
                if (body == null) {
                    false
                } else {
                    val mime = resolveMime(isVideo, resp.header("Content-Type"), url)
                    val ext = resolveExt(extHint, mime, url, isVideo)
                    val name = "$baseName.$ext"
                    // Content-Length 可用于「假成功」校验：chunked 没有就是 -1，跳过
                    val declared = body.contentLength()
                    body.byteStream().use { input ->
                        saveToGallery(input, name, mime, isVideo, platform, declared)
                    }
                }
            }
        }
    } catch (e: Exception) {
        Diag.log("DL", "下载异常: ${e.message}")
        false
    }

    private fun resolveMime(isVideo: Boolean, contentType: String?, url: String): String {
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

    private fun resolveExt(extHint: String, mime: String, url: String, isVideo: Boolean): String {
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
    private fun saveToGallery(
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
