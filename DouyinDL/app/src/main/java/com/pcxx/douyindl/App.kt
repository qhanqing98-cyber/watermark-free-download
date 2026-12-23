package com.pcxx.douyindl

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.model.Platform
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // HLS 下载中途被杀 / 崩溃时 catch 跑不到 → cacheDir 里会剩 hls_*.ts / .mp4 临时文件。
        // 启动时在后台清掉（相册看不到它们，但会占缓存）。
        Thread {
            runCatching {
                val stale = cacheDir.listFiles { f ->
                    f.name.startsWith("hls_") && (f.name.endsWith(".ts") || f.name.endsWith(".mp4"))
                }.orEmpty()
                val n = stale.count { it.delete() }
                if (n > 0) Diag.log("DL", "启动清理上次残留的 HLS 临时文件 $n 个")
            }
        }.start()
    }

    override fun newImageLoader(): ImageLoader {
        // 预览图同样要带平台 Referer，避免 CDN 防盗链 403（抖音不带必 403，小红书不带也行，统一加）
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val platform = when {
                    host.contains("douyin") || host.contains("amemv") || host.contains("byteimg") -> Platform.DOUYIN
                    host.contains("xhscdn") || host.contains("xiaohongshu") || host.contains("xhslink") -> Platform.XHS
                    else -> null
                }
                val b = req.newBuilder().header("User-Agent", Http.UA_MOBILE)
                platform?.let { b.header("Referer", it.referer) }
                chain.proceed(b.build())
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(client)
            .crossfade(true)
            .build()
    }
}
