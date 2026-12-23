package com.pcxx.douyindl.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.pcxx.douyindl.core.Http
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 检查更新：读 GitHub Releases 的「最新 release」。
 *
 * - 接口：`GET https://api.github.com/repos/{owner}/{repo}/releases/latest`（免 token，
 *   未登录配额 60 次/小时/IP，个人用足够）。
 * - 版本号取 `tag_name`（`v1.6.0` → `1.6.0`），与当前 `versionName` 按数字段比较。
 * - 安装包取 release 附件里第一个 `.apk` 的 `browser_download_url`。
 * - 下载完**必须**过 [verifyApk]：包名一致、签名证书与当前应用一致、versionCode 更高，
 *   任一不满足直接抛错，不把来路不明的 APK 交给安装器。
 *
 * 注意：GitHub 在国内网络下可能直连不通，失败会把 OkHttp 的原因带回去给界面显示。
 */
object Updater {

    /** 与 git remote 一致 */
    const val REPO = "qhanqing98-cyber/watermark-free-download"

    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    /** 非浏览器 UA，避免 GitHub 返回 HTML 页面 */
    private const val UA = "wushuiyin-update-check"

    data class UpdateInfo(
        val versionName: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String,
        val size: Long,
    )

    fun fetchLatest(): Result<UpdateInfo> = runCatching {
        val req = Request.Builder()
            .url(LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", UA)
            .build()
        val (code, text) = Http.page.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.string().orEmpty())
        }
        if (code != 200) throw IOException("HTTP $code")

        val json = JSONObject(text)
        val tag = json.optString("tag_name").trim().trimStart('v', 'V')
        if (tag.isBlank()) throw IOException("release 缺少 tag_name")

        var apk: JSONObject? = null
        val assets = json.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apk = a
                    break
                }
            }
        }
        val asset = apk ?: throw IOException("最新 release 里没有 .apk 附件")

        UpdateInfo(
            versionName = tag,
            notes = if (json.isNull("body")) "" else json.optString("body"),
            apkUrl = asset.optString("browser_download_url"),
            apkName = asset.optString("name"),
            size = asset.optLong("size"),
        )
    }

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
