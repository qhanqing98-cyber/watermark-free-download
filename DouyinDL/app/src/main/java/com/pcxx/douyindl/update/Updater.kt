package com.pcxx.douyindl.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 检查更新：依次读多个源的 `update.json`，取版本号最高的那个。
 *
 * - **自建云服务器（首选）**：`https://app.elis0.cloud:8443/releases/update.json`
 *   （自己的主机，随时可发；HTTPS 有效证书，不依赖 GitHub 连通性）。
 * - **GitHub Releases（兜底）**：`https://github.com/{owner}/{repo}/releases/latest/download/update.json`
 *   （GitHub 会把 latest release 的 `update.json` 附件 302 过去，OkHttp 自动跟随）。
 * - 两个源都成功时**比 versionCode 取更高的**：某一侧还没同步时，另一侧的新版仍然能被发现。
 * - 不用 `api.github.com`：未登录 60 次/小时/IP，实测被共享出口打光过（403 rate limit exceeded），
 *   而且该域名在国内常不通；下载附件这条链路没有 API 配额。
 * - `update.json` 格式见 [parseUpdateJson]。
 * - 下载完**必须**过 [verifyApk]：包名一致、签名证书与当前应用一致、versionCode 更高，
 *   任一不满足直接抛错，不把来路不明的 APK 交给安装器。
 */
object Updater {

    /** 与 git remote 一致 */
    const val REPO = "qhanqing98-cyber/watermark-free-download"

    /** 自建云服务器更新源（首选） */
    const val CLOUD_UPDATE_URL = "https://app.elis0.cloud:8443/releases/update.json"

    /** GitHub Releases 更新源（兜底） */
    const val UPDATE_URL = "https://github.com/$REPO/releases/latest/download/update.json"

    /** 检查顺序：云服务器在前，GitHub 在后 */
    private val UPDATE_SOURCES = listOf(CLOUD_UPDATE_URL, UPDATE_URL)

    /** 非浏览器 UA，避免拿到 HTML 错误页 */
    private const val UA = "wushuiyin-update-check"

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String,
        val size: Long,
    )

    /** 逐个源请求；单个源失败只记日志继续下一个，全部失败才抛最后一次的异常 */
    fun fetchLatest(): Result<UpdateInfo> = runCatching {
        var best: UpdateInfo? = null
        var lastError: Throwable? = null
        for (url in UPDATE_SOURCES) {
            try {
                val info = fetchFrom(url)
                Diag.log("UPDATE", "更新源 $url → v${info.versionName}（versionCode=${info.versionCode}）")
                if (best == null || isNewerInfo(info, best)) best = info
            } catch (e: Exception) {
                Diag.log("UPDATE", "更新源 $url 失败：${e.message}")
                lastError = e
            }
        }
        best ?: throw lastError ?: IOException("没有可用的更新源")
    }

    private fun fetchFrom(url: String): UpdateInfo {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .build()
        val (code, text) = Http.page.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.string().orEmpty())
        }
        if (code != 200) throw IOException("HTTP $code")
        return parseUpdateJson(text)
    }

    /** 两个源都带 versionCode 时比 versionCode，否则退回比版本名数字段 */
    private fun isNewerInfo(a: UpdateInfo, b: UpdateInfo): Boolean =
        if (a.versionCode > 0 && b.versionCode > 0) a.versionCode > b.versionCode
        else isNewer(a.versionName, b.versionName)

    /**
     * 解析 update.json：
     * ```json
     * { "versionCode": 9, "versionName": "1.6.0",
     *   "url": "https://github.com/.../releases/download/v1.6.0/xxx.apk",
     *   "size": 5703906, "notes": "本次更新说明" }
     * ```
     * `apkName` 取 `url` 的最后一段。
     */
    fun parseUpdateJson(text: String): UpdateInfo {
        val json = JSONObject(text)
        val url = json.optString("url").trim()
        if (url.isBlank()) throw IOException("update.json 缺少 url")
        return UpdateInfo(
            versionCode = json.optInt("versionCode", 0),
            versionName = json.optString("versionName").trim().trimStart('v', 'V'),
            notes = if (json.isNull("notes")) "" else json.optString("notes"),
            apkUrl = url,
            apkName = url.substringBefore('?').substringAfterLast('/'),
            size = json.optLong("size", 0),
        )
    }

    /** 有 update.json 里的 versionCode 就比它，没有才退回按版本名数字段比 */
    fun hasUpdate(info: UpdateInfo, currentCode: Long, currentName: String): Boolean =
        if (info.versionCode > 0) info.versionCode > currentCode
        else isNewer(info.versionName, currentName)

    /** 版本名按数字段比较：1.6.0 > 1.5.1；非数字段当 0 */
    fun isNewer(remote: String, current: String): Boolean {
        val a = versionParts(remote)
        val b = versionParts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun versionParts(s: String): List<Int> =
        s.trim().trimStart('v', 'V').substringBefore('-').substringBefore('+')
            .split('.').map { it.toIntOrNull() ?: 0 }

    /**
     * 下载到 `getExternalFilesDir("apk")` 并校验。全程先写 `.part`，校验通过才算数。
     */
    fun download(ctx: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit): Result<File> =
        runCatching {
            if (info.apkUrl.isBlank()) throw IOException("安装包地址为空")
            val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "apk").apply { mkdirs() }
            val safeName = info.apkName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "update.apk" }
            val target = File(dir, safeName)
            val part = File(dir, "$safeName.part")

            val req = Request.Builder().url(info.apkUrl).header("User-Agent", UA).build()
            Http.media.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("响应为空")
                val total = body.contentLength().takeIf { it > 0 } ?: info.size
                var done = 0L
                var last = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (done - last >= 128 * 1024) {
                                last = done
                                onProgress(done, total)
                            }
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw IOException("写入安装包失败，请检查存储空间")

            verifyApk(ctx, target)
            onProgress(target.length(), target.length())
            target
        }

    /** 包名相同、签名证书相同（字节一致）、versionCode 更高。不通过抛 [IOException]。 */
    private fun verifyApk(ctx: Context, apk: File) {
        val pm = ctx.packageManager
        val flags = signingFlags()
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IOException("安装包无法解析")
        if (archive.packageName != ctx.packageName) {
            throw IOException("包名不一致：${archive.packageName}")
        }
        @Suppress("DEPRECATION")
        val cur = pm.getPackageInfo(ctx.packageName, flags)
        val a = signers(archive)
        val b = signers(cur)
        if (a.isEmpty() || b.isEmpty() || !a[0].contentEquals(b[0])) {
            throw IOException("签名校验未通过，已丢弃该安装包")
        }
        if (versionCodeOf(archive) <= versionCodeOf(cur)) {
            throw IOException("版本号没有升高")
        }
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    private fun signers(pi: PackageInfo): List<ByteArray> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pi.signingInfo?.apkContentsSigners?.map { it.toByteArray() } ?: emptyList()
        } else {
            pi.signatures?.map { it.toByteArray() } ?: emptyList()
        }

    private fun versionCodeOf(pi: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
        else pi.versionCode.toLong()
}
