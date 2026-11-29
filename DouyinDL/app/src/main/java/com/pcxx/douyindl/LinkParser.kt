package com.pcxx.douyindl

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * 链接解析：
 *  1. 从抖音分享文案里抠出 URL
 *  2. 短链（v.douyin.com/xxxx）跟随 302 重定向，拿到最终地址里的 aweme_id
 *  3. 直接是长链（/video/{id}、/note/{id}、?modal_id={id}）时直接取 id
 */
object LinkParser {

    private const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 13; SM-S9080 Build/TP1A.220624.014) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val URL_PATTERN = Pattern.compile("https?://[^\\s，,。、\"'<>）)】\\[\\]]+")

    private val ID_PATTERNS = listOf(
        Pattern.compile("/video/(\\d{15,})"),
        Pattern.compile("/note/(\\d{15,})"),
        Pattern.compile("/share/video/(\\d{15,})"),
        Pattern.compile("/share/note/(\\d{15,})"),
        Pattern.compile("[?&]modal_id=(\\d{15,})"),
        Pattern.compile("[?&]aweme_id=(\\d{15,})"),
    )

    /** 从任意文本中提取候选 URL */
    fun extractUrls(text: String): List<String> {
        val out = LinkedHashSet<String>()
        val m = URL_PATTERN.matcher(text)
        while (m.find()) {
            var u = m.group().trimEnd('.', '。', '，', ',', '!', '！')
            if (u.isNotEmpty()) out.add(u)
        }
        // 用户可能只贴了个裸域名 + 路径（无 scheme）
        if (out.isEmpty()) {
            val m2 = Pattern.compile("(v\\.douyin\\.com/[A-Za-z0-9_\\-]+/?)").matcher(text)
            if (m2.find()) out.add("https://" + m2.group(1))
        }
        return out.toList()
    }

    /** 从单个 URL 中提取作品 ID */
    fun extractIdFromUrl(url: String): String? {
        for (p in ID_PATTERNS) {
            val m = p.matcher(url)
            if (m.find()) return m.group(1)
        }
        return null
    }

    /** 主入口：文案 -> awemeId */
    fun resolveAwemeId(text: String): String? {
        val urls = extractUrls(text)
        // 先试直接取 ID（不需要网络）
        for (u in urls) extractIdFromUrl(u)?.let { return it }
        // 再跟随短链重定向
        for (u in urls) {
            if (!u.contains("douyin.com") && !u.contains("iesdouyin.com")) continue
            val finalUrl = follow(u) ?: continue
            extractIdFromUrl(finalUrl)?.let { return it }
        }
        return null
    }

    /** 跟随重定向，返回最终 URL */
    fun follow(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_MOBILE)
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            .build()
        client.newCall(req).execute().use { resp -> resp.request.url.toString() }
    } catch (e: Exception) {
        null
    }
}
