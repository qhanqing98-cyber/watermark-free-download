package com.pcxx.douyindl.core

import android.view.ViewGroup
import android.webkit.WebView

/** 各平台 WebView 解析器共用的小工具 */
object WebViewUtil {

    /** evaluateJavascript 返回的是 JSON 字符串字面量，这里还原成原始文本 */
    fun unquoteJs(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            org.json.JSONTokener(raw).nextValue() as? String ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    /** 停止加载 → 从宿主容器移除 → destroy；销毁异常只记日志，不打断解析收尾 */
    fun destroy(container: ViewGroup, webView: WebView?) {
        val wv = webView ?: return
        try {
            wv.stopLoading()
            container.removeView(wv)
            wv.destroy()
        } catch (e: Exception) {
            Diag.log("WARN", "销毁 WebView 失败: ${e.message}")
        }
    }
}
