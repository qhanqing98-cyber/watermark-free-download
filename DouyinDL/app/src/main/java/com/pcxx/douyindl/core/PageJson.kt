package com.pcxx.douyindl.core

/**
 * 页面内嵌 JSON 的提取工具。
 *
 * 小红书笔记页把整份笔记数据塞在 `window.__INITIAL_STATE__=` 后面（实测 2026-11），
 * 因此纯 HTTP 就能拿到数据，不需要 WebView。这里负责把它从 HTML 里抠出来。
 */
object PageJson {

    private const val MARKER = "window.__INITIAL_STATE__="

    /**
     * 从 HTML 中提取 `window.__INITIAL_STATE__=` 之后的完整 JSON 对象文本。
     * 用括号配对 + 字符串状态机切片，避免正则被正文里的 `}` 打断。
     */
    fun extractInitialState(html: String): String? {
        val i = html.indexOf(MARKER)
        if (i < 0) return null
        val start = i + MARKER.length
        var depth = 0
        var inStr = false
        var esc = false
        var end = -1
        var p = start
        while (p < html.length) {
            val c = html[p]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            end = p + 1
                            break
                        }
                    }
                }
            }
            p++
        }
        if (end < 0) return null
        return sanitizeUndefined(html.substring(start, end))
    }

    /**
     * 页面里的 state 是 JS 对象字面量，可能含 `undefined`（不是合法 JSON）。
     * 只替换**字符串外**的 `:undefined`，避免破坏正文里出现的同样字样。
     */
    fun sanitizeUndefined(raw: String): String {
        val sb = StringBuilder(raw.length)
        var inStr = false
        var esc = false
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (inStr) {
                sb.append(c)
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                i++
                continue
            }
            if (c == '"') {
                inStr = true
                sb.append(c)
                i++
                continue
            }
            if (c == ':' && raw.startsWith("undefined", i + 1)) {
                sb.append(":null")
                i += 1 + "undefined".length
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}
