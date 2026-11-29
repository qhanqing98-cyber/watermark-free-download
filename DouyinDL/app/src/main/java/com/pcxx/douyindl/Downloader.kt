package com.pcxx.douyindl

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * 媒体下载器：把图片 / 视频写入系统相册（MediaStore）。
 * 下载时统一带上 Referer，规避抖音 CDN 的防盗链 403。
 */
class Downloader(private val context: Context) {

    companion object {
        const val UA =
            "Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36"
        const val REFERER = "https://www.douyin.com/"
        const val ALBUM = "抖音下载"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 下载单个媒体文件到相册，返回是否成功 */
    suspend fun download(url: String, baseName: String, isVideo: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Referer", REFERER)
                    .header("Accept", "*/*")
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext false
                    val body = resp.body ?: return@withContext false
                    val mime = if (isVideo) "video/mp4" else guessImageMime(url)
                    val ext = if (isVideo) "mp4" else guessExt(url)
                    val name = "$baseName.$ext"
                    body.byteStream().use { input ->
                        saveToGallery(input, name, mime, isVideo)
                    }
                }
            } catch (e: Exception) {
                false
            }
        }

    private fun saveToGallery(input: InputStream, fileName: String, mime: String, isVideo: Boolean): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(input, fileName, mime, isVideo)
        } else {
            saveViaFile(input, fileName, isVideo)
        }
    }

    /** Android 10+：直接写 MediaStore，无需存储权限 */
    private fun saveViaMediaStore(input: InputStream, fileName: String, mime: String, isVideo: Boolean): Boolean {
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val dir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/$ALBUM")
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
    private fun saveViaFile(input: InputStream, fileName: String, isVideo: Boolean): Boolean {
        return try {
            val dirType = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val dir = File(Environment.getExternalStoragePublicDirectory(dirType), ALBUM)
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, fileName)
            FileOutputStream(f).use { input.copyTo(it) }
            MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun guessExt(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.contains(".png") -> "png"
            path.contains(".webp") -> "webp"
            path.contains(".gif") -> "gif"
            path.contains(".mp4") -> "mp4"
            else -> "jpg"
        }
    }

    private fun guessImageMime(url: String): String = when (guessExt(url)) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/jpeg"
    }
}
