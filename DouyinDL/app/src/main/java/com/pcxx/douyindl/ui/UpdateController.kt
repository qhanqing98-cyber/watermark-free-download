package com.pcxx.douyindl.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.AppInfo
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.databinding.ActivityMainBinding
import com.pcxx.douyindl.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 「检查更新」的界面流程：检查 → 弹窗 → 下载 → 校验 → 调起安装。
 *
 * 从 [MainActivity] 拆出：这里只管更新相关的界面状态，下载与校验仍在 [Updater]。
 */
class UpdateController(
    private val activity: AppCompatActivity,
    private val binding: ActivityMainBinding,
    private val setStatus: (String, Boolean) -> Unit,
    private val toast: (String) -> Unit,
) {
    /** 防止连点 */
    private var checking = false

    /** 已下载待安装的 APK：去「允许安装未知应用」设置页授权回来后自动接着装 */
    private var pendingInstallApk: File? = null

    fun bind() {
        binding.btnCheckUpdate.setOnClickListener { checkUpdate() }
    }

    /** 从设置页返回时调用：权限已给就继续安装 */
    fun onResume() {
        val apk = pendingInstallApk ?: return
        if (canInstallPackages()) {
            pendingInstallApk = null
            installApk(apk)
        }
    }

    private fun checkUpdate() {
        if (checking) return
        checking = true
        binding.btnCheckUpdate.isEnabled = false
        binding.btnCheckUpdate.text = activity.getString(R.string.btn_checking_update)
        setStatus(activity.getString(R.string.status_checking_update), true)

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { Updater.fetchLatest() }
            checking = false
            binding.btnCheckUpdate.isEnabled = true
            binding.btnCheckUpdate.text = activity.getString(R.string.btn_check_update)
            val currentName = AppInfo.versionName(activity)

            result.fold(
                onSuccess = { info ->
                    Diag.log("UPDATE", "最新 release v${info.versionName}，附件 ${info.apkName}")
                    if (Updater.hasUpdate(info, AppInfo.versionCode(activity), currentName)) {
                        setStatus(activity.getString(R.string.status_update_available, info.versionName), false)
                        showUpdateDialog(info)
                    } else {
                        setStatus(activity.getString(R.string.status_latest, currentName), false)
                        toast(activity.getString(R.string.toast_latest, currentName))
                    }
                },
                onFailure = { e ->
                    Diag.log("UPDATE", "检查失败：${e.message}")
                    setStatus(activity.getString(R.string.status_update_fail), false)
                    toast(activity.getString(R.string.toast_update_fail, e.message ?: e.javaClass.simpleName))
                }
            )
        }
    }

    private fun showUpdateDialog(info: Updater.UpdateInfo) {
        val notes = info.notes.trim().ifBlank { activity.getString(R.string.update_dialog_no_notes) }.take(1500)
        val size = if (info.size > 0) {
            "\n\n" + activity.getString(
                R.string.update_dialog_size,
                String.format("%.1f MB", info.size / 1048576.0)
            )
        } else ""
        val msg = notes + size + "\n\n" + activity.getString(
            R.string.update_dialog_current,
            AppInfo.versionName(activity)
        )

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_dialog_title, info.versionName))
            .setMessage(msg)
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.btn_update_now) { _, _ -> downloadUpdate(info) }
            .show()
    }

    private fun downloadUpdate(info: Updater.UpdateInfo) {
        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_downloading_title, info.versionName))
            .setMessage(activity.getString(R.string.update_downloading_percent, 0))
            .setCancelable(false)
            .create()
        dlg.show()

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                Updater.download(activity, info) { done, total ->
                    val text = if (total > 0) {
                        activity.getString(R.string.update_downloading_percent, (done * 100 / total).toInt())
                    } else {
                        activity.getString(R.string.update_downloading_bytes, (done / 1048576).toInt())
                    }
                    activity.runOnUiThread { dlg.setMessage(text) }
                }
            }
            dlg.dismiss()

            result.fold(
                onSuccess = { file ->
                    Diag.log("UPDATE", "下载完成并校验通过：${file.name}（${file.length() / 1024} KB）")
                    toast(activity.getString(R.string.toast_update_installing))
                    if (canInstallPackages()) {
                        installApk(file)
                    } else {
                        pendingInstallApk = file
                        toast(activity.getString(R.string.toast_need_install_permission))
                        runCatching {
                            activity.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${activity.packageName}")
                                )
                            )
                        }
                    }
                },
                onFailure = { e ->
                    Diag.log("UPDATE", "下载/校验失败：${e.message}")
                    toast(activity.getString(R.string.toast_update_download_fail, e.message ?: e.javaClass.simpleName))
                }
            )
        }
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()

    private fun installApk(file: File) {
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        } catch (e: Exception) {
            Diag.log("UPDATE", "调起安装失败：${e.message}")
            toast(activity.getString(R.string.toast_update_install_fail, e.message ?: e.javaClass.simpleName))
        }
    }
}
