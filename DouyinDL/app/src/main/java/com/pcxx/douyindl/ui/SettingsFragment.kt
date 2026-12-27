package com.pcxx.douyindl.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.AppInfo
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.databinding.FragmentSettingsBinding

/**
 * 「设置」页签：检查更新、诊断日志 / 调试模式、浏览器数据、关于。
 */
class SettingsFragment : Fragment() {

    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!

    private var updateController: UpdateController? = null
    private val debugTailLines = 12

    private val diagSink: (String) -> Unit = {
        activity?.runOnUiThread { if (_b != null) renderLog() }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _b = FragmentSettingsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        val version = AppInfo.versionName(ctx)
        b.tvSettingsVersion.text = getString(R.string.settings_version, version)
        b.tvAbout.text = getString(R.string.settings_about_text)

        val controller = UpdateController(
            requireActivity() as AppCompatActivity,
            b.btnCheckUpdate,
            { text, _ -> _b?.tvUpdateStatus?.text = text },
            { msg -> toast(msg) },
        )
        updateController = controller
        controller.bind()
        b.tvUpdateStatus.text = getString(R.string.settings_current_version, version)

        b.swDebug.isChecked = SettingsStore.debugMode(ctx)
        b.swDebug.setOnCheckedChangeListener { _, checked ->
            SettingsStore.setDebugMode(requireContext(), checked)
        }
        b.btnClearLog.setOnClickListener {
            Diag.clear()
            renderLog()
        }
        b.btnCopyLog.setOnClickListener { copyLog() }
        b.btnClearBrowserData.setOnClickListener { confirmClearBrowserData() }
        renderLog()
    }

    override fun onResume() {
        super.onResume()
        updateController?.onResume()
        if (!isHidden) {
            Diag.sink = diagSink
            renderLog()
        }
    }

    override fun onPause() {
        if (Diag.sink === diagSink) Diag.sink = null
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) {
            if (Diag.sink === diagSink) Diag.sink = null
        } else {
            Diag.sink = diagSink
            renderLog()
        }
    }

    override fun onDestroyView() {
        if (Diag.sink === diagSink) Diag.sink = null
        updateController = null
        _b = null
        super.onDestroyView()
    }

    private fun renderLog() {
        val binding = _b ?: return
        val lines = Diag.text().split('\n').filter { it.isNotBlank() }
        binding.tvDebugLog.text = when {
            lines.isEmpty() -> getString(R.string.settings_log_empty)
            lines.size > debugTailLines -> lines.takeLast(debugTailLines).joinToString("\n")
            else -> lines.joinToString("\n")
        }
    }

    private fun copyLog() {
        val ctx = context ?: return
        val text = Diag.text().trim()
        if (text.isBlank()) {
            toast(getString(R.string.settings_log_empty))
            return
        }
        ClipboardHelper.writeText(ctx, "log", text)
        toast(getString(R.string.settings_log_copied))
    }

    private fun confirmClearBrowserData() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_browser_title)
            .setMessage(R.string.settings_clear_browser_confirm)
            .setNegativeButton(R.string.btn_later, null)
            .setPositiveButton(R.string.browser_site_delete) { _, _ -> clearBrowserData() }
            .show()
    }

    private fun clearBrowserData() {
        val ctx = context ?: return
        runCatching {
            WebView(ctx).apply {
                clearCache(true)
                clearHistory()
                destroy()
            }
        }
        BrowserSites.clearCustom(ctx)
        toast(getString(R.string.settings_browser_cleared))
    }

    private fun toast(msg: String) {
        context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() }
    }
}
