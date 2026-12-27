package com.pcxx.douyindl.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * 下载前权限（主界面与浏览器模式共用）：
 *   - Android 9 及以下：写相册需要存储权限
 *   - Android 13+：请求通知权限（前台服务进度通知；拒绝也不影响下载）
 *
 * 必须在 Activity.onCreate 里创建：内部 registerForActivityResult 要求处于 STARTED 之前。
 */
class DownloadPermissions(
    private val activity: AppCompatActivity,
    private val onStorageDenied: () -> Unit,
) {
    private var pendingStorageAction: (() -> Unit)? = null

    private val storageLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val act = pendingStorageAction
            pendingStorageAction = null
            if (granted && act != null) act() else if (!granted) onStorageDenied()
        }

    private val notifLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 允许与否都继续 */ }

    fun ensureStorage(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            action()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            activity, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) action() else {
            pendingStorageAction = action
            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    fun ensureNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
}
