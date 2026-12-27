package com.pcxx.douyindl.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.pcxx.douyindl.R
import com.pcxx.douyindl.databinding.ActivityMainBinding

/**
 * App 外壳：底部导航（解析 / 浏览 / 下载 / 设置）+ 四个常驻 Fragment。
 *
 * 各页签的视图只创建一次，切换用 show/hide，保留解析结果与浏览器页面。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG_HOME = "home"
        private const val TAG_BROWSER = "browser"
        private const val TAG_DOWNLOADS = "downloads"
        private const val TAG_SETTINGS = "settings"
        private val ALL_TAGS = listOf(TAG_HOME, TAG_BROWSER, TAG_DOWNLOADS, TAG_SETTINGS)
    }

    private lateinit var b: ActivityMainBinding
    private var currentTab = R.id.nav_parse

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        val shared = extractSharedText(intent)
        if (savedInstanceState == null) {
            val home = HomeFragment.newInstance(autoClipboard = shared == null)
            val browser = BrowserFragment()
            val downloads = DownloadsFragment()
            val settings = SettingsFragment()
            supportFragmentManager.beginTransaction()
                .add(R.id.fragmentContainer, home, TAG_HOME)
                .add(R.id.fragmentContainer, browser, TAG_BROWSER).hide(browser)
                .add(R.id.fragmentContainer, downloads, TAG_DOWNLOADS).hide(downloads)
                .add(R.id.fragmentContainer, settings, TAG_SETTINGS).hide(settings)
                .commitNow()
            currentTab = R.id.nav_parse
        } else {
            currentTab = b.bottomNav.selectedItemId
        }

        b.bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        showTab(currentTab)

        if (savedInstanceState == null && shared != null) {
            (supportFragmentManager.findFragmentByTag(TAG_HOME) as? HomeFragment)?.fillAndParse(shared)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentTab == R.id.nav_browser) {
                    val browser = supportFragmentManager.findFragmentByTag(TAG_BROWSER) as? BrowserFragment
                    if (browser?.handleBack() == true) return
                }
                if (currentTab != R.id.nav_parse) {
                    b.bottomNav.selectedItemId = R.id.nav_parse
                    return
                }
                finish()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val text = extractSharedText(intent) ?: return
        if (b.bottomNav.selectedItemId != R.id.nav_parse) {
            b.bottomNav.selectedItemId = R.id.nav_parse
        }
        (supportFragmentManager.findFragmentByTag(TAG_HOME) as? HomeFragment)?.fillAndParse(text)
    }

    /** 从解析页快捷进入浏览页；有起始链接就一起带过去 */
    fun openBrowser(url: String?) {
        if (b.bottomNav.selectedItemId != R.id.nav_browser) {
            b.bottomNav.selectedItemId = R.id.nav_browser
        } else {
            showTab(R.id.nav_browser)
        }
        if (!url.isNullOrBlank()) {
            (supportFragmentManager.findFragmentByTag(TAG_BROWSER) as? BrowserFragment)?.openUrl(url)
        }
    }

    private fun showTab(itemId: Int) {
        currentTab = itemId
        val targetTag = when (itemId) {
            R.id.nav_browser -> TAG_BROWSER
            R.id.nav_downloads -> TAG_DOWNLOADS
            R.id.nav_settings -> TAG_SETTINGS
            else -> TAG_HOME
        }
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        for (tag in ALL_TAGS) {
            val f = fm.findFragmentByTag(tag) ?: continue
            if (tag == targetTag) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent == null) return null
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        return text?.takeIf { it.isNotBlank() }
    }
}
