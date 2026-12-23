package com.pcxx.douyindl.download

import android.content.Context
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * HLS（m3u8）下载：拉播放列表 → 选最高码率变体 → 逐片下载 → 拼成一个 .ts 临时文件。
 *
 * 支持：
 *   - master playlist（`#EXT-X-STREAM-INF`，取 BANDWIDTH 最大的变体）
 *   - 相对地址（按播放列表地址解析）
 *   - `#EXT-X-KEY:METHOD=AES-128`（URI + 可选 IV；没写 IV 用分片序号当 IV，按 RFC 8216）
 * 不支持（返回 null，Diag 有日志）：
 *   - `METHOD=SAMPLE-AES`、DRM
 *   - `#EXT-X-MAP`（fMP4 分片）
 * 返回的临时文件由调用方负责删。
 */
object HlsDownloader {

    private const val MAX_SEGMENTS = 4000

    private class Seg(val url: String, val keyUri: String?, val iv: ByteArray?, val seq: Long)

    fun fetchToTemp(context: Context, url: String, referer: String): File? {
        return try {
            var text = get(url, referer) ?: return null
            if (text.contains("#EXT-X-STREAM-INF")) {
                val variant = pickVariant(text, url)
                if (variant == null) {
                    Diag.log("DL", "HLS：master 里找不到变体地址")
                    return null
                }
                Diag.log("DL", "HLS：选最高码率变体 ${variant.take(90)}")
                text = get(variant, referer) ?: return null
            }
            val segs = parseSegments(text, url)
            if (segs == null) {
                Diag.log("DL", "HLS：播放列表含不支持的加密 / fMP4（SAMPLE-AES 或 EXT-X-MAP），放弃")
                return null
            }
            if (segs.isEmpty()) {
                Diag.log("DL", "HLS：播放列表里没有分片")
                return null
            }
            Diag.log("DL", "HLS：${segs.size} 个分片，开始下载")

            val out = File.createTempFile("hls_", ".ts", context.cacheDir)
            var keyUri: String? = null
            var key: ByteArray? = null
            try {
                out.outputStream().use { fos ->
                    for ((i, s) in segs.withIndex()) {
                        val data = bytes(s.url, referer) ?: throw IOException("第 ${i + 1} 个分片下载失败")
                        val plain: ByteArray = if (s.keyUri == null) data else {
                            if (keyUri != s.keyUri) {
                                key = bytes(s.keyUri, referer) ?: throw IOException("AES key 下载失败")
                                keyUri = s.keyUri
                            }
                            aesDecrypt(data, key ?: throw IOException("AES key 为空"), s.iv ?: seqIv(s.seq))
                        }
                        fos.write(plain)
                        if (i % 20 == 0 || i == segs.lastIndex) {
                            Diag.log("DL", "HLS ${i + 1}/${segs.size}")
                        }
                    }
                }
                out
            } catch (e: Exception) {
                out.delete()
                throw e
            }
        } catch (e: Exception) {
            Diag.log("DL", "HLS 异常: ${e.message}")
            null
        }
    }

    // ---------------- 播放列表解析 ----------------

    private fun parseSegments(text: String, baseUrl: String): List<Seg>? {
        val segs = ArrayList<Seg>()
        var keyUri: String? = null
        var iv: ByteArray? = null
        var seqBase = 0L
        for (raw in text.lines()) {
            val l = raw.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    seqBase = l.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                l.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([^,]+)").find(l)?.groupValues?.get(1)?.trim()
                    when {
                        method == null || method == "NONE" -> {
                            keyUri = null
                            iv = null
                        }
                        method == "AES-128" -> {
                            val uri = Regex("URI=\"([^\"]+)\"").find(l)?.groupValues?.get(1) ?: return null
                            val ivHex = Regex("IV=0x([0-9a-fA-F]+)").find(l)?.groupValues?.get(1)
                            keyUri = Urls.preferHttps(resolve(baseUrl, uri))
                            iv = ivHex?.let { hexToBytes(it) }
                        }
                        else -> return null // SAMPLE-AES 等
                    }
                }
                l.startsWith("#EXT-X-MAP") -> return null // fMP4 分片不支持
                l.startsWith("#") -> Unit
                else -> {
                    if (segs.size >= MAX_SEGMENTS) return null
                    segs.add(
                        Seg(
                            url = Urls.preferHttps(resolve(baseUrl, l)),
                            keyUri = keyUri,
                            iv = iv,
                            seq = seqBase + segs.size,
                        )
                    )
                }
            }
        }
        return segs
    }

    private fun pickVariant(text: String, baseUrl: String): String? {
        val lines = text.lines()
        var best: String? = null
        var bestBw = -1L
        for (i in lines.indices) {
            val l = lines[i].trim()
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val next = lines.drop(i + 1).map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: continue
            if (bw > bestBw) {
                bestBw = bw
                best = Urls.preferHttps(resolve(baseUrl, next))
            }
        }
        return best
    }

    private fun resolve(base: String, rel: String): String = try {
        URL(URL(base), rel).toString()
    } catch (e: Exception) {
        rel
    }

    private fun hexToBytes(hex: String): ByteArray {
        val h = if (hex.length % 2 == 0) hex else "0$hex"
        return ByteArray(h.length / 2) { i -> h.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** 没写 IV 时，按规范用分片序号（16 字节大端）当 IV */
    private fun seqIv(seq: Long): ByteArray {
        val b = ByteArray(16)
        for (i in 0 until 8) b[15 - i] = ((seq shr (8 * i)) and 0xFF).toByte()
        return b
    }

    private fun aesDecrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    // ---------------- 网络 ----------------

    private fun request(url: String, referer: String): Request.Builder {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA_MOBILE)
            .header("Accept", "*/*")
        if (referer.isNotBlank()) b.header("Referer", referer)
        return b
    }

    private fun get(url: String, referer: String): String? = try {
        Http.media.newCall(request(url, referer).build()).execute().use { r ->
            if (!r.isSuccessful) {
                Diag.log("DL", "HLS HTTP ${r.code} ${url.take(80)}")
                null
            } else r.body?.string()
        }
    } catch (e: Exception) {
        Diag.log("DL", "HLS 拉取异常: ${e.message}")
        null
    }

    private fun bytes(url: String, referer: String): ByteArray? = try {
        Http.media.newCall(request(url, referer).build()).execute().use { r ->
            if (!r.isSuccessful) {
                Diag.log("DL", "HLS 分片 HTTP ${r.code} ${url.take(80)}")
                null
            } else r.body?.bytes()
        }
    } catch (e: Exception) {
        Diag.log("DL", "HLS 分片异常: ${e.message}")
        null
    }
}
