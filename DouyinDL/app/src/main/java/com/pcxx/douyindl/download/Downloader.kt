package com.pcxx.douyindl.download

import android.content.Context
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

/**
 * 媒体下载器：候选地址重试 + 实况 / HLS 处理；落盘到相册由 [GalleryWriter] 负责。
 *
 * 行为要点：
 *   - 每次请求都带平台 Referer（抖音 CDN 不带必 403；其它平台也统一带）
 *   - 一个 [MediaItem] 有多个候选地址，按顺序重试，第一个成功即停
 *   - 扩展名优先按响应 `Content-Type` 判断（小红书原图地址没后缀、实况返回 octet-stream）
 *   - **实况照片**：静态图存好后再下载 `liveUrl` 的动态部分，存成 `<名字>_live.mp4`
 *     （小红书 livePhoto / 微博 live_photo 共用这套逻辑）
 *   - 保存目录：`Pictures|Movies/<Platform.album>`（见 [GalleryWriter]）
 */
class Downloader(private val context: Context) {

    private val gallery = GalleryWriter(context)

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
                gallery.save(it, "$baseName.${out.ext}", out.mime, true, platform, out.file.length())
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
                    val mime = gallery.resolveMime(isVideo, resp.header("Content-Type"), url)
                    val ext = gallery.resolveExt(extHint, mime, url, isVideo)
                    val name = "$baseName.$ext"
                    // Content-Length 可用于「假成功」校验：chunked 没有就是 -1，跳过
                    val declared = body.contentLength()
                    body.byteStream().use { input ->
                        gallery.save(input, name, mime, isVideo, platform, declared)
                    }
                }
            }
        }
    } catch (e: Exception) {
        Diag.log("DL", "下载异常: ${e.message}")
        false
    }
}
