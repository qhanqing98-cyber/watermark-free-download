package com.pcxx.douyindl.download

import android.content.Context
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.core.Urls
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * HLS（m3u8）下载：拉播放列表 → 选最高码率变体 → 逐片下载 → 拼成一个文件。
 *
 * 支持：
 *   - master playlist（`#EXT-X-STREAM-INF`，取 BANDWIDTH 最大的变体）
 *   - 相对地址（按播放列表地址解析）
 *   - `#EXT-X-KEY:METHOD=AES-128`（URI + 可选 IV；没写 IV 用分片序号当 IV，按 RFC 8216）
 *   - **fMP4 分片**：`#EXT-X-MAP` 初始化段（可带 BYTERANGE）先写入，后面接各分片 → 输出 `.mp4`（`video/mp4`）
 *   - **`#EXT-X-BYTERANGE`**：分片是同一文件里的字节区间 → 发 `Range` 头；服务器不支持 Range（回 200 整文件）时自己切片
 * 不支持（返回 null，Diag 写清原因）：
 *   - `METHOD=SAMPLE-AES` / `SAMPLE-AES-CTR` / `SAMPLE-AES-CENC`（逐样本加密，多为 DRM，另见 docs/PITFALLS.md 第 34 条）
 *   - 加密但 `#EXT-X-KEY` 没给 `URI`
 * 返回的临时文件由调用方负责删。
 */
object HlsDownloader {

    private const val MAX_SEGMENTS = 4000

    /** 下载结果：临时文件 + 该用什么扩展名 / MIME 存相册（TS 是 .ts / video/mp2t，fMP4 是 .mp4 / video/mp4） */
    class Output(val file: File, val ext: String, val mime: String)

    private class ByteRange(val length: Long, val offset: Long)
    private class Seg(val url: String, val keyUri: String?, val iv: ByteArray?, val seq: Long, val range: ByteRange?)
    private class InitSeg(val url: String, val range: ByteRange?)
    private class Plan(val init: InitSeg?, val segs: List<Seg>)

