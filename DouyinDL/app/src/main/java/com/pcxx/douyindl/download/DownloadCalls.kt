package com.pcxx.douyindl.download

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap

/**
 * 登记所有「正在下载」的 OkHttp 调用，供「取消下载」一次性取消。
 *
 * OkHttp 的 `execute()` 是阻塞的——协程 `cancel()` 打断不了阻塞线程，必须调 [Call.cancel]
 * （会立刻让 execute 抛 `IOException("Canceled")`，走我们正常的失败路径退出）。
 * 所以取消 = `DownloadCalls.cancelAll()` + 各个下载 job 的 `cancel()`（循环里看 isActive 退出）。
 */
object DownloadCalls {

    private val calls = ConcurrentHashMap.newKeySet<Call>()

    /** 下载请求统一从这走（代替 client.newCall(req).execute()），这样才进得了取消名单 */
    fun execute(client: OkHttpClient, request: Request): Response {
        val call = client.newCall(request)
        calls.add(call)
        try {
            return call.execute()
        } finally {
            calls.remove(call)
        }
    }

    /** 取消当前所有在飞的下载请求 */
    fun cancelAll() {
        calls.forEach { runCatching { it.cancel() } }
    }

    val activeCount: Int get() = calls.size
}
