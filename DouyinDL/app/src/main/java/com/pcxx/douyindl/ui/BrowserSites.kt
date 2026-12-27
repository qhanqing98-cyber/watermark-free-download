package com.pcxx.douyindl.ui

import android.content.Context
import com.pcxx.douyindl.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 浏览器首页的一个网站快捷方式 */
data class BrowserSite(
    val id: String,
    val name: String,
    val url: String,
    val builtin: Boolean = false,
)

/**
 * App 内浏览器首页的常用网站：内置主流站点（文案 / 地址在 arrays.xml）+ 用户自定义（SharedPreferences 持久化）。
 * 不引入新依赖，自定义列表用 JSON 存一份。
 */
object BrowserSites {

    private const val PREFS = "browser_sites"
    private const val KEY_CUSTOM = "custom_sites"

    fun all(ctx: Context): List<BrowserSite> = builtin(ctx) + custom(ctx)

    fun add(ctx: Context, name: String, url: String): BrowserSite {
        val site = BrowserSite(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            url = normalizeUrl(url),
            builtin = false,
        )
        val list = custom(ctx).toMutableList()
        list.add(site)
        save(ctx, list)
        return site
    }

    fun remove(ctx: Context, id: String) {
        save(ctx, custom(ctx).filterNot { it.id == id })
    }

    /** 清空所有用户自定义网站（内置站点不受影响） */
    fun clearCustom(ctx: Context) {
        save(ctx, emptyList())
    }

    /** 补齐协议：用户只填 example.com 也能打开 */
    fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.startsWith("//") -> "https:$t"
            else -> "https://$t"
        }
    }

    private fun builtin(ctx: Context): List<BrowserSite> {
        val names = ctx.resources.getStringArray(R.array.browser_builtin_site_names)
        val urls = ctx.resources.getStringArray(R.array.browser_builtin_site_urls)
        return names.indices.mapNotNull { i ->
            val url = urls.getOrNull(i).orEmpty()
            if (url.isBlank()) null else BrowserSite("builtin_$i", names[i], url, builtin = true)
        }
    }

    private fun custom(ctx: Context): List<BrowserSite> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                val name = o.optString("name")
                val url = o.optString("url")
                if (id.isBlank() || name.isBlank() || url.isBlank()) null
                else BrowserSite(id, name, url, builtin = false)
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, sites: List<BrowserSite>) {
        val arr = JSONArray()
        sites.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
            })
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM, arr.toString())
            .apply()
    }
}
