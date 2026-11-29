package com.pcxx.douyindl.core

import android.util.Log

/**
 * 全局诊断日志。
 *
 * 同时输出到三个地方，便于在没有调试器的情况下定位问题：
 *   1. logcat（接 USB 时用 `adb logcat -s DYDL` 看）
 *   2. 内存环形缓冲（界面上可滚动查看）
 *   3. 界面回调（实时显示）
 *
 * 约定：阶段名一律大写，新增阶段时同步更新 docs/ARCH.md 的「日志阶段」表。
 */
object Diag {

    private const val TAG = "DYDL"
    private const val MAX_KEEP = 8000

    private val buf = StringBuilder()

    /** 界面注册的回调，为空时只写 logcat */
    @Volatile
    var sink: ((String) -> Unit)? = null

    fun log(stage: String, msg: String) {
        val line = "[$stage] $msg"
        Log.d(TAG, line)
        synchronized(buf) {
            buf.append(line).append('\n')
            if (buf.length > MAX_KEEP * 2) buf.delete(0, buf.length - MAX_KEEP)
        }
        sink?.invoke(line)
    }

    fun text(): String = synchronized(buf) { buf.toString() }

    fun clear() = synchronized(buf) { buf.setLength(0) }
}
