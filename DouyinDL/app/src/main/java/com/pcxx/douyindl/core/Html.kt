package com.pcxx.douyindl.core

/**
 * 极简 HTML 工具（不引第三方 HTML 解析库——依赖政策见 AGENTS.md）。
 *
 * 只做公众号解析需要的那点事：解实体、取属性、抠一段区间。
 * 页面结构复杂到这套正则会失效时，正说明该重新抓样本了，而不是硬撑。
 */
object Html {

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "middot" to "·", "hellip" to "…", "mdash" to "—", "ndash" to "–",
        "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "times" to "×",
    )

    private val ENTITY = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);")

    /** 解 HTML 实体（`&amp;` / `&#39;` / `&#x2F;` …）。URL 里的 `&amp;` 不解开会下载失败 */
    fun decode(input: String): String = ENTITY.replace(input) { m ->
        val body = m.groupValues[1]
        when {
            body.startsWith("#x", true) -> body.substring(2).toIntOrNull(16)
                ?.let { String(Character.toChars(it)) } ?: m.value
            body.startsWith("#") -> body.substring(1).toIntOrNull()
                ?.let { String(Character.toChars(it)) } ?: m.value
            else -> NAMED[body.lowercase()] ?: m.value
        }
    }

    /** 取标签里某个属性值（双引号 / 单引号 / 无引号都认），返回原文（未解实体） */
    fun attr(tag: String, name: String): String? {
        val re = Regex("\\b" + Regex.escape(name) + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
        val m = re.find(tag) ?: return null
        return m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
    }

    /** 正则首个分组，找不到返回 null */
    fun first(regex: Regex, src: String, group: Int = 1): String? =
        regex.find(src)?.groupValues?.getOrNull(group)?.takeIf { it.isNotBlank() }
}
