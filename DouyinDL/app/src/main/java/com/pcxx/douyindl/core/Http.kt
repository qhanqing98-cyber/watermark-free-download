package com.pcxx.douyindl.core

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 统一的 HTTP 客户端与 UA 常量。
 *
 * ★ 两个平台的 UA 要求是**相反**的，实测（2026-11，见 docs/PITFALLS.md 第 16、17 条）：
 *   - 抖音详情页：必须 PC UA，移动 UA 拿不到 detail 数据
 *   - 小红书笔记页：必须**移动端 UA**，PC UA / 无 UA 会被 302 到 /login，页面里没有 note 数据
 * 所以不要把 UA 统一，按平台取。
 */
object Http {

    /** 抖音：PC 详情页需要 PC UA（也是 hook 注入时的 WebView UA） */
    const val UA_PC =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /** 小红书 / 抖音 CDN 下载：移动端 UA */
    const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36"

    /** 抓页面用（超时短一些，失败要尽快回退） */
    val page: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** 下媒体用（视频可能较大） */
    val media: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * GET 文本（HTML / JSON）。失败返回 null，统一写 HTTP 日志。
     *
     * @param ua      按平台取（见文件头说明）
     * @param referer 非空才加 Referer
     * @param headers 额外请求头（Cookie / Accept / Accept-Language 等）
     */
    fun getText(
        url: String,
        ua: String = UA_MOBILE,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
    ): String? = try {
        val builder = Request.Builder().url(url).header("User-Agent", ua)
        if (referer.isNotBlank()) builder.header("Referer", referer)
        headers.forEach { (k, v) -> builder.header(k, v) }
        page.newCall(builder.build()).execute().use { resp ->
            Diag.log("HTTP", "GET ${resp.code} ${resp.request.url.toString().take(100)}")
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    } catch (e: Exception) {
        Diag.log("HTTP", "抓取失败: ${e.message}")
        null
    }

    /** 跟随短链重定向，返回最终 URL（移动 UA；失败返回 null） */
    fun follow(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_MOBILE)
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            .build()
        page.newCall(req).execute().use { resp -> resp.request.url.toString() }
    } catch (e: Exception) {
        Diag.log("LINK", "短链跟随失败: ${e.message}")
        null
    }
}