    fun fetchToTemp(
        context: Context,
        url: String,
        referer: String,
        /** 用户点了「取消下载」：每片 / 每次重试前问一下，true 就尽快失败退出（临时文件会被删） */
        isCancelled: () -> Boolean = { false },
    ): Output? {
        return try {
            var text = get(url, referer, isCancelled) ?: return null
            if (text.contains("#EXT-X-STREAM-INF")) {
                val variant = pickVariant(text, url)
                if (variant == null) {
                    Diag.log("DL", "HLS：master 里找不到变体地址")
                    return null
                }
                Diag.log("DL", "HLS：选最高码率变体 ${variant.take(90)}")
                text = get(variant, referer, isCancelled) ?: return null
            }
            val plan = parsePlaylist(text, url) ?: return null
            if (plan.segs.isEmpty()) {
                Diag.log("DL", "HLS：播放列表里没有分片")
                return null
            }
            val fmp4 = plan.init != null
            val ext = if (fmp4) "mp4" else "ts"
            val mime = if (fmp4) "video/mp4" else "video/mp2t"
            Diag.log("DL", "HLS：${plan.segs.size} 个分片${if (fmp4) " + fMP4 初始化段" else ""}，开始下载")

            val out = File.createTempFile("hls_", ".$ext", context.cacheDir)
            var keyUri: String? = null
            var key: ByteArray? = null
            try {
                out.outputStream().use { fos ->
                    plan.init?.let { init ->
                        if (isCancelled()) throw IOException("已取消")
                        val head = bytes(init.url, referer, init.range, isCancelled) ?: throw IOException("fMP4 初始化段下载失败")
                        fos.write(head)
                    }
                    for ((i, s) in plan.segs.withIndex()) {
                        if (isCancelled()) throw IOException("已取消")
                        val data = bytes(s.url, referer, s.range, isCancelled) ?: throw IOException("第 ${i + 1} 个分片下载失败")
                        val plain: ByteArray = if (s.keyUri == null) data else {
                            if (keyUri != s.keyUri) {
                                key = bytes(s.keyUri, referer, null, isCancelled) ?: throw IOException("AES key 下载失败")
                                keyUri = s.keyUri
                            }
                            aesDecrypt(data, key ?: throw IOException("AES key 为空"), s.iv ?: seqIv(s.seq))
                        }
                        fos.write(plain)
                        if (i % 20 == 0 || i == plan.segs.lastIndex) {
                            Diag.log("DL", "HLS ${i + 1}/${plan.segs.size}")
                        }
                    }
                }
                return Output(out, ext, mime)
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

    /** 返回 null = 有明确不支持的东西（日志已写明原因） */
    private fun parsePlaylist(text: String, baseUrl: String): Plan? {
        val segs = ArrayList<Seg>()
        var init: InitSeg? = null
        var keyUri: String? = null
        var iv: ByteArray? = null
        var seqBase = 0L
        var pendingRange: ByteRange? = null
        var lastRangeEnd = 0L

        for (raw in text.lines()) {
            val l = raw.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    seqBase = l.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                l.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([^,]+)").find(l)?.groupValues?.get(1)?.trim()?.uppercase()
                    when {
                        method == null || method == "NONE" -> {
                            keyUri = null
                            iv = null
                        }
                        method == "AES-128" -> {
                            val uri = Regex("URI=\"([^\"]+)\"").find(l)?.groupValues?.get(1)
                            if (uri.isNullOrBlank()) {
                                Diag.log("DL", "HLS：AES-128 没给 key URI，无法解密")
                                return null
                            }
                            val ivHex = Regex("IV=0x([0-9a-fA-F]+)").find(l)?.groupValues?.get(1)
                            keyUri = Urls.preferHttps(resolve(baseUrl, uri))
                            iv = ivHex?.let { hexToBytes(it) }
                        }
                        else -> {
                            Diag.log("DL", "HLS：播放列表用 $method 加密（逐样本加密 / 多为 DRM），暂不支持")
                            return null
                        }
                    }
                }
                l.startsWith("#EXT-X-MAP:") -> {
                    val uri = Regex("URI=\"([^\"]+)\"").find(l)?.groupValues?.get(1) ?: continue
                    val br = Regex("BYTERANGE=\"([^\"]+)\"").find(l)?.groupValues?.get(1)
                    init = InitSeg(Urls.preferHttps(resolve(baseUrl, uri)), parseRange(br))
                }
                l.startsWith("#EXT-X-BYTERANGE:") -> {
                    val v = l.substringAfter(':').trim()
                    val len = v.substringBefore('@').trim().toLongOrNull() ?: return null
                    val off = if (v.contains('@')) v.substringAfter('@').trim().toLongOrNull() ?: 0L else lastRangeEnd
                    pendingRange = ByteRange(len, off)
                }
                l.startsWith("#") -> Unit
                else -> {
                    if (segs.size >= MAX_SEGMENTS) {
                        Diag.log("DL", "HLS：分片超过 $MAX_SEGMENTS，放弃")
                        return null
                    }
                    val range = pendingRange
                    if (range != null) {
                        lastRangeEnd = range.offset + range.length
                        pendingRange = null
                    }
                    segs.add(
                        Seg(
                            url = Urls.preferHttps(resolve(baseUrl, l)),
                            keyUri = keyUri,
                            iv = iv,
                            seq = seqBase + segs.size,
                            range = range,
                        )
                    )
                }
            }
        }
        return Plan(init, segs)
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

    private fun parseRange(s: String?): ByteRange? {
        if (s.isNullOrBlank()) return null
        val parts = s.trim().split('@')
        val len = parts[0].trim().toLongOrNull() ?: return null
        val off = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: 0L
        return ByteRange(len, off)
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

    /** 第 2 次起改用：只走 HTTP/1.1（HTTP/2 的 `stream was reset` 多半来自复用连接 / 对端限流 / 要求降级） */
    private val http11: OkHttpClient by lazy {
        Http.media.newBuilder().protocols(listOf(Protocol.HTTP_1_1)).build()
    }

    private fun request(url: String, referer: String): Request.Builder {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA_MOBILE)
            .header("Accept", "*/*")
        if (referer.isNotBlank()) b.header("Referer", referer)
        return b
    }

    /**
     * 拉播放列表（带重试）。
     *
     * 「stream was reset」是 OkHttp 的 HTTP/2 流被对端 / 中间设备重置（StreamResetException）：
     * 连接池里复用的 h2 连接已失效（NAT 超时 / 对端关流）、CDN 对单连接限速、
     * 服务器要求退回 HTTP/1.1（HTTP_1_1_REQUIRED）都会这样。**换一条新连接重试通常就好**。
     */
    private fun get(url: String, referer: String, isCancelled: () -> Boolean): String? {
        var last = ""
        for (attempt in 1..3) {
            if (isCancelled()) return null
            try {
                val client = if (attempt == 1) Http.media else http11
                DownloadCalls.execute(client, request(url, referer).build()).use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    return r.body?.string() ?: throw IOException("响应为空")
                }
            } catch (e: Exception) {
                if (isCancelled()) return null
                last = e.message ?: e.javaClass.simpleName
                Diag.log("DL", "HLS 播放列表第 $attempt 次失败：$last")
                Http.media.connectionPool.evictAll()
                if (attempt < 3) Thread.sleep(400L * attempt)
            }
        }
        Diag.log("DL", "HLS 播放列表 3 次都失败：$last ${url.take(80)}")
        return null
    }

    /**
     * 取分片字节（带重试）。带 [range] 时发 `Range` 头；服务器忽略 Range（回 200 整文件）就在本地切出那一段，
     * 这样同一文件里用 `#EXT-X-BYTERANGE` 切片的 fMP4 也能下。
     * 第 2、3 次重试会清空连接池并改走 HTTP/1.1（见 [get] 注释里的 stream was reset）。
     */
    private fun bytes(url: String, referer: String, range: ByteRange?, isCancelled: () -> Boolean): ByteArray? {
        var last = ""
        for (attempt in 1..3) {
            if (isCancelled()) return null
            try {
                return bytesOnce(url, referer, range, forceHttp11 = attempt > 1, isCancelled = isCancelled)
            } catch (e: Exception) {
                if (isCancelled()) return null
                last = e.message ?: e.javaClass.simpleName
                Diag.log("DL", "HLS 分片第 $attempt 次失败：$last ${url.take(70)}")
                Http.media.connectionPool.evictAll()
                if (attempt < 3) Thread.sleep(400L * attempt)
            }
        }
        Diag.log("DL", "HLS 分片 3 次都失败：$last ${url.take(80)}")
        return null
    }

    private fun bytesOnce(
        url: String,
        referer: String,
        range: ByteRange?,
        forceHttp11: Boolean,
        isCancelled: () -> Boolean,
    ): ByteArray {
        val b = request(url, referer)
        if (range != null) b.header("Range", "bytes=${range.offset}-${range.offset + range.length - 1}")
        val client = if (forceHttp11) http11 else Http.media
        DownloadCalls.execute(client, b.build()).use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("响应为空")
            val declared = body.contentLength()
            // 边读边看取消：大分片读一半用户点了取消也能尽快退出
            val buf = java.io.ByteArrayOutputStream()
            val input = body.byteStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                if (isCancelled()) throw IOException("已取消")
                val n = input.read(chunk)
                if (n < 0) break
                buf.write(chunk, 0, n)
            }
            val data = buf.toByteArray()
            // 响应声明了长度就核对：chunked 断流时 OkHttp 可能把 EOF 当正常结束 → 防「假成功」
            if (declared > 0 && data.size.toLong() != declared) {
                throw IOException("字节数不符 ${data.size}/$declared")
            }
            return if (range != null && r.code == 200 && data.size.toLong() >= range.offset + range.length) {
                data.copyOfRange(range.offset.toInt(), (range.offset + range.length).toInt())
            } else data
        }
    }
}
