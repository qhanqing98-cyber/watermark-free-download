package com.pcxx.douyindl.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.Diag

/**
 * 下载前台服务：队列活跃期间让进程保持前台（切后台 / 锁屏继续下），
 * 通知栏显示进度（「正在下载：已完成 x / 共 y 项」）并带一个「取消下载」动作。
 *
 * - 由 [DownloadQueue.enqueue] 启动（`startForegroundService`），队列空了 [DownloadQueue] 调 [stop]
 * - Android 14+ 要求 `foregroundServiceType`：manifest 里声明 `dataSync` + 权限 `FOREGROUND_SERVICE_DATA_SYNC`
 * - Android 13+ 通知要 `POST_NOTIFICATIONS` 运行时权限；没给的话服务仍能跑，只是通知栏看不到（不崩）
 * - 通知「取消」走 [ACTION_CANCEL] → [DownloadQueue.cancelAll]
 */
class DownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIF_ID = 1001
        const val ACTION_CANCEL = "com.pcxx.douyindl.action.CANCEL_DOWNLOAD"

        @Volatile
        private var instance: DownloadService? = null

        @Volatile
        private var started = false

        fun start(ctx: Context) {
            if (started) return
            started = true
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
            } catch (e: Exception) {
                started = false
                Diag.log("DL", "启动下载前台服务失败: ${e.message}")
            }
        }

        fun stop(ctx: Context) {
            if (!started) return
            started = false
            runCatching { ctx.stopService(Intent(ctx, DownloadService::class.java)) }
        }

        fun refresh() {
            val s = instance ?: return
            runCatching { s.updateNotification() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.notif_channel_desc) }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            DownloadQueue.cancelAll()
            return START_NOT_STICKY
        }
        startForeground(NOTIF_ID, buildNotification())
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIF_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, com.pcxx.douyindl.ui.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.notif_download_title))
            .setContentText(DownloadQueue.statusText(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.btn_cancel_download), cancel)
            .build()
    }
}
