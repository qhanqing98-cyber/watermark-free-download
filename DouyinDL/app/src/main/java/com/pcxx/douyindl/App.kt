package com.pcxx.douyindl

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.pcxx.douyindl.core.Http
import com.pcxx.douyindl.model.Platform
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application(), ImageLoaderFactory {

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
