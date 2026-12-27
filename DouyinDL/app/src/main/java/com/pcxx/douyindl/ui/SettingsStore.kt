package com.pcxx.douyindl.ui

import android.content.Context

/** 应用设置（SharedPreferences 持久化） */
object SettingsStore {

    private const val PREFS = "app_settings"
    private const val KEY_DEBUG = "debug_mode"

    /** 诊断模式：解析时显示 WebView 页面；默认关闭 */
    fun debugMode(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DEBUG, false)

    fun setDebugMode(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEBUG, on)
            .apply()
    }
}
