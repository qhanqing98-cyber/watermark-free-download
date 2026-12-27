package com.pcxx.douyindl.core

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat

/** 当前安装包的版本信息（标题副标题 / 检查更新共用） */
object AppInfo {

    fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    fun versionCode(ctx: Context): Long = try {
        PackageInfoCompat.getLongVersionCode(
            ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        )
    } catch (e: Exception) {
        0L
    }
}
