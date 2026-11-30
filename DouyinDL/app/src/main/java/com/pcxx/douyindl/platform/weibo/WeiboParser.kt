package com.pcxx.douyindl.platform.weibo

import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import com.pcxx.douyindl.platform.ParseEnv
import com.pcxx.douyindl.platform.PostParser
import com.pcxx.douyindl.platform.ResolvedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request

/**
 * 微博解析器：**纯 HTTP，且单条微博接口不需要任何 cookie**（实测 2026-11）。
 *
 * 主链路：`GET https://m.weibo.cn/statuses/show?id={mblogid|mid}` → `{"ok":1,"data":{…}}`
 *
 * 注意与列表类接口的区别：`container/getIndex`（时间线 / 热搜 / 搜索）会返回
 * `{"ok":-100,"url":"https://passport.weibo.com/sso/signin…"}` 要求登录，
 * 但**单条 status 接口不需要**。所以只要用户给的是具体微博链接，纯 HTTP 就够了。
 *
 * 兜底：万一某些微博要求登录态，再做一次「访客票据换 cookie」重试
 * （`passport.weibo.com/visitor/genvisitor` → `visitor?a=incarnate`），
 * cookie 只存在内存里，不落盘。
 */
class WeiboParser : PostParser {

    override val platform: Platform = Platform.WEIBO

    override suspend fun parse(link: ResolvedLink, env: ParseEnv): MediaPost? {
        val id = link.id.ifBlank {
            Diag.log("ERROR", "微博：id 为空")
            return null
        }
        return withContext(Dispatchers.IO) {
            // 1) 不带 cookie 直取（实测主路径）
            fetch(id, cookie = null)?.let { json ->
                val post = WeiboStatus.parse(json, id)
                if (post != null) return@withContext post
                Diag.log("PARSE", "微博：拿到了 JSON 但没解析出媒体（可能是纯文字微博）")
            }

            // 2) 带访客 cookie 重试
            Diag.log("STEP", "微博：改用访客 cookie 重试")
            val cookie = WeiboVisitor.ensureCookies()
            if (cookie.isNullOrBlank()) {
                Diag.log("ERROR", "微博：访客 cookie 获取失败")
                return@withContext null
            }
            val json = fetch(id, cookie) ?: return@withContext null
            WeiboStatus.parse(json, id)
        }
    }

    /** 取单条微博 JSON；返回 null = 网络失败或接口没给数据 */
    private fun fetch(id: String, cookie: String?): String? = try {
        val builder = Request.Builder()
            .url("https://m.weibo.cn/statuses/show?id=${encode(id)}")
            .header("User-Agent", Http.UA_MOBILE)
            .header("Referer", "https://m.weibo.cn/")
            .header("Accept", "application/json, text/plain, */*")
            .header("MWeibo-Pwa", "1")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        Http.page.newCall(builder.build()).execute().use { resp ->
            Diag.log("HTTP", "GET statuses/show ${resp.code} ${resp.request.url}")
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            if (body.contains("\"ok\":-100")) {
                Diag.log("HTTP", "微博：接口要求登录（ok=-100）")
                return null
            }
            body
        }
    } catch (e: Exception) {
        Diag.log("HTTP", "微博抓取失败: ${e.message}")
        null
    }

    private fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
}

/**
 * 微博访客票据 → cookie。
 *
 * 只有「要求登录态」的微博才会走到这里；列表/搜索类接口即使有了访客 cookie 也仍然要登录，
 * 别指望用它去抓时间线。
 */
internal object WeiboVisitor {

    @Volatile
    private var cached: String? = null

    fun ensureCookies(): String? {
        cached?.let { return it }
        return try {
            val jar = LinkedHashMap<String, String>()
            // 1) genvisitor 拿 tid
            val fp = """{"os":"1","browser":"Chrome119","fonts":"undefined","screenInfo":"1920*1080*24","plugins":""}"""
            val genBody = FormBody.Builder()
                .add("cb", "gen_callback")
                .add("fp", fp)
                .build()
            val genReq = Request.Builder()
                .url("https://passport.weibo.com/visitor/genvisitor")
                .header("User-Agent", Http.UA_MOBILE)
                .header("Referer", "https://passport.weibo.com/visitor/visitor")
                .post(genBody)
                .build()
            val genText = Http.page.newCall(genReq).execute().use { resp ->
                absorbCookies(jar, resp)
                resp.body?.string().orEmpty()
            }
            val tid = Regex("\"tid\":\"([^\"]+)\"").find(genText)?.groupValues?.get(1)
            if (tid.isNullOrBlank()) {
                Diag.log("VERIFY", "微博：genvisitor 没给 tid")
                return null
            }
            // 2) incarnate 换 cookie
            val incReq = Request.Builder()
                .url(
                    "https://passport.weibo.com/visitor/visitor?a=incarnate&t=$tid&w=2&c=095&gc=&cb=cross_domain&from=weibo&_rand=0.123456"
                )
                .header("User-Agent", Http.UA_MOBILE)
                .header("Referer", "https://passport.weibo.com/visitor/visitor")
                .build()
            Http.page.newCall(incReq).execute().use { resp -> absorbCookies(jar, resp) }

            if (jar.isEmpty()) {
                Diag.log("VERIFY", "微博：incarnate 没拿到 cookie")
                return null
            }
            val header = jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
            cached = header
            Diag.log("VERIFY", "微博：访客 cookie 就绪（${jar.keys.joinToString(",")}）")
            header
        } catch (e: Exception) {
            Diag.log("VERIFY", "微博：访客 cookie 流程异常 ${e.message}")
            null
        }
    }

    private fun absorbCookies(jar: MutableMap<String, String>, resp: okhttp3.Response) {
        for (cookie in okhttp3.Cookie.parseAll(resp.request.url, resp.headers)) {
            jar[cookie.name] = cookie.value
        }
    }
}
